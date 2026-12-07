package com.babbur.waypointer.catalog;

import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogPublicationRegistryTest {
    private static final String ROUTE_ID = "Abcdefghijklmnopqrstuv";
    private static final String API_ROOT = "https://waypointermod.com/api/";
    private static final String PAYLOAD = catalogPayload();

    @TempDir
    Path temporaryDirectory;

    @Test
    void successfulPublishPersistsPublicProvenanceWithoutSecrets() throws Exception {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH)
                .withPublisherName("Tester_1");
        Path file = temporaryDirectory.resolve("publisher/publications.json");
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(file);
        CatalogPublishRequest request = request(null);

        CatalogPublication recorded = registry.recordSuccessfulPublish(
                receipt(result(identity, "Tester_1", 1),
                        request, identity),
                API_ROOT, Instant.parse("2026-08-13T01:00:00Z"));
        CatalogPublication reloaded = new CatalogPublicationRegistry(file).list().getFirst();
        String json = Files.readString(file);

        assertEquals(ROUTE_ID, recorded.routeId());
        assertEquals(identity.publisherId(), reloaded.publisherId());
        assertEquals("https://waypointermod.com/r/" + ROUTE_ID, reloaded.shareUrl());
        assertEquals(CatalogPublishRequest.Visibility.UNLISTED, reloaded.visibility());
        assertEquals(43, reloaded.payloadSha256().length());
        assertFalse(json.contains(PAYLOAD));
        assertFalse(json.contains("privateKey"));
    }

    @Test
    void ownerEditsRefreshTheStoredRecordWithoutTouchingProvenance() throws Exception {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH)
                .withPublisherName("Tester_1");
        Path file = temporaryDirectory.resolve("publisher/publications.json");
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(file);
        CatalogPublication original = registry.recordSuccessfulPublish(
                receipt(result(identity, "Tester_1", 1), request(null), identity),
                API_ROOT, Instant.parse("2026-08-13T01:00:00Z"));

        CatalogRouteSummary edited = new CatalogRouteSummary(
                ROUTE_ID, "Renamed", "An edited description text.", "Tester_1",
                identity.publisherId(), true, CatalogPublishRequest.Visibility.PUBLIC, "hub", "Hub",
                4, 2, 9, 2, 7, "2026-08-13T00:00:00Z", "2026-09-12T00:00:00Z",
                "/r/" + ROUTE_ID, List.of(), "", "", false);
        CatalogPublication updated = registry.recordUpdate(
                ROUTE_ID, identity.publisherId(), edited, null);
        assertEquals("Renamed", updated.title());
        assertEquals("An edited description text.", updated.description());
        assertEquals(CatalogPublishRequest.Visibility.PUBLIC, updated.visibility());
        assertEquals(2, updated.version());
        assertEquals(original.payloadSha256(), updated.payloadSha256());
        assertEquals(original.serverCreatedAt(), updated.serverCreatedAt());
        assertEquals(original.recordedAt(), updated.recordedAt());
        CatalogPublication reloaded = new CatalogPublicationRegistry(file).list().getFirst();
        assertEquals("Renamed", reloaded.title());
        assertEquals(2, reloaded.version());

        CatalogPublication replaced = registry.recordUpdate(
                ROUTE_ID, identity.publisherId(), edited, "a".repeat(43));
        assertEquals("a".repeat(43), replaced.payloadSha256());
        assertNull(registry.recordUpdate("Bbcdefghijklmnopqrstuv", identity.publisherId(), new CatalogRouteSummary(
                "Bbcdefghijklmnopqrstuv", "Other", "", "Tester_1", identity.publisherId(), true,
                CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1, 0, "", "", "/r/Bbcdefghijklmnopqrstuv", List.of(), "", "", false), null));
        assertThrows(IllegalArgumentException.class, () ->
                registry.recordUpdate("Bbcdefghijklmnopqrstuv", identity.publisherId(), edited, null));
    }

    @Test
    void aPublishAnsweredForAnotherPublisherIsStillRecordedAndFlagged() {
        PublisherIdentity signer = PublisherIdentity.generate(Instant.EPOCH);
        PublisherIdentity other = PublisherIdentity.generate(Instant.EPOCH);
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(
                temporaryDirectory.resolve("publisher/publications.json"));

        CatalogPublishReceipt receipt = receipt(
                result(other, "Tester_1", 1), request("Tester_1"), signer);
        CatalogPublishLifecycle.Completion completed =
                CatalogPublishLifecycle.persist(receipt, registry, API_ROOT, Instant.EPOCH);

        assertEquals(List.of("publisher"), receipt.mismatches());
        assertTrue(completed.responseMismatch(), "the player is warned");
        assertNotNull(completed.publication(), "the live route is not orphaned");
        assertEquals(ROUTE_ID, registry.list().getFirst().routeId());
    }

    @Test
    void republishUpdatesOneRouteRecordAndSignedDeleteCanRemoveIt() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH)
                .withPublisherName("Tester_1");
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(
                temporaryDirectory.resolve("publisher/publications.json"));

        registry.recordSuccessfulPublish(
                receipt(result(identity, "Tester_1", 1), request(null), identity),
                API_ROOT, Instant.EPOCH);
        registry.recordSuccessfulPublish(
                receipt(result(identity, "Tester_1", 2), request(null), identity),
                API_ROOT, Instant.EPOCH.plusSeconds(1));

        assertEquals(1, registry.listForPublisher(identity.publisherId()).size());
        assertEquals(2, registry.list().getFirst().version());
        assertTrue(registry.remove(ROUTE_ID, identity.publisherId()));
        assertTrue(registry.list().isEmpty());
        assertFalse(registry.remove(ROUTE_ID, identity.publisherId()));
    }

    @Test
    void unreadableRecordsAreSkippedAndTheOthersStayUsable() throws Exception {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH)
                .withPublisherName("Tester_1");
        CatalogPublicationRegistry registry = registryWithRoute(identity);
        JsonObject root = JsonParser.parseString(Files.readString(registry.file())).getAsJsonObject();
        JsonArray records = root.getAsJsonArray("publications");
        JsonObject stored = records.get(0).getAsJsonObject();
        JsonObject unknownVisibility = stored.deepCopy();
        unknownVisibility.addProperty("routeId", "Bbcdefghijklmnopqrstuv");
        unknownVisibility.addProperty("sharePath", "/r/Bbcdefghijklmnopqrstuv");
        unknownVisibility.addProperty("visibility", "FRIENDS");
        JsonObject truncated = stored.deepCopy();
        truncated.addProperty("routeId", "Cbcdefghijklmnopqrstuv");
        truncated.addProperty("sharePath", "/r/Cbcdefghijklmnopqrstuv");
        truncated.remove("recordedAt");
        records.add(unknownVisibility);
        records.add("not a record");
        records.add(truncated);
        records.add(stored.deepCopy());
        Files.writeString(registry.file(), root.toString());

        List<CatalogPublication> listed = new CatalogPublicationRegistry(registry.file()).list();

        assertEquals(1, listed.size());
        assertEquals(ROUTE_ID, listed.getFirst().routeId());
        assertTrue(registry.remove(ROUTE_ID, identity.publisherId()));
        assertTrue(registry.list().isEmpty());
    }

    @Test
    void aRegistryThatIsNotJsonIsMovedAsideAndRecordingStartsOver() throws Exception {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH).withPublisherName("Tester_1");
        CatalogPublicationRegistry registry = registryWithRoute(identity);
        Files.writeString(registry.file(), "{\"schema\":1,\"publications\":[");

        assertTrue(registry.list().isEmpty());
        Path aside = registry.file().resolveSibling("publications.json.invalid");
        assertEquals("{\"schema\":1,\"publications\":[", Files.readString(aside), "kept for recovery");

        registry.recordSuccessfulPublish(receipt(result(identity, "Tester_1", 1), request(null), identity),
                API_ROOT, Instant.EPOCH);
        assertEquals(1, registry.list().size());
    }

    @Test
    void aRegistryFromANewerWaypointerIsNeverOverwritten() throws Exception {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH).withPublisherName("Tester_1");
        CatalogPublicationRegistry registry = registryWithRoute(identity);
        String newer = Files.readString(registry.file()).replace("\"schema\":1", "\"schema\":2");
        Files.writeString(registry.file(), newer);

        assertThrows(CatalogStorageException.class, registry::list);
        assertThrows(CatalogStorageException.class, () -> registry.remove(ROUTE_ID, identity.publisherId()));
        assertEquals(newer, Files.readString(registry.file()));
    }

    @Test
    void lifecycleLinksTheAccountThenPersistsBeforeItReportsSuccessToTheScreen() {
        Path identityFile = temporaryDirectory.resolve("publisher/identity.json");
        PublisherIdentityStore identityStore = new PublisherIdentityStore(identityFile);
        PublisherIdentity identity = identityStore.loadOrCreate();
        CatalogPublicationRegistry registry = CatalogPublicationRegistry
                .nextToIdentity(identityStore);
        CatalogProtocol.PreparedCatalogPayload prepared =
                CatalogProtocol.prepareCatalogPayload(List.of(catalogRoute()));
        CatalogPublishRequest request = new CatalogPublishRequest(
                prepared.payload(), "Route", "A useful route description.",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
        CompletableFuture<RouteCatalogClient.Response> network = new CompletableFuture<>();
        RecordingAsyncTransport transport = new RecordingAsyncTransport(network);
        RouteCatalogClient client = new RouteCatalogClient(
                URI.create(API_ROOT), transport,
                "Waypointer/Test", CatalogRequestSigner.PRODUCTION_AUDIENCE);
        TestMinecraftLinks.FakeApi api = new TestMinecraftLinks.FakeApi();
        MinecraftAccountLinker linker = new MinecraftAccountLinker(api, new TestMinecraftLinks.FakeSession(),
                identityStore::saveMinecraftLink, registry, Runnable::run, TestMinecraftLinks.clock());
        List<Boolean> verifying = new java.util.ArrayList<>();

        CompletableFuture<CatalogPublishLifecycle.Completion> completion =
                CatalogPublishLifecycle.publishPreparedAndPersist(
                        client, linker, request, identity, prepared, registry, verifying::add, null);
        assertEquals(List.of(true, false), verifying, "the account is verified before the upload");
        assertEquals(identity.publisherId(), transport.request.headers()
                .firstValue("X-Waypointer-Publisher").orElseThrow(), "the device key still signs");
        network.complete(new RouteCatalogClient.Response(
                201, "application/json", responseJson(TestMinecraftLinks.ACCOUNT, "Tester_1")
                        .getBytes(StandardCharsets.UTF_8)));
        CatalogPublishLifecycle.Completion completed = completion.join();

        assertEquals(TestMinecraftLinks.ACCOUNT, identityStore.load().accountPublisherId());
        assertEquals(TestMinecraftLinks.ACCOUNT, completed.identity().accountPublisherId());
        assertEquals(TestMinecraftLinks.ACCOUNT, registry.list().getFirst().publisherId());
        assertEquals("Tester_1", registry.list().getFirst().publisherName());
        assertNotNull(completed.publication());
        assertFalse(completed.publicationSaveFailed());
        assertEquals(1, api.calls());
    }

    @Test
    void routeIsReportedPublishedEvenWhenItsLocalRecordCannotBeSaved() throws Exception {
        PublisherIdentity identity = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        Path blocked = temporaryDirectory.resolve("publications.json");
        Files.createDirectories(blocked);
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(blocked);

        CatalogPublishLifecycle.Completion completed = CatalogPublishLifecycle.persist(
                receipt(result(identity, "Tester_1", 1), request(null), identity),
                registry, API_ROOT, Instant.EPOCH);

        assertTrue(completed.publicationSaveFailed());
        assertNull(completed.publication());
        assertEquals(TestMinecraftLinks.ACCOUNT, completed.result().route().publisherId());
    }

    @Test
    void signedOwnerDeleteRemovesTheDurableRecord() {
        PublisherIdentity identity = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        CatalogPublicationRegistry registry = registryWithRoute(identity);
        RecordingTransport transport = new RecordingTransport(
                new RouteCatalogClient.Response(204, "", new byte[0]));
        RouteCatalogClient client = new RouteCatalogClient(
                URI.create(API_ROOT), transport, "Waypointer/Test",
                CatalogRequestSigner.PRODUCTION_AUDIENCE);

        CatalogPublicationManager.delete(client, TestMinecraftLinks.linker(),
                identity, registry, registry.list().getFirst(), null).join();

        assertTrue(registry.list().isEmpty());
        assertEquals("DELETE", transport.request.method());
        assertEquals(identity.publisherId(), transport.request.headers()
                .firstValue("X-Waypointer-Publisher").orElseThrow());
        assertTrue(transport.request.headers()
                .firstValue("X-Waypointer-Signature").isPresent());
    }

    @Test
    void missingRemoteRouteIsReconciledButOtherFailuresKeepRecoveryData() {
        PublisherIdentity identity = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        CatalogPublicationRegistry missingRegistry = registryWithRoute(identity);
        RouteCatalogClient missingClient = new RouteCatalogClient(
                URI.create(API_ROOT), new RecordingTransport(
                        error(404, "route_not_found")), "Waypointer/Test",
                CatalogRequestSigner.PRODUCTION_AUDIENCE);

        CatalogPublicationManager.delete(missingClient, TestMinecraftLinks.linker(), identity,
                missingRegistry, missingRegistry.list().getFirst(), null).join();
        assertTrue(missingRegistry.list().isEmpty());

        CatalogPublicationRegistry failedRegistry = registryWithRoute(identity);
        RouteCatalogClient failedClient = new RouteCatalogClient(
                URI.create(API_ROOT), new RecordingTransport(
                        error(503, "unavailable")), "Waypointer/Test",
                CatalogRequestSigner.PRODUCTION_AUDIENCE);

        assertThrows(Exception.class, () -> CatalogPublicationManager.delete(
                failedClient, TestMinecraftLinks.linker(), identity, failedRegistry,
                failedRegistry.list().getFirst(), null).join());
        assertEquals(1, failedRegistry.list().size());
    }

    @Test
    void deleteRejectsAnotherAccountOrCatalogBeforeNetworkAccess() {
        PublisherIdentity owner = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        PublisherIdentity other = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.OTHER_ACCOUNT);
        CatalogPublicationRegistry registry = registryWithRoute(owner);
        RecordingTransport transport = new RecordingTransport(
                new RouteCatalogClient.Response(204, "", new byte[0]));
        RouteCatalogClient client = new RouteCatalogClient(
                URI.create(API_ROOT), transport, "Waypointer/Test",
                CatalogRequestSigner.PRODUCTION_AUDIENCE);

        java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> CatalogPublicationManager.delete(client, TestMinecraftLinks.linker(),
                        other, registry, registry.list().getFirst(), null).join());
        assertEquals(MinecraftLinkException.Reason.WRONG_ACCOUNT,
                ((MinecraftLinkException) failure.getCause()).reason());
        RouteCatalogClient elsewhere = new RouteCatalogClient(
                URI.create("https://example.com/api/"), transport, "Waypointer/Test",
                CatalogRequestSigner.PRODUCTION_AUDIENCE);
        CompletionException otherCatalog = assertThrows(CompletionException.class, () -> CatalogPublicationManager.delete(
                elsewhere, TestMinecraftLinks.linker(), owner, registry, registry.list().getFirst(), null).join());
        assertInstanceOf(IllegalArgumentException.class, otherCatalog.getCause());
        assertNull(transport.request);
        assertEquals(1, registry.list().size());
    }

    @Test
    void preLinkRecordsMoveToTheFirstLinkedAccountAndOtherAccountsStayHidden() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH).withPublisherName("Tester_1");
        CatalogPublicationRegistry registry = registryWithRoute(device);
        assertEquals(device.publisherId(), registry.list().getFirst().publisherId());

        assertEquals(1, registry.adoptAccount(device.publisherId(), TestMinecraftLinks.ACCOUNT,
                TestMinecraftLinks.ACCOUNT, "Renamed_1"));
        CatalogPublication moved = registry.list().getFirst();
        assertEquals(TestMinecraftLinks.ACCOUNT, moved.publisherId());
        assertEquals("Renamed_1", moved.publisherName());
        assertEquals(0, registry.adoptAccount(device.publisherId(), TestMinecraftLinks.ACCOUNT,
                TestMinecraftLinks.ACCOUNT, "Renamed_1"), "adopting twice changes nothing");

        // Another Minecraft account on this computer neither sees nor renames the first one's routes.
        assertEquals(0, registry.adoptAccount(device.publisherId(), TestMinecraftLinks.ACCOUNT,
                TestMinecraftLinks.OTHER_ACCOUNT, "Someone_2"));
        assertTrue(registry.listForPublisher(TestMinecraftLinks.OTHER_ACCOUNT).isEmpty());
        assertEquals(1, registry.listForPublisher(TestMinecraftLinks.ACCOUNT).size());
        assertEquals("Renamed_1", registry.list().getFirst().publisherName());

        // Back on the first account after a rename, its records follow the new name.
        assertEquals(1, registry.adoptAccount(device.publisherId(), TestMinecraftLinks.ACCOUNT,
                TestMinecraftLinks.ACCOUNT, "Renamed_2"));
        assertEquals("Renamed_2", registry.list().getFirst().publisherName());
        assertThrows(IllegalArgumentException.class, () -> registry.adoptAccount(
                device.publisherId(), TestMinecraftLinks.ACCOUNT, TestMinecraftLinks.ACCOUNT, "bad name"));
    }

    @Test
    void anUpdateMovesAPreLinkRecordToTheAccountThatConfirmedIt() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH).withPublisherName("Tester_1");
        CatalogPublicationRegistry registry = registryWithRoute(device);
        CatalogRouteSummary confirmed = new CatalogRouteSummary(
                ROUTE_ID, "Route", "A useful route description.", "Tester_1",
                TestMinecraftLinks.ACCOUNT, true, CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub",
                1, 1, 9, 2, 0, "", "", "/r/" + ROUTE_ID, List.of(), "", "", false);

        CatalogPublication updated = registry.recordUpdate(ROUTE_ID,
                List.of(TestMinecraftLinks.ACCOUNT, device.publisherId()), confirmed, null);

        assertEquals(TestMinecraftLinks.ACCOUNT, updated.publisherId());
        assertEquals(2, updated.version());
        assertTrue(registry.remove(ROUTE_ID, List.of(TestMinecraftLinks.ACCOUNT)));
    }

    private static CatalogPublishRequest request(String publisherName) {
        return new CatalogPublishRequest(
                PAYLOAD, "Route", "A useful route description.",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
    }

    private CatalogPublicationRegistry registryWithRoute(PublisherIdentity identity) {
        Path path = temporaryDirectory.resolve(
                "registry-" + System.nanoTime() + "/publications.json");
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(path);
        registry.recordSuccessfulPublish(
                receipt(result(identity, identity.expectedAuthorName(), 1),
                        request(null), identity), API_ROOT, Instant.EPOCH);
        return registry;
    }

    private static RouteCatalogClient.Response error(int status, String code) {
        return new RouteCatalogClient.Response(status, "application/json",
                ("{\"error\":{\"code\":\"" + code
                        + "\",\"message\":\"failure\"}}")
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static CatalogPublishResult result(
            PublisherIdentity identity, String publisherName, int version) {
        return new CatalogPublishResult(new CatalogRouteSummary(
                ROUTE_ID, "Route", "A useful route description.", publisherName,
                identity.accountPublisherId(), true, CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub",
                1, 1, 9, version, 0,
                "2026-08-13T00:00:00Z", "2026-08-13T00:00:00Z",
                "/r/" + ROUTE_ID, List.of(), "", "", false));
    }

    private static String responseJson(String publisherId, String publisherName) {
        return """
                {"route":{
                  "id":"Abcdefghijklmnopqrstuv","title":"Route",
                  "description":"A useful route description.",
                  "authorName":"%s","publisherId":"%s",
                  "publisherVerified":true,"visibility":"unlisted",
                  "zoneId":"hub","zoneLabel":"Hub",
                  "waypointCount":1,"groupCount":1,"codecVersion":9,"version":1,
                  "createdAt":"2026-08-13T00:00:00Z",
                  "updatedAt":"2026-08-13T00:00:00Z",
                  "sharePath":"/r/Abcdefghijklmnopqrstuv"
                },"manageToken":"discarded-token"}
                """.formatted(publisherName, publisherId);
    }

    private static CatalogPublishReceipt receipt(
            CatalogPublishResult result,
            CatalogPublishRequest request,
            PublisherIdentity identity) {
        CatalogProtocol.PublishExpectation expectation =
                CatalogProtocol.validatePreparedPublishRequest(request, identity,
                        CatalogProtocol.prepareCatalogPayload(List.of(catalogRoute())));
        return CatalogProtocol.validatePublishResponse(
                result, request, identity, expectation);
    }

    private static String catalogPayload() {
        return WaypointCodec.encodeCatalog(List.of(catalogRoute()));
    }

    private static WaypointGroup catalogRoute() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.add(new Waypoint(1, 64, 2, "Start", 0x44AA66, 0, 0.0));
        return group;
    }

    private static final class RecordingAsyncTransport implements RouteCatalogClient.Transport {
        private final CompletableFuture<RouteCatalogClient.Response> response;
        private HttpRequest request;

        private RecordingAsyncTransport(CompletableFuture<RouteCatalogClient.Response> response) {
            this.response = response;
        }

        @Override
        public CompletableFuture<RouteCatalogClient.Response> send(HttpRequest request, int maximumBytes) {
            this.request = request;
            return response;
        }
    }

    private static final class RecordingTransport implements RouteCatalogClient.Transport {
        private final RouteCatalogClient.Response response;
        private HttpRequest request;

        private RecordingTransport(RouteCatalogClient.Response response) {
            this.response = response;
        }

        @Override
        public CompletableFuture<RouteCatalogClient.Response> send(
                HttpRequest request, int maximumBytes) {
            this.request = request;
            return CompletableFuture.completedFuture(response);
        }
    }
}
