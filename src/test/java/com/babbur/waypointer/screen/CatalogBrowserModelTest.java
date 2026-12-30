package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogInstallState;
import com.babbur.waypointer.catalog.CatalogPage;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogBrowserModelTest {
    private static final String API_ROOT = "https://catalog.example/api/";
    private static final String HASH = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

    @Test
    void notInstalledCheckboxIncludesUpdatesAndRepairsAndPreservesLoadedPages() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        ActiveGroupManager manager = new ActiveGroupManager();
        CatalogRouteSummary installed = summary("AAAAAAAAAAAAAAAAAAAAAA", "Installed", 1);
        CatalogRouteSummary missing = summary("BBBBBBBBBBBBBBBBBBBBBB", "Missing", 1);
        CatalogRouteSummary update = summary("CCCCCCCCCCCCCCCCCCCCCC", "Update", 1);
        CatalogRouteSummary repair = summary("DDDDDDDDDDDDDDDDDDDDDD", "Repair", 2);
        manager.addAll(List.of(tagged(installed, 0), tagged(update, 0), tagged(repair, 0)));
        update = copy(update, 2, update.codecVersion(), 1, 1, "hub");
        model.applyPage(new CatalogPage(List.of(installed, missing, update, repair), true, "next"), false);
        model.select(installed);
        model.filterInstalled(API_ROOT, manager, true);
        assertEquals(List.of(repair, update, missing), model.routes());
        assertNull(model.selectedRoute());
        assertEquals("next", model.nextCursor());
        CatalogRouteSummary next = summary("EEEEEEEEEEEEEEEEEEEEEE", "Next", 1);
        model.scrollBy(1, 1);
        model.applyPage(new CatalogPage(List.of(next), false, null), true);
        model.filterInstalled(API_ROOT, manager, true);
        assertEquals(List.of(repair, update, missing, next), model.routes());
        assertEquals(1, model.scrollOffset());
        model.filterInstalled(API_ROOT, manager, false);
        assertEquals(List.of(repair, update, missing, next, installed), model.routes(),
                "installed, up-to-date routes go last");
        model.filterInstalled(API_ROOT, manager, true);
        model.beginRefresh();
        model.filterInstalled(API_ROOT, manager, false);
        assertTrue(model.routes().isEmpty());
    }

    @Test
    void sortsAndTagFilterReorderOnlyTheLoadedRoutes() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        ActiveGroupManager manager = new ActiveGroupManager();
        CatalogRouteSummary quiet = summary("AAAAAAAAAAAAAAAAAAAAAA", "Quiet", 1);
        CatalogRouteSummary busy = withInstallsAndTags(summary("BBBBBBBBBBBBBBBBBBBBBB", "Busy", 1), 90,
                List.of(CatalogRouteSummary.TAG_MINING_CULT));
        CatalogRouteSummary alpha = withInstallsAndTags(summary("CCCCCCCCCCCCCCCCCCCCCC", "Alpha", 1), 5, List.of());
        model.applyPage(new CatalogPage(List.of(quiet, busy, alpha), false, null), false);

        model.filterInstalled(API_ROOT, manager, false);
        assertEquals(List.of(busy, alpha, quiet), model.routes(), "recommended favours installs away from home");
        assertTrue(model.setSort(CatalogBrowserModel.Sort.POPULAR));
        model.filterInstalled(API_ROOT, manager, false);
        assertEquals(List.of(busy, alpha, quiet), model.routes());
        model.setSort(CatalogBrowserModel.Sort.NAME);
        model.filterInstalled(API_ROOT, manager, false);
        assertEquals(List.of(alpha, busy, quiet), model.routes());

        assertTrue(model.anyLoadedRouteHas(CatalogRouteSummary.TAG_MINING_CULT));
        model.setTagFilter(CatalogRouteSummary.TAG_MINING_CULT);
        model.filterInstalled(API_ROOT, manager, false);
        assertEquals(List.of(busy), model.routes());
        model.setTagFilter(null);
        model.filterInstalled(API_ROOT, manager, false);
        assertEquals(3, model.routes().size());
    }

    private static CatalogRouteSummary withInstallsAndTags(CatalogRouteSummary route, long installs, List<String> tags) {
        return new CatalogRouteSummary(route.id(), route.title(), route.description(), route.authorName(),
                route.publisherId(), route.publisherVerified(), route.visibility(), route.zoneId(), route.zoneLabel(),
                route.waypointCount(), route.groupCount(), route.codecVersion(), route.version(), installs,
                route.createdAt(), route.updatedAt(), route.sharePath(), tags, "", "", false);
    }

    @Test
    void pagesAppendByIdentityAndReconcileSelection() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        CatalogRouteSummary first = summary("AAAAAAAAAAAAAAAAAAAAAA", "First", 1);
        CatalogRouteSummary second = summary("BBBBBBBBBBBBBBBBBBBBBB", "Second", 1);

        model.applyPage(new CatalogPage(List.of(first), true, "next"), false);
        assertEquals("next", model.nextCursor());
        assertTrue(model.select(first));
        assertSame(first, model.selectedRoute());

        CatalogRouteSummary replacement = summary(first.id(), "Replacement", 1);
        model.applyPage(new CatalogPage(List.of(replacement, second), false, null), true);

        assertEquals(List.of(replacement, second), model.routes());
        assertSame(replacement, model.selectedRoute());
        assertNull(model.nextCursor());

        model.applyPage(new CatalogPage(List.of(second), false, null), false);
        assertNull(model.selectedRoute());
    }

    @Test
    void pendingSearchClearsTheOldInstallTargetAndSubmitsOnlyOnce() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        CatalogRouteSummary route = summary("AAAAAAAAAAAAAAAAAAAAAA", "Route", 1);
        CatalogRouteSummary second = summary("BBBBBBBBBBBBBBBBBBBBBB", "Second", 1);
        model.applyPage(new CatalogPage(List.of(route, second), true, "next"), false);
        model.select(route);
        model.scrollBy(1, 1);

        assertTrue(model.editSearch(" crystal "));
        assertTrue(model.searchPending());
        assertTrue(model.routes().isEmpty());
        assertNull(model.nextCursor());
        assertNull(model.selectedRoute());
        assertEquals(0, model.scrollOffset());
        assertEquals("crystal", model.normalizedQuery());
        assertTrue(model.submitPendingSearch());
        assertFalse(model.searchPending());
        assertFalse(model.submitPendingSearch());
    }

    @Test
    void refreshClearsSearchStateAndOnlyFullReloadFailuresDropRows() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        CatalogRouteSummary route = summary("AAAAAAAAAAAAAAAAAAAAAA", "Route", 1);
        model.editSearch("crystal");
        model.applyPage(new CatalogPage(List.of(route), true, "next"), false);
        model.select(route);

        model.beginRefresh();
        assertFalse(model.searchPending());
        assertTrue(model.routes().isEmpty());
        assertNull(model.nextCursor());
        assertNull(model.selectedRouteId());
        assertEquals(0, model.scrollOffset());

        model.applyPage(new CatalogPage(List.of(route), false, null), false);
        model.select(route);
        model.markLoadFailed(true);
        assertEquals(List.of(route), model.routes());
        assertSame(route, model.selectedRoute());

        model.markLoadFailed(false);
        assertTrue(model.routes().isEmpty());
        assertNull(model.selectedRoute());
    }

    @Test
    void missingRouteResolvesToAFreshInstallState() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        CatalogInstallState state = model.installState(
                API_ROOT, new ActiveGroupManager(), null);
        assertEquals(CatalogInstallState.Action.INSTALL, state.action());
        assertEquals(0, state.localVersion());
        assertTrue(state.matchingGroupIds().isEmpty());
    }

    @Test
    void zoneFilterChangesResetPagingAndSelectionButKeepTheQuery() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        CatalogRouteSummary route = summary("AAAAAAAAAAAAAAAAAAAAAA", "Route", 1);
        model.editSearch("crystal");
        model.submitPendingSearch();
        model.applyPage(new CatalogPage(List.of(route), true, "next"), false);
        model.select(route);

        assertFalse(model.setZoneFilter(null));
        assertFalse(model.setZoneFilter(" "));
        assertNull(model.zoneFilter());

        assertTrue(model.setZoneFilter("hub"));
        assertEquals("hub", model.zoneFilter());
        assertTrue(model.routes().isEmpty());
        assertNull(model.nextCursor());
        assertNull(model.selectedRoute());
        assertEquals(0, model.scrollOffset());
        assertEquals("crystal", model.query());
        assertEquals("crystal", model.normalizedQuery());

        assertFalse(model.setZoneFilter("hub"));
        assertTrue(model.setZoneFilter(""));
        assertNull(model.zoneFilter());
    }

    @Test
    void scrollingClampsAndKeepsKeyboardSelectionVisible() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        List<CatalogRouteSummary> routes = IntStream.range(0, 10)
                .mapToObj(index -> summary(
                        "AAAAAAAAAAAAAAAAAAAAA" + index, "Route " + index, 1))
                .toList();
        model.applyPage(new CatalogPage(routes, false, null), false);

        assertTrue(model.scrollBy(50, 3));
        assertEquals(7, model.scrollOffset());
        model.scrollIntoView(1, 3);
        assertEquals(1, model.scrollOffset());
        model.scrollIntoView(9, 3);
        assertEquals(7, model.scrollOffset());
        model.clampScroll(3);
        assertEquals(7, model.scrollOffset());
        model.clampScroll(100);
        assertEquals(0, model.scrollOffset());
    }

    @Test
    void installStateComesOnlyFromSavedGroupProvenance() {
        CatalogBrowserModel model = new CatalogBrowserModel();
        ActiveGroupManager manager = new ActiveGroupManager();
        CatalogRouteSummary route = summary("AAAAAAAAAAAAAAAAAAAAAA", "Route", 2);

        assertEquals(CatalogInstallState.Action.INSTALL,
                model.installState(API_ROOT, manager, route).action());

        WaypointGroup first = tagged(route, 0);
        WaypointGroup second = tagged(route, 1);
        manager.addAll(List.of(first, second));
        assertEquals(CatalogInstallState.Action.INSTALLED,
                model.installState(API_ROOT, manager, route).action());

        second.remove(0);
        assertEquals(CatalogInstallState.Action.REPAIR,
                model.installState(API_ROOT, manager, route).action());
        manager.remove(second.id());
        assertEquals(CatalogInstallState.Action.REPAIR,
                model.installState(API_ROOT, manager, route).action());
    }

    @Test
    void installTicketContractRejectsEveryMeaningfulMetadataChange() {
        CatalogRouteSummary route = summary("AAAAAAAAAAAAAAAAAAAAAA", "Route", 1);
        assertTrue(CatalogBrowserModel.sameRouteContract(route, route));
        assertFalse(CatalogBrowserModel.sameRouteContract(
                route, summary("BBBBBBBBBBBBBBBBBBBBBB", "Route", 1)));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                copy(route, route.version() + 1, route.codecVersion(),
                        route.groupCount(), route.waypointCount(), route.zoneId())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                copy(route, route.version(), 8,
                        route.groupCount(), route.waypointCount(), route.zoneId())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                copy(route, route.version(), route.codecVersion(),
                        2, route.waypointCount(), route.zoneId())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                copy(route, route.version(), route.codecVersion(),
                        route.groupCount(), 2, route.zoneId())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                copy(route, route.version(), route.codecVersion(),
                        route.groupCount(), route.waypointCount(), "garden")));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                textCopy(route, "Other", route.description(), route.authorName(),
                        route.publisherId(), route.visibility(), route.sharePath())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                textCopy(route, route.title(), "Other", route.authorName(),
                        route.publisherId(), route.visibility(), route.sharePath())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                textCopy(route, route.title(), route.description(), "Other",
                        route.publisherId(), route.visibility(), route.sharePath())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                textCopy(route, route.title(), route.description(), route.authorName(),
                        "wp_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                        route.visibility(), route.sharePath())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                textCopy(route, route.title(), route.description(), route.authorName(),
                        route.publisherId(), CatalogPublishRequest.Visibility.PUBLIC, route.sharePath())));
        assertFalse(CatalogBrowserModel.sameRouteContract(route,
                textCopy(route, route.title(), route.description(), route.authorName(),
                        route.publisherId(), route.visibility(),
                        "/r/Zbcdefghijklmnopqrstuv")));
    }

    private static WaypointGroup tagged(CatalogRouteSummary route, int index) {
        WaypointGroup group = WaypointGroup.create("Installed", "hub");
        group.add(new Waypoint(1, 64, 2, "Point", 0xffffff, 0, 0));
        group.setCatalogProvenance(new CatalogRouteProvenance(
                API_ROOT, route.id(), route.version(), route.codecVersion(),
                HASH, index, route.groupCount()));
        return group;
    }

    private static CatalogRouteSummary summary(String id, String title, int groups) {
        return new CatalogRouteSummary(
                id, title, "A useful route description.", "Tester", "", false,
                CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, groups, 9, 1,
                0, "", "", "/r/" + id, List.of(), "", "", false);
    }

    private static CatalogRouteSummary copy(
            CatalogRouteSummary source, int version, int codecVersion,
            int groups, int waypoints, String zoneId) {
        return new CatalogRouteSummary(
                source.id(), source.title(), source.description(), source.authorName(),
                source.publisherId(), source.publisherVerified(), source.visibility(),
                zoneId, source.zoneLabel(), waypoints, groups, codecVersion, version,
                source.downloads(), source.createdAt(), source.updatedAt(), source.sharePath(), List.of(), "", "", false);
    }

    private static CatalogRouteSummary textCopy(
            CatalogRouteSummary source, String title, String description,
            String authorName, String publisherId, CatalogPublishRequest.Visibility visibility, String sharePath) {
        return new CatalogRouteSummary(
                source.id(), title, description, authorName, publisherId,
                source.publisherVerified(), visibility, source.zoneId(), source.zoneLabel(),
                source.waypointCount(), source.groupCount(), source.codecVersion(),
                source.version(), source.downloads(), source.createdAt(),
                source.updatedAt(), sharePath, List.of(), "", "", false);
    }
}
