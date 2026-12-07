package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteListRowsTest {

    @Test
    void rowsAreReusedUntilTheRoutesTheSearchOrTheZoneChange() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.add(WaypointGroup.create("First", "hub"));
        AtomicLong clock = new AtomicLong();
        RouteListRows rows = new RouteListRows(manager, clock::get);
        rows.listen();

        List<RouteListRows.Row> first = rows.rows("hub", "");
        assertSame(first, rows.rows("hub", ""), "an unchanged frame reuses the model");

        manager.add(WaypointGroup.create("Second", "hub"));
        List<RouteListRows.Row> afterAdd = rows.rows("hub", "");
        assertEquals(2, afterAdd.size(), "a data event rebuilds the rows");

        assertEquals(1, rows.rows("hub", "sec").size(), "a new search rebuilds the rows");
        assertEquals(0, rows.rows("garden", "").size(), "a new zone rebuilds the rows");

        rows.stopListening();
        manager.add(WaypointGroup.create("Third", "hub"));
        List<RouteListRows.Row> stale = rows.rows("hub", "");
        assertSame(stale, rows.rows("hub", ""));
        clock.addAndGet(5_000);
        assertEquals(3, rows.rows("hub", "").size(), "silent changes still show up after a while");
    }

    @Test
    void menuDeleteCountsAndDeletesTheSameRoutes() {
        WaypointGroup a = WaypointGroup.create("A", "hub");
        WaypointGroup b = WaypointGroup.create("B", "hub");
        WaypointGroup c = WaypointGroup.create("C", "hub");

        assertEquals(List.of(a, b), WaypointerScreen.deleteTargets(a, Set.of(a.id(), b.id()), List.of(a, b)));
        assertEquals(List.of(c), WaypointerScreen.deleteTargets(c, Set.of(a.id(), b.id()), List.of(a, b)),
                "a row outside the selection deletes only itself");
        assertEquals(List.of(a), WaypointerScreen.deleteTargets(a, Set.of(a.id(), b.id()), List.of()),
                "routes hidden by the search are not deleted");
    }

    @Test
    void showAllRestoresEveryRouteHideAllHid() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup floor = WaypointGroup.create("F7 route", "dungeon_f7");
        WaypointGroup master = WaypointGroup.create("M7 route", "dungeon_m7");
        manager.addAll(List.of(floor, master));

        List<WaypointGroup> shown = RouteVisibility.shownRoutes(manager, "dungeon_m7");
        assertEquals(2, shown.size(), "floor routes also run in master mode");
        RouteVisibility.setAll(manager, null, shown, false);

        List<WaypointGroup> hidden = RouteVisibility.hiddenRoutes(manager, "dungeon_m7");
        assertEquals(2, hidden.size(), "show all finds the same routes hide all hid");
        RouteVisibility.setAll(manager, null, hidden, true);
        assertTrue(floor.enabled() && master.enabled());
    }
}
