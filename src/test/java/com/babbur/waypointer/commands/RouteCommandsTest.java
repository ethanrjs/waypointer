package com.babbur.waypointer.commands;

import com.babbur.waypointer.TestServices;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteIds;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteCommandsTest {

    private final ActiveGroupManager manager = new ActiveGroupManager();
    private final WaypointerConfig config = new WaypointerConfig();
    private final Messages messages = new Messages();
    private final WaypointerRouteCommands routes = new WaypointerRouteCommands(TestServices.of(manager, config), null);
    private final WaypointerWaypointCommands waypoints =
            new WaypointerWaypointCommands(TestServices.of(manager, config), null, routes);
    private final RouteTargets targets = new RouteTargets(manager);

    private WaypointGroup route(String name, int points) {
        WaypointGroup route = WaypointGroup.create(name, "hub");
        for (int i = 0; i < points; i++) route.add(Waypoint.at(i * 10, 70, i));
        manager.add(route);
        return route;
    }

    @Test
    void targetIsThePinnedRouteThenTheLastEditedThenTheFirstShown() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = route("First", 2);
        WaypointGroup second = route("Second", 2);
        WaypointGroup third = route("Third", 2);

        assertSame(first, targets.target().route());
        assertEquals(RouteTargets.Reason.FIRST, targets.target().reason());

        manager.noteRouteEdited(second);
        assertSame(second, targets.target().route());
        assertEquals(RouteTargets.Reason.EDITED, targets.target().reason());

        manager.setRecordingTarget(third);
        assertSame(third, targets.target().route());
        assertEquals(RouteTargets.Reason.PINNED, targets.target().reason());

        third.setEnabled(false);
        assertSame(second, manager.targetRoute(), "a hidden pin falls back to the last edited route");
    }

    @Test
    void routesAreNamedByListNumberExactNameOrUniquePrefix() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup ruby = route("Ruby route", 1);
        WaypointGroup rubyShort = route("Ruby", 1);
        WaypointGroup topaz = route("Topaz shortcut", 1);
        topaz.setEnabled(false);
        route("Elsewhere", 1).setZoneId("garden");

        assertEquals(List.of(ruby, rubyShort, topaz), targets.listed(), "hidden routes are listed too");
        assertSame(rubyShort, targets.route("2").value());
        assertSame(rubyShort, targets.route("ruby").value(), "an exact name beats a prefix");
        assertSame(topaz, targets.route("\"Topaz\"").value());
        assertFalse(targets.route("Ru").ok(), "two routes start with Ru");
        assertFalse(targets.route("4").ok());
        assertFalse(targets.route("Elsewhere").ok(), "routes in other zones are not listed");
    }

    @Test
    void waypointsAreNamedByTheLabelsTheEditorShows() {
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        for (int i = 0; i < 4; i++) route.add(Waypoint.at(i, 0, 0));
        route.toggleSubwaypoint(2);

        assertEquals(0, RouteTargets.waypoint(route, "1").value());
        assertEquals(1, RouteTargets.waypoint(route, "#2").value());
        assertEquals(2, RouteTargets.waypoint(route, "2.1").value());
        assertEquals(3, RouteTargets.waypoint(route, "3").value(), "#3 is the fourth stored waypoint");
        assertEquals("2.1", RouteTargets.label(route, 2));
        for (String bad : List.of("0", "4", "2.2", "1.1", "x", "", "2.", "1.2.3")) {
            assertFalse(RouteTargets.waypoint(route, bad).ok(), bad);
        }
    }

    @Test
    void routeAndWaypointCommandsChangeOnlyTheTargetRouteAndNameIt() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = route("First", 3);
        WaypointGroup second = route("Second", 3);

        assertEquals(1, routes.runTarget(messages.source(), "2"));
        assertEquals(1, waypoints.runRemove(messages.source(), "2"));
        assertEquals(1, routes.runSetMode(messages.source(), null, "all"));
        assertEquals(1, routes.runSetRadius(messages.source(), null, 4.5));
        assertEquals(1, waypoints.runRename(messages.source(), "1", "Start"));

        assertEquals(3, first.size(), "the first shown route is untouched");
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, first.loadMode());
        assertEquals(2, second.size());
        assertEquals(WaypointGroup.LoadMode.STATIC, second.loadMode());
        assertEquals(4.5, second.defaultRadius());
        assertEquals("Start", second.get(0).name());
        for (Component reply : messages.feedback) {
            assertTrue(reply.getString().startsWith("Second"), "every reply names the route: " + reply.getString());
        }
        assertTrue(messages.errors.isEmpty());
    }

    @Test
    void subwaypointLabelsAddressTheRightWaypoint() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup route = route("Route", 4);
        route.toggleSubwaypoint(2);
        int subX = route.get(2).x();
        int thirdX = route.get(3).x();

        assertEquals(1, waypoints.runRemove(messages.source(), "2.1"));
        assertEquals(3, route.size());
        assertTrue(route.waypoints().stream().noneMatch(w -> w.x() == subX));
        assertEquals(thirdX, route.get(2).x(), "removing 2.1 must not touch #3");
    }

    @Test
    void flagsFollowTheEditorsRules() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup route = route("Route", 3);
        route.toggleSubwaypoint(1);

        assertEquals(0, waypoints.runSetFlag(messages.source(), "1", "tiny", "on"), "tiny is for subwaypoints");
        assertEquals(1, waypoints.runSetFlag(messages.source(), "1.1", "tiny", "on"));
        assertTrue(route.get(1).hasFlag(Waypoint.FLAG_SMALL_SUBWAYPOINT));
        assertEquals(0, waypoints.runSetFlag(messages.source(), "1", "stand-to-skip", "on"),
                "skip rules only exist in dungeon rooms");
        assertEquals(1, waypoints.runSetFlag(messages.source(), "2", "los", "toggle"));
        assertTrue(route.get(2).hasFlag(Waypoint.FLAG_DEPTH_CHECKED));
        assertEquals(0, waypoints.runSetFlag(messages.source(), "2", "sparkly", "on"));
        assertEquals(3, messages.errors.size());
    }

    @Test
    void hidingTheTargetMovesTheTargetAndShowAcceptsAName() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = route("First", 1);
        WaypointGroup second = route("Second", 1);

        assertEquals(1, routes.runSetShown(messages.source(), null, false));
        assertFalse(first.enabled());
        assertSame(second, manager.targetRoute());
        assertEquals(1, routes.runSetShown(messages.source(), "First", true));
        assertTrue(first.enabled());
        assertEquals(2, routes.runSetAllShown(messages.source(), false));
        assertNull(manager.targetRoute());
        assertEquals(0, routes.runRename(messages.source(), null, "Nope"), "no shown route, no target");
    }

    @Test
    void newRoutesBecomeTheTargetAndKeepAnExistingPin() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup pinned = route("Pinned", 1);
        manager.setRecordingTarget(pinned);

        assertEquals(1, routes.runCreate(messages.source(), "Fresh"));
        WaypointGroup fresh = targets.route("Fresh").value();
        assertSame(fresh, manager.recordingTarget(), "a pin moves to the new route");
        assertSame(fresh, manager.targetRoute());
        assertEquals(0, routes.runCreate(messages.source(), "  "));
    }

    @Test
    void foldersCanBeMadeFilledRenamedAndRemoved() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup route = route("Route", 1);

        assertEquals(1, routes.runCreateFolder(messages.source(), "Gem stuff"));
        assertEquals(1, routes.runSetFolder(messages.source(), null, "gem"));
        assertEquals("Gem stuff", manager.folderForGroup(route.id()).name());
        assertEquals(1, routes.runRenameFolder(messages.source(), "\"Gem stuff\"", "Gemstones"));
        assertEquals("Gemstones", manager.folderForGroup(route.id()).name());
        assertEquals(1, routes.runSetFolder(messages.source(), null, null));
        assertNull(manager.folderForGroup(route.id()));
        assertEquals(0, routes.runDeleteFolder(messages.source(), "Gemstones", false), "deleting a folder asks first");
        assertEquals(1, manager.foldersForZone("hub").size());
        assertEquals(0, routes.runDeleteFolder(messages.source(), "Gem", true), "a prefix is not enough to delete");
        assertEquals(1, routes.runDeleteFolder(messages.source(), "Gemstones", true));
        assertTrue(manager.foldersForZone("hub").isEmpty());
    }

    @Test
    void colorsProgressAndOrderMatchTheEditor() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup route = route("Route", 4);

        assertEquals(1, waypoints.runSetColor(messages.source(), "2", "#123456"));
        assertTrue(route.get(1).hasFlag(Waypoint.FLAG_LOCKED_COLOR));
        assertEquals(1, waypoints.runResetColor(messages.source(), "2"));
        assertFalse(route.get(1).hasFlag(Waypoint.FLAG_LOCKED_COLOR));

        assertEquals(1, waypoints.runSetCurrent(messages.source(), "3"));
        assertEquals(2, route.currentIndex());
        assertEquals(1, waypoints.runReset(messages.source(), null));
        assertEquals(0, route.currentIndex());

        int lastX = route.get(3).x();
        assertEquals(1, waypoints.runStep(messages.source(), "4", -1));
        assertEquals(lastX, route.get(2).x());
        assertEquals(0, waypoints.runStep(messages.source(), "1", -1), "the first waypoint cannot move up");

        assertEquals(1, routes.runSetColorMode(messages.source(), null, "paint"));
        assertTrue(route.paintEnabled());
        assertEquals(1, routes.runSetColor(messages.source(), null, "4FE05A"));
        assertFalse(route.paintEnabled());
        assertEquals(WaypointGroup.GradientMode.STATIC, route.gradientMode());
    }

    @Test
    void parsersAcceptTheEditorWordsAndOldSpellings() {
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, WaypointerRouteCommands.parseLoadMode("step"));
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, WaypointerRouteCommands.parseLoadMode("step-by-step"));
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, WaypointerRouteCommands.parseLoadMode("sequence"));
        assertEquals(WaypointGroup.LoadMode.STATIC, WaypointerRouteCommands.parseLoadMode("all"));
        assertEquals(WaypointGroup.LoadMode.STATIC, WaypointerRouteCommands.parseLoadMode("static"));
        assertNull(WaypointerRouteCommands.parseLoadMode("sometimes"));
        assertTrue(WaypointerRouteCommands.parseToggleState(null, false));
        assertFalse(WaypointerRouteCommands.parseToggleState("off", true));
        assertNull(WaypointerRouteCommands.parseToggleState("maybe", true));
        assertEquals(WaypointerWaypointCommands.Flag.HIDE_AFTER_PARENT,
                WaypointerWaypointCommands.Flag.parse("hap"));
        assertEquals(WaypointerWaypointCommands.Flag.LINE_OF_SIGHT,
                WaypointerWaypointCommands.Flag.parse("line_of_sight"));
    }

    private static final class Messages {
        final List<Component> feedback = new ArrayList<>();
        final List<Component> errors = new ArrayList<>();

        FabricClientCommandSource source() {
            return (FabricClientCommandSource) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[]{FabricClientCommandSource.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "sendFeedback" -> {
                            feedback.add((Component) args[0]);
                            yield null;
                        }
                        case "sendError" -> {
                            errors.add((Component) args[0]);
                            yield null;
                        }
                        case "toString" -> "Messages";
                        default -> throw new AssertionError("Unexpected call: " + method.getName());
                    });
        }
    }
    @Test
    void routeAndWaypointIdsReachRoutesInAnyZone() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup here = route("Here", 2);
        WaypointGroup divan = route("Divan", 3);
        divan.setZoneId("crystal_hollows_structure_mines_of_divan");
        manager.fireDataChanged();

        assertEquals("@mod1", RouteIds.routeId(divan));
        assertSame(divan, targets.route("@mod1").value());
        assertSame(divan, targets.route("@MOD:1#2").value(), "a waypoint ID names its route");
        assertFalse(targets.route("@mod2").ok());
        assertFalse(targets.route("@nope").ok());

        assertEquals(1, waypoints.runRename(messages.source(), "@mod1#2", "Lever"));
        assertEquals("Lever", divan.get(1).name());
        assertEquals("", here.get(1).name(), "the target route is untouched");
        assertEquals(0, waypoints.runRename(messages.source(), "@mod1", "Lever"), "a route ID alone names no waypoint");
        assertEquals(0, waypoints.runRename(messages.source(), "@mod1#9", "Lever"));
    }

    @Test
    void exportIdsSelectRoutesAndSingleWaypointsInOrder() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = route("First", 2);
        WaypointGroup second = route("Second", 3);
        second.toggleSubwaypoint(1);

        WaypointerShareCommands.ExportSelection selection =
                WaypointerShareCommands.exportSelection(manager, "@hub2#1.1, @hub1 @hub1");

        assertNull(selection.error());
        assertEquals(2, selection.groups().size(), "a repeated route is exported once");
        WaypointGroup single = selection.groups().get(0);
        assertEquals("Second #1.1", single.name());
        assertEquals(1, single.size());
        assertFalse(single.isSubwaypoint(0));
        assertEquals(second.get(1).x(), single.get(0).x());
        assertSame(first, selection.groups().get(1));
        assertEquals(3, second.size(), "exporting one waypoint leaves the route alone");

        assertNotNull(WaypointerShareCommands.exportSelection(manager, "@hub9").error());
        assertNotNull(WaypointerShareCommands.exportSelection(manager, "hub:1").error());
        assertNotNull(WaypointerShareCommands.exportSelection(manager, "  ").error());
    }

    @Test
    void waypointsOfOneRouteExportAlongsideEachOtherAndTheRoute() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup route = route("First", 3);

        WaypointerShareCommands.ExportSelection selection =
                WaypointerShareCommands.exportSelection(manager, "@hub1#1 @hub1#2 @hub1");

        assertNull(selection.error());
        assertEquals(3, selection.groups().size());
        assertEquals(3, selection.groups().stream().map(WaypointGroup::id).distinct().count(),
                "each exported route has an ID of its own");
        assertEquals(route.get(1).x(), selection.groups().get(1).get(0).x());
        // What the export does next: it refuses routes that share an ID.
        com.babbur.waypointer.codec.RouteLibraryMetadata.captureForExport(manager, selection.groups(), false);
    }

    @Test
    void idSuggestionsCompleteRoutesThenWaypoints() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        route("First", 2);
        WaypointGroup divan = route("Divan", 2);
        divan.setZoneId("crystal_hollows_structure_mines_of_divan");
        manager.fireDataChanged();

        assertEquals(List.of("@mod1"), suggestions("@m", false));
        assertEquals(List.of("@hub1#"), suggestions("@h", true));
        assertEquals(List.of("@mod1#1", "@mod1#2"), suggestions("@mod1#", true));
        assertEquals(List.of("@hub1", "@mod"), suggestions("@", false),
                "a bare @ lists this area's routes and the other areas' prefixes");
        assertEquals(List.of("@mod1"), suggestions("@mod:", false), "the colon form completes too");
        assertEquals(List.of("@mod", "@mod1"), suggestions("@div", false),
                "a route or area name finds its ID");
        assertEquals(List.of("@mod:1#1", "@mod:1#2"), suggestions("@mod:1#", true),
                "waypoints keep the route form that was typed");
    }

    @Test
    void compactAndColonIdsNameTheSameRoute() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup divan = route("Divan", 2);
        divan.setZoneId("crystal_hollows_structure_mines_of_divan");
        manager.fireDataChanged();
        assertSame(divan, manager.findRoute(RouteIds.parse("@mod1")));
        assertSame(divan, manager.findRoute(RouteIds.parse("@mod:1")));
        assertSame(divan, manager.findRoute(RouteIds.parse("@MOD1")));
    }

    @Test
    void moveAcceptsFullIdsAtBothEndsAndRejectsAnotherRoute() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup current = route("Current", 2);
        manager.setRecordingTarget(current);
        WaypointGroup divan = route("Divan", 5);
        divan.setZoneId("crystal_hollows_structure_mines_of_divan");
        manager.fireDataChanged();
        int firstX = divan.get(0).x();
        assertEquals(1, waypoints.runMoveTo(messages.source(), "@mod1#1", "@mod1#5"));
        assertEquals(firstX, divan.get(4).x());
        assertSame(current, manager.recordingTarget());
        assertEquals(0, waypoints.runMoveTo(messages.source(), "@mod1#1", "@hub1#2"));
        assertEquals(1, messages.errors.size());
        assertEquals(1, waypoints.runMoveTo(messages.source(), "@mod1#5", "1"));
        assertEquals(firstX, divan.get(0).x());
    }

    @Test
    void explicitRouteActionsDoNotChangeTheRecordingTarget() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup current = route("Current", 2);
        WaypointGroup other = route("Other", 2);
        manager.setRecordingTarget(current);
        assertEquals(1, routes.withRoute(messages.source(), "@hub2", route -> routes.runRename(messages.source(), route, "Renamed")));
        assertEquals("Renamed", other.name());
        assertEquals("Current", current.name());
        assertSame(current, manager.recordingTarget());
        assertEquals(1, routes.runRename(messages.source(), null, "Still current"));
        assertEquals("Still current", current.name());
        assertEquals(0, routes.withRoute(messages.source(), "@hub99", route -> { throw new AssertionError(); }));
    }

    /** A message with its arguments spelled out; translations are not loaded in unit tests. */
    private static String flat(Component message) {
        StringBuilder out = new StringBuilder();
        if (message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translated) {
            out.append(translated.getKey());
            for (Object argument : translated.getArgs()) {
                out.append(' ').append(argument instanceof Component part ? flat(part) : String.valueOf(argument));
            }
        } else {
            out.append(message.getContents() instanceof net.minecraft.network.chat.contents.PlainTextContents plain
                    ? plain.text() : "");
        }
        for (Component sibling : message.getSiblings()) out.append(flat(sibling));
        return out.toString();
    }

    private List<String> suggestions(String typed, boolean forWaypoint) {
        SuggestionsBuilder builder = new SuggestionsBuilder(typed, 0);
        WaypointerCommandSuggestions.suggestIds(manager, builder, forWaypoint);
        return builder.build().getList().stream().map(Suggestion::getText).toList();
    }



    @Test
    void deletingARouteByIdAsksForAConfirmThatNamesThatRoute() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup target = route("Target", 2);
        WaypointGroup other = route("Other", 2);
        other.setZoneId("garden");
        manager.fireDataChanged();
        String id = RouteIds.routeId(other);

        assertEquals(0, routes.withRoute(messages.source(), id, route -> routes.runDelete(messages.source(), route, false)));
        String ask = flat(messages.feedback.get(messages.feedback.size() - 1));
        assertTrue(ask.contains("/waypointer route " + id + " delete confirm"), ask);

        assertEquals(0, routes.runDelete(messages.source(), null, false));
        ask = flat(messages.feedback.get(messages.feedback.size() - 1));
        assertTrue(ask.contains("/waypointer route delete confirm"), ask);

        assertEquals(1, routes.withRoute(messages.source(), id, route -> routes.runDelete(messages.source(), route, true)));
        assertNull(manager.get(other.id()));
        assertNotNull(manager.get(target.id()), "the recording target survives deleting another route by ID");
    }

    @Test
    void idsWithoutAZoneUseTheCurrentZoneAndMissesSayWhy() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = route("First", 2);
        WaypointGroup second = route("Second", 3);

        assertSame(second, targets.route("@2").value());
        assertEquals(1, waypoints.runRename(messages.source(), "@2#3", "End"));
        assertEquals("End", second.get(2).name());
        assertEquals("", first.get(1).name());

        String wrongNumber = flat(targets.route("@hub9").error());
        assertTrue(wrongNumber.contains("@hub1") && wrongNumber.contains("@hub2"), wrongNumber);
        String emptyZone = flat(targets.route("@rift1").error());
        assertTrue(emptyZone.contains("Rift"), emptyZone);

        assertEquals(List.of("@2#1", "@2#2", "@2#3"), suggestions("@2#", true));
        for (int i = 0; i < 9; i++) route("Filler " + i, 1);
        assertEquals(List.of("@1#", "@10#", "@11#"), suggestions("@1", true));
    }

    @Test
    void clearRemovesTheListedRoutesAndLeavesTempAndRuntimeOnes() {
        manager.onZoneChanged(new Zone("dungeon_m7", "Master Mode M7"));
        WaypointGroup here = route("Here", 1);
        here.setZoneId("dungeon_m7");
        WaypointGroup shared = route("Shared", 1);
        shared.setZoneId("dungeon_f7");
        WaypointGroup elsewhere = route("Elsewhere", 1);
        WaypointGroup temp = manager.getOrCreateTempGroup();
        WaypointGroup markers = WaypointGroup.create("Markers", "dungeon_m7");
        markers.setRuntimeOnly(true);
        manager.add(markers);
        assertEquals(List.of(here, shared), targets.listed());

        assertEquals(0, routes.runClearZone(messages.source(), false));
        assertEquals(5, manager.allGroupsList().size(), "nothing goes before the confirm");

        assertEquals(2, routes.runClearZone(messages.source(), true));
        assertNull(manager.get(here.id()));
        assertNull(manager.get(shared.id()));
        assertSame(elsewhere, manager.get(elsewhere.id()));
        assertSame(temp, manager.get(temp.id()));
        assertSame(markers, manager.get(markers.id()));
        assertEquals(0, routes.runClearZone(messages.source(), true), "only temp and runtime routes are left");
    }

    @Test
    void routesMoveOnlyToZonesThatExist() {
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup first = route("First", 1);
        WaypointGroup second = route("Second", 1);
        route("Custom", 1).setZoneId("new_island");

        assertEquals(0, routes.runSetZone(messages.source(), null, "hbu"));
        assertEquals(0, routes.runSetZone(messages.source(), null, "Hbu Island"));
        assertEquals("hub", first.zoneId());
        assertEquals(2, messages.errors.size());

        assertEquals(1, routes.runSetZone(messages.source(), null, "new_island"), "a zone that already holds a route");
        assertEquals("new_island", first.zoneId());
        assertEquals(1, routes.runSetZone(messages.source(), null, "the_park"));
        assertEquals("the_park", second.zoneId());
    }
}
