package com.babbur.waypointer.input;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import net.minecraft.client.input.KeyEvent;
import com.babbur.waypointer.compat.InputCompat;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointerKeybindsTest {

    @Test
    void everyRegisteredKeybindHasEnglishLanguageEntry() throws IOException {
        JsonObject english = loadEnglishLang();

        assertLanguageEntry(english, WaypointerKeybinds.CATEGORY_TRANSLATION_KEY);
        for (WaypointerKeybinds.Binding binding : WaypointerKeybinds.Binding.values()) {
            assertLanguageEntry(english, binding.translationKey);
        }
    }

    @Test
    void screenKeyFallbackMatchesDefaultOpenEditorKey() {
        assertTrue(WaypointerKeybinds.isOpenEditorKey(
                new KeyEvent(InputCompat.KEY_U, 0, 0)));
        assertFalse(WaypointerKeybinds.isOpenEditorKey(
                new KeyEvent(InputCompat.KEY_Y, 0, 0)));
    }

    @Test
    void nullScreenDoesNotBlockScreenOpenCloseKey() {
        assertFalse(WaypointerKeybinds.focusedEditBox(null));
    }

    @Test
    void previousCanRecoverHiddenCompletedDungeonRoomRoute() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("spider", "Spider"));
        assertNotNull(DungeonRoomData.entry("spider"));

        WaypointGroup group = WaypointGroup.create("Room Route", "spider");
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(1, 0, 0));
        manager.add(group);
        group.advancePast(1);
        manager.fireDataChanged();

        assertEquals(0, manager.activeGroups().size());

        assertEquals(1, WaypointerKeybinds.retreatPreviousWaypointTargets(manager));
        manager.fireDataChanged();
        assertEquals(1, group.currentIndex());

        assertEquals(0, manager.activeGroups().size());
    }

    @Test
    void skipAndUnskipHelpersMoveEveryActiveRouteAndReverseEachOther() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = WaypointGroup.create("First", "hub");
        WaypointGroup second = WaypointGroup.create("Second", "hub");
        for (WaypointGroup group : List.of(first, second)) {
            group.add(Waypoint.at(0, 0, 0));
            group.add(Waypoint.at(1, 0, 0));
            manager.add(group);
        }

        assertEquals(2, WaypointerKeybinds.skipCurrentWaypointTargets(
                manager, new WaypointerConfig()));
        assertEquals(1, first.currentIndex());
        assertEquals(1, second.currentIndex());
        assertEquals(2, WaypointerKeybinds.unskipCurrentWaypointTargets(manager));
        assertEquals(0, first.currentIndex());
        assertEquals(0, second.currentIndex());
    }

    @Test
    void skippingAndUnskippingOnlySaveWhenASavedRouteMoved() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup live = new WaypointGroup("live", "Live", "hub");
        live.setRuntimeOnly(true);
        live.add(Waypoint.at(0, 0, 0));
        live.add(Waypoint.at(1, 0, 0));
        manager.add(live);
        int[] saves = {0};
        manager.addPersistentDataListener(() -> saves[0]++);

        assertEquals(1, WaypointerKeybinds.skipCurrentWaypointTargets(manager, new WaypointerConfig()));
        assertEquals(1, WaypointerKeybinds.unskipCurrentWaypointTargets(manager));
        assertEquals(0, saves[0], "a route that is never saved moved");

        WaypointGroup saved = WaypointGroup.create("Saved", "hub");
        saved.add(Waypoint.at(0, 0, 0));
        saved.add(Waypoint.at(1, 0, 0));
        manager.add(saved);
        int savesBefore = saves[0];
        assertEquals(2, WaypointerKeybinds.skipCurrentWaypointTargets(manager, new WaypointerConfig()));
        assertTrue(saves[0] > savesBefore);
    }

    @Test
    void skippingPastTheEndLoopsOrdinaryRoutesButNotRoutesThatUseDungeonSteps() {
        WaypointerConfig config = new WaypointerConfig();
        config.setRestartRouteWhenComplete(true);
        WaypointGroup ordinary = WaypointGroup.create("Ordinary", "hub");
        WaypointGroup boss = WaypointGroup.create("Boss", "dungeon_f7");
        for (WaypointGroup group : List.of(ordinary, boss)) {
            group.add(Waypoint.at(0, 0, 0));
            group.add(Waypoint.at(1, 0, 0));
        }
        boss.set(1, boss.get(1).withFlags(Waypoint.FLAG_SKIP_ON_STAND));
        assertTrue(boss.usesDungeonSteps());

        for (WaypointGroup group : List.of(ordinary, boss)) {
            WaypointerKeybinds.skipCurrentWaypoint(group, config);
            WaypointerKeybinds.skipCurrentWaypoint(group, config);
        }

        assertEquals(0, ordinary.currentIndex());
        assertTrue(boss.isComplete());
    }

    @Test
    void addKeyIgnoresTheBlockTheRouteAlreadyEndsAt() {
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        assertFalse(WaypointerKeybinds.repeatsLastWaypoint(route, Waypoint.at(1, 64, 1)));

        route.add(Waypoint.at(0, 64, 0));
        route.add(Waypoint.at(1, 64, 1));

        assertTrue(WaypointerKeybinds.repeatsLastWaypoint(route, Waypoint.at(1, 64, 1)));
        assertFalse(WaypointerKeybinds.repeatsLastWaypoint(route, Waypoint.at(0, 64, 0)),
                "returning to an earlier block is a real waypoint");
        assertFalse(WaypointerKeybinds.repeatsLastWaypoint(route, Waypoint.at(1, 65, 1)));
    }

    private static JsonObject loadEnglishLang() throws IOException {
        try (InputStream stream = WaypointerKeybindsTest.class.getClassLoader()
                .getResourceAsStream("assets/waypointer/lang/en_us.json")) {
            assertNotNull(stream, "en_us.json must be available as a test resource");
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }

    private static void assertLanguageEntry(JsonObject english, String translationKey) {
        assertTrue(english.has(translationKey), "Missing language key " + translationKey);
        assertFalse(english.get(translationKey).getAsString().isBlank(),
                "Blank language value for " + translationKey);
    }
}
