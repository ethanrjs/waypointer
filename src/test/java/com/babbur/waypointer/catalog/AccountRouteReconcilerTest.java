package com.babbur.waypointer.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static com.babbur.waypointer.catalog.TestMinecraftLinks.ACCOUNT;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.NOW;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.OTHER_ACCOUNT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountRouteReconcilerTest {
    private static final String API = "https://waypointermod.com/api/";
    private static final String ROUTE_A = "Aaaaaaaaaaaaaaaaaaaaaa";
    private static final String ROUTE_B = "Bbbbbbbbbbbbbbbbbbbbbb";
    private static final String HASH = "h".repeat(43);

    @TempDir
    Path temporaryDirectory;

    @Test
    void oneAccountOnTwoComputersEndsUpWithEveryRouteOnBoth() {
        String deviceA = PublisherIdentity.generate(Instant.EPOCH).publisherId();
        String deviceB = PublisherIdentity.generate(Instant.EPOCH).publisherId();
        CatalogPublicationRegistry pcA = new CatalogPublicationRegistry(temporaryDirectory.resolve("a/publications.json"));
        CatalogPublicationRegistry pcB = new CatalogPublicationRegistry(temporaryDirectory.resolve("b/publications.json"));
        seed(pcA, record(ROUTE_A, deviceA, "PlayerA", HASH));
        seed(pcB, record(ROUTE_B, deviceB, "PlayerB", HASH));
        // After both verified, the catalog merged everything into one account under the Minecraft name.
        List<CatalogRouteSummary> merged = List.of(route(ROUTE_B, ACCOUNT, "Tester_1"), route(ROUTE_A, ACCOUNT, "Tester_1"));

        for (var pc : List.of(new Object[]{pcA, deviceA}, new Object[]{pcB, deviceB})) {
            CatalogPublicationRegistry registry = (CatalogPublicationRegistry) pc[0];
            String device = (String) pc[1];
            registry.adoptAccount(device, ACCOUNT, ACCOUNT, "Tester_1");
            registry.reconcileAccountRoutes(device, ACCOUNT, "Tester_1", merged, API, NOW);
            List<CatalogPublication> mine = registry.listForPublisher(ACCOUNT);
            assertEquals(2, mine.size());
            assertTrue(mine.stream().allMatch(record -> record.publisherName().equals("Tester_1")));
        }
        assertFalse(find(pcA, ROUTE_A).fromAnotherDevice());
        assertTrue(find(pcA, ROUTE_B).fromAnotherDevice());
        assertTrue(find(pcB, ROUTE_A).fromAnotherDevice());
        assertFalse(find(pcB, ROUTE_B).fromAnotherDevice());
        assertEquals(HASH, find(pcA, ROUTE_A).payloadSha256(), "the local payload hash survives");
        assertEquals(0, pcA.reconcileAccountRoutes(deviceA, ACCOUNT, "Tester_1", merged, API, NOW),
                "a second refresh changes nothing");
    }

    @Test
    void knownRecordsTakeTheCatalogsMetadataAndOthersAreLeftAlone() {
        String device = PublisherIdentity.generate(Instant.EPOCH).publisherId();
        List<CatalogPublication> records = List.of(
                record(ROUTE_A, device, "OldName", HASH),
                record(ROUTE_B, OTHER_ACCOUNT, "Someone", HASH),
                record("Cccccccccccccccccccccc", ACCOUNT, "Tester_1", HASH));
        CatalogRouteSummary renamed = new CatalogRouteSummary(ROUTE_A, "New title", "A new description here.",
                "Tester_1", ACCOUNT, true, CatalogPublishRequest.Visibility.PUBLIC, "garden", "Garden", 3, 2, 9, 4, 0,
                "2026-11-01T00:00:00Z", "2026-11-02T00:00:00Z", "/r/" + ROUTE_A, List.of(), "", "", false);

        AccountRouteReconciler.Result result = AccountRouteReconciler.reconcile(records, device, ACCOUNT,
                "Tester_1", List.of(renamed, route(ROUTE_B, ACCOUNT, "Tester_1")), API, NOW);

        CatalogPublication updated = result.records().get(0);
        assertEquals(ACCOUNT, updated.publisherId());
        assertEquals("New title", updated.title());
        assertEquals(CatalogPublishRequest.Visibility.PUBLIC, updated.visibility());
        assertEquals("garden", updated.zoneId());
        assertEquals(4, updated.version());
        assertEquals(HASH, updated.payloadSha256());
        assertEquals(OTHER_ACCOUNT, result.records().get(1).publisherId(),
                "another account's record is never taken over");
        assertEquals(records.get(2), result.records().get(2),
                "a record the catalog no longer lists is left to the usual route-gone handling");
        assertEquals(1, result.changed());
    }

    @Test
    void unusableEntriesAreSkippedAndPlaceholderNamesAreKept() {
        String device = PublisherIdentity.generate(Instant.EPOCH).publisherId();
        CatalogRouteSummary otherAccount = route(ROUTE_A, OTHER_ACCOUNT, "Tester_1");
        CatalogRouteSummary badVisibility = new CatalogRouteSummary(ROUTE_B, "Route", "", "Tester_1", ACCOUNT,
                true, null, "hub", "Hub", 1, 1, 9, 1, 0, "", "", "/r/" + ROUTE_B, List.of(), "", "", false);
        CatalogRouteSummary oddName = new CatalogRouteSummary("Dddddddddddddddddddddd", "Route", "", "two words",
                ACCOUNT, true, CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1, 0, "not a time", "", "/r/Dddddddddddddddddddddd", List.of(), "", "", false);

        AccountRouteReconciler.Result result = AccountRouteReconciler.reconcile(List.of(), device, ACCOUNT,
                "Player_1a2b3c", List.of(otherAccount, badVisibility, oddName), API, NOW);

        assertEquals(1, result.records().size());
        CatalogPublication added = result.records().getFirst();
        assertEquals("Player_1a2b3c", added.publisherName());
        assertEquals("", added.serverCreatedAt());
        assertEquals(NOW, added.recordedAt());
        assertTrue(added.fromAnotherDevice());
        assertEquals("https://waypointermod.com/r/Dddddddddddddddddddddd", added.shareUrl());
    }

    @Test
    void parsingTheAccountListSkipsBadEntriesAndDuplicates() {
        String good = """
                {"id":"%s","title":"Route","authorName":"Tester_1","publisherId":"%s",
                 "visibility":"unlisted","zoneId":"hub","zoneLabel":"Hub",
                 "waypointCount":1,"groupCount":1,"codecVersion":9,"version":2}""";
        String json = "{\"routes\":[" + good.formatted(ROUTE_A, ACCOUNT) + "," + good.formatted(ROUTE_A, ACCOUNT)
                + ",{\"id\":\"bad\"}," + good.formatted(ROUTE_B, ACCOUNT) + "]}";
        List<CatalogRouteSummary> routes = CatalogJson.parsePublisherRoutes(json);
        assertEquals(List.of(ROUTE_A, ROUTE_B), routes.stream().map(CatalogRouteSummary::id).toList());
        assertEquals(List.of(), CatalogJson.parsePublisherRoutes("{\"routes\":[]}"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> CatalogJson.parsePublisherRoutes("{}"));
    }

    static CatalogRouteSummary route(String id, String publisherId, String author) {
        return new CatalogRouteSummary(id, "Route " + id.charAt(0), "A useful route description.", author,
                publisherId, true, CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1, 0,
                "2026-10-01T00:00:00Z", "2026-10-01T00:00:00Z", "/r/" + id, List.of(), "", "", false);
    }

    private static CatalogPublication record(String routeId, String publisherId, String name, String hash) {
        return new CatalogPublication(routeId, publisherId, name, "Route " + routeId.charAt(0),
                "A useful route description.", CatalogPublishRequest.Visibility.UNLISTED, "hub", 1, 9,
                "2026-10-01T00:00:00Z", "/r/" + routeId, API, hash, Instant.parse("2026-10-01T00:00:00Z"));
    }

    private static void seed(CatalogPublicationRegistry registry, CatalogPublication record) {
        // Route summaries the catalog would have answered at publish time.
        registry.reconcileAccountRoutes(record.publisherId(), record.publisherId(), record.publisherName(),
                List.of(new CatalogRouteSummary(record.routeId(), record.title(), record.description(),
                        record.publisherName(), record.publisherId(), true, CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1, 0,
                        record.serverCreatedAt(), "", record.sharePath(), List.of(), "", "", false)), API, NOW);
        registry.recordUpdate(record.routeId(), record.publisherId(), new CatalogRouteSummary(record.routeId(),
                record.title(), record.description(), record.publisherName(), record.publisherId(), true,
                CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1, 0, "", "", record.sharePath(), List.of(), "", "", false), record.payloadSha256());
    }

    private static CatalogPublication find(CatalogPublicationRegistry registry, String routeId) {
        return registry.list().stream().filter(record -> record.routeId().equals(routeId)).findFirst().orElseThrow();
    }
}
