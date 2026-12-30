package com.babbur.waypointer.commands;

import com.babbur.waypointer.TestServices;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.babbur.waypointer.dungeon.DungeonRoomWaypointPlacement;
import com.babbur.waypointer.chat.ChatImportCache;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.Direction;
import com.babbur.waypointer.dungeon.DungeonDetectionConfidence;
import com.babbur.waypointer.dungeon.DungeonRoom;
import com.babbur.waypointer.dungeon.DungeonRoomShape;
import com.babbur.waypointer.dungeon.DungeonRoomType;
import com.babbur.waypointer.input.WaypointAddFlow;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
class WaypointerCommandTreeTest {

    @Test
    void registerAddsEveryBranchAndRedirectsAliases() throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = registeredDispatcher();
        List<String> branches = List.of(
                "help", "gui", "settings", "community", "routes", "edit", "editmode", "appearance",
                "publish", "minimap", "debug", "list", "target", "waypoints", "route", "folder",
                "show", "hide", "clear", "add", "insert", "remove", "move", "waypoint", "skip",
                "unskip", "skipto", "reset", "addtemp", "coords", "visible", "chattemp", "blacklist", "export", "import",
                "importfile", "importchat");

        CommandNode<FabricClientCommandSource> rootNode = dispatcher.getRoot().getChild("wp");
        assertNotNull(rootNode, "missing canonical command root wp");
        for (String branch : branches) {
            assertNotNull(rootNode.getChild(branch), "missing /wp " + branch + " command branch");
        }
        for (String removed : List.of("group", "area", "sub", "tiny", "filled", "hap", "sts", "its",
                "los", "mode", "radius")) {
            assertNull(rootNode.getChild(removed), "/wp " + removed + " was folded into route or waypoint commands");
        }
        for (String alias : List.of("waypointer", "wptr")) {
            CommandNode<FabricClientCommandSource> aliasNode = dispatcher.getRoot().getChild(alias);
            assertNotNull(aliasNode, "missing command alias " + alias);
            assertSame(rootNode, aliasNode.getRedirect(), "/" + alias + " should redirect to /wp");
            assertNotNull(aliasNode.getCommand(), "/" + alias + " should retain the root action");
        }
    }

    @Test
    void everyDocumentedCommandParsesWithoutSyntaxErrors() throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = registeredDispatcher();
        List<String> commands = List.of(
                "wp help", "wp help waypoints", "wp help all", "wptr help", "waypointer list",
                "wp gui 123e4567-e89b-12d3-a456-426614174000", "waypointer gui \"route:id with spaces\"",
                "wp gui dungeon", "wp settings", "wp community", "wp routes", "wp edit", "wp edit mode",
                "wp editmode", "wp appearance", "wp appearance route Ruby route", "wp appearance waypoint 2.1",
                "wp appearance zone", "wp appearance zone mineshaft", "wp appearance everywhere", "wp publish", "wp minimap", "wp debug",
                "wp list", "wp target", "wp target 2", "wp target Ruby route", "wp target auto",
                "wp waypoints",
                "wp route", "wp route new Fairy souls", "wp route rename Ruby route",
                "wp route delete", "wp route delete confirm", "wp route mode sequence", "wp route mode static",
                "wp route radius 4.5", "wp route skipahead", "wp route skipahead off",
                "wp route colormode gradient", "wp route color 4FE05A", "wp route gradient 00BFFF FF3040",
                "wp route color #4FE05A", "wp route gradient #00BFFF #FF3040", "wp waypoint 3 color #58C878",
                "wp folder color Gemstones #4FB3C4", "wp route @mod1 color #123456",
                "wp route zone current", "wp route zone the_park", "wp route move up", "wp route move down",
                "wp route folder Gemstones", "wp route folder none",
                "wp show 2", "wp show all", "wp hide", "wp hide Ruby route", "wp hide all",
                "wp folder new Gemstones", "wp folder rename \"Gem stuff\" Gemstones", "wp folder color Gemstones 4FB3C4", "wp folder delete Gemstones",
                "wp folder delete Gemstones confirm", "wp folder delete \"Gem stuff\" confirm",
                "wp clear", "wp clear confirm",
                "wp add", "wp add Secret Lever", "wp add at 10 64 -20", "wp add at 10 64 -20 Secret Lever",
                "wp add 10 64 -20", "wp add 10 64 -20 Secret Lever", "wp add ~ ~3 ~", "wp add rel 2 0 -5 Chest",
                "wp add at ~1 ~ ~-1", "wp insert 2 10 64 -20 Chest", "wp waypoint 3 at ~ ~1 ~",
                "wp insert 2", "wp insert 2 Chest", "wp insert 2.1 at 10 64 -20 Chest",
                "wp remove 3", "wp remove 2.1", "wp move 4 2",
                "wp waypoint 3", "wp waypoint 3 rename", "wp waypoint 3 rename Lever", "wp waypoint 3 here",
                "wp waypoint 3 at 10 64 -20", "wp waypoint 3 up", "wp waypoint 3 down",
                "wp waypoint 3 color 58C878", "wp waypoint 3 color reset", "wp waypoint 3 radius 1.5",
                "wp waypoint 3 current", "wp waypoint 3 enable", "wp waypoint 3 disable",
                "wp waypoint 4 sub", "wp waypoint 3 addsub", "wp waypoint 3 addsub Ledge",
                "wp waypoint 2.1 flag tiny", "wp waypoint 3 flag line-of-sight off",
                "wp waypoint 3 type secret", "wp waypoint 3 appearance", "wp waypoint 3 remove",
                "wp skip", "wp unskip", "wp skipto 3", "wp skipto 3.2", "wp reset",
                "wp coords", "wp coords boss", "wp coords big boss 3",
                "wp visible next 5", "wp visible next all", "wp visible previous 0", "wp visible current off",
                "wp addtemp", "wp addtemp at -5 70 9", "wp addtemp at -5 70 9 Party Chat",
                "wp addtemp at ~ ~10 ~", "wp addtemp at rel 0 3 0 Party",
                "wp chattemp 1 2 3 Babbur party", "wp blacklist", "wp blacklist add Babbur",
                "wp blacklist remove Babbur",
                "wp export", "wp export routes", "wp export config", "wp export dungeon", "wp export copypending 3", "wp export bare",
                "wp export names", "wp export nonames", "wp export @mod1", "wp export @mod1 @mod2#15,@f7:3",
                "wp target @mod1", "wp waypoint @mod1#15 rename Lever", "wp remove @mod1#2.1",
                "wp remove @mod#5", "wp remove @mod", "wp remove @mod1 confirm", "wp remove 3",
                "wp gui @mod1", "wp edit @mod1", "wp publish @mod1", "wp waypoints @mod1",
                "wp edit Ruby route", "wp publish Ruby route", "wp waypoints Ruby route",
                "wp route 2 rename Divan", "wp route \"Ruby route\" skip",
                "wp appearance waypoint @mod1#5", "wp move @mod1#1 @mod1#5",
                "wp route @mod1 rename Divan", "wp route @mod1 color 123456",
                "wp route @mod1 add", "wp route @mod1 add Chest", "wp route @mod1 add at 1 2 3 Chest",
                "wp route @mod1 skip", "wp route @mod1 unskip", "wp route @mod1 reset", "wp route skip",
                "wp route @mod1 mode static", "wp route @mod1 delete confirm",
                "wp import", "wp import WP:abc",
                "wp importfile C:\\routes\\waypoints.json", "wp importchat A1b2",
                "wp importchat config A1b2", "wp importchat dungeon A1b2", "wp importchat catalog A1b2");

        for (String command : commands) {
            ParseResults<FabricClientCommandSource> parsed = dispatcher.parse(command, null);
            assertTrue(parsed.getExceptions().isEmpty(),
                    command + " should parse without syntax errors: " + parsed.getExceptions());
            assertTrue(parsed.getReader().getRemaining().isEmpty(),
                    command + " left an unparsed suffix: " + parsed.getReader().getRemaining());
            assertNotNull(parsed.getContext().getCommand(), command + " should be runnable");
        }
    }

    @Test
    void aMistypedRouteSubcommandIsASyntaxErrorNotAnUnknownRoute() throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = registeredDispatcher();

        for (String command : List.of("wp route renam Divan", "wp route skp", "wp route Ruby skip")) {
            ParseResults<FabricClientCommandSource> parsed = dispatcher.parse(command, null);
            assertFalse(parsed.getReader().getRemaining().isEmpty(), command + " must stop at the typo");
            assertTrue(parsed.getExceptions().values().stream().anyMatch(failure ->
                            failure.getRawMessage() instanceof Component message
                                    && message.getContents() instanceof TranslatableContents key
                                    && key.getKey().equals("waypointer.command.error.route_reference_expected")),
                    command + " is reported as a typo, not looked up as a route");
        }
    }

    @Test
    void reachRadiusCommandsRejectValuesAboveTheCanonicalMaximum() throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = registeredDispatcher();

        for (String command : List.of(
                "wp route radius 100.1",
                "wp waypoint 1 radius 100.1")) {
            ParseResults<FabricClientCommandSource> parsed = dispatcher.parse(command, null);
            assertFalse(parsed.getExceptions().isEmpty(), command + " should reject unsafe reach radii");
        }
    }

    @Test
    void successfulCommandExportDoesNotShowRedundantManualCopyAction() {
        Component copied = WaypointerShareCommands.exportSuccessMessage(
                1, "WP:payload", WaypointCodec.Options.WITH_NAMES, true);
        Component failed = WaypointerShareCommands.exportSuccessMessage(
                1, "WP:payload", WaypointCodec.Options.WITH_NAMES, false);

        assertTrue(copied.getSiblings().stream()
                .noneMatch(component -> component.getStyle().getClickEvent() != null));
        Component manualCopy = failed.getSiblings().stream()
                .filter(component -> component.getStyle().getClickEvent() != null)
                .findFirst()
                .orElseThrow();
        assertInstanceOf(ClickEvent.CopyToClipboard.class, manualCopy.getStyle().getClickEvent());
    }

    @Test
    void templeAddTargetsEditedStructureAndNeverFallsThroughWhenPivotIsUnknown() {
        var manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("crystal_hollows"));
        var hollows = manager.getOrCreateActiveGroup();
        var temple = WaypointGroup.create("Temple", "crystal_hollows_structure_jungle_temple");
        manager.add(temple);
        manager.noteRouteEdited(temple);
        manager.setStructureZoneSource(temple::zoneId);
        assertEquals(temple, manager.targetRoute());
        assertEquals(-1, WaypointerWaypointCommands.addPersistentWaypointAt(manager,
                new WaypointerConfig(), new WaypointAddFlow(manager), 300, 80, 300, "Entrance"));
        assertTrue(hollows.isEmpty());
        manager.setRecordingTarget(hollows);
        assertEquals(hollows, manager.targetRoute());
        manager.setRecordingTarget(null);
        manager.setStructureZoneSource(() -> null);
        assertEquals(hollows, manager.targetRoute());
    }

    @Test
    void addPersistentWaypointAtCreatesCurrentZoneRouteWaypoint() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointerConfig config = new WaypointerConfig();

        int index = WaypointerWaypointCommands.addPersistentWaypointAt(manager, config,
                new WaypointAddFlow(manager), 10, 64, -20, null);

        List<WaypointGroup> hubGroups = manager.groupsForZone("hub");
        assertEquals(1, hubGroups.size());
        WaypointGroup group = hubGroups.get(0);
        assertEquals(0, index);
        assertEquals("Route -- hub", group.name());
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, group.loadMode());
        assertEquals(1, group.size());

        Waypoint waypoint = group.get(0);
        assertEquals(10, waypoint.x());
        assertEquals(64, waypoint.y());
        assertEquals(-20, waypoint.z());
        assertEquals("", waypoint.name());
    }

    @Test
    void addPersistentWaypointAtStoresDungeonRoomLocalCoordinates() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointerConfig config = new WaypointerConfig();
        DungeonRoom room = new DungeonRoom(
                DungeonRoomType.PUZZLE,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.SE,
                -74,
                -138,
                List.of(DungeonRoom.packSegment(-104, -168)),
                "command-room",
                "Command Room",
                DungeonDetectionConfidence.CORE_CONFIRMED);
        try {
            DungeonRoomWaypointPlacement.useRoomsFrom(() -> room);
            manager.onZoneChanged(new Zone("command-room", "Command Room"));
            WaypointGroup route = WaypointGroup.create("Route", "command-room");
            route.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
            manager.add(route);

            int index = WaypointerWaypointCommands.addPersistentWaypointAt(manager, config,
                    new WaypointAddFlow(manager), -95, 68, -121, "beam");

            Waypoint waypoint = manager.groupsForZone("command-room").get(0).get(index);
            assertEquals(21, waypoint.x());
            assertEquals(68, waypoint.y());
            assertEquals(-17, waypoint.z());
            assertEquals("beam", waypoint.name());
        } finally {
            DungeonRoomWaypointPlacement.useRoomsFrom(null);
        }
    }

    @Test
    void insertPersistentWaypointAtAcceptsZeroThroughSizeOnly() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.add(Waypoint.at(0, 64, 0));
        group.add(Waypoint.at(2, 64, 2));
        WaypointerConfig config = new WaypointerConfig();
        WaypointAddFlow addFlow = new WaypointAddFlow(new ActiveGroupManager());

        assertEquals(-1, WaypointerWaypointCommands.insertPersistentWaypointAt(
                group, config, addFlow, -1, 9, 70, 9, "Bad"));
        assertEquals(-1, WaypointerWaypointCommands.insertPersistentWaypointAt(
                group, config, addFlow, 3, 9, 70, 9, "Bad"));
        assertEquals(2, group.size());

        assertEquals(1, WaypointerWaypointCommands.insertPersistentWaypointAt(
                group, config, addFlow, 1, 1, 65, 1, "Middle"));

        assertEquals(3, group.size());
        assertEquals("Middle", group.get(1).name());
        assertEquals(1, group.get(1).x());
        assertEquals(65, group.get(1).y());
        assertEquals(1, group.get(1).z());
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, group.loadMode());
    }

    @Test
    void clearCurrentZoneGroupsRequiresConfirmAndOnlyDeletesCurrentZone() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup hubOne = WaypointGroup.create("Hub 1", "hub");
        WaypointGroup hubTwo = WaypointGroup.create("Hub 2", "hub");
        WaypointGroup dungeon = WaypointGroup.create("Dungeon", "dungeon_f7");
        manager.add(hubOne);
        manager.add(hubTwo);
        manager.add(dungeon);
        manager.onZoneChanged(new Zone("hub", "Hub"));

        assertEquals(0, WaypointerRouteCommands.clearCurrentZoneGroups(manager, false));
        assertEquals(3, manager.allGroupsList().size());

        assertEquals(2, WaypointerRouteCommands.clearCurrentZoneGroups(manager, true));

        assertEquals(List.of(dungeon), manager.allGroupsList());
        assertEquals(List.of(), manager.groupsForZone("hub"));
        assertEquals(List.of(dungeon), manager.groupsForZone("dungeon_f7"));
    }

    @Test
    void focusedGuiResolutionFindsOnlyCurrentManagerGroups() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = new WaypointGroup("route:id with spaces", "Route", "hub");
        manager.add(route);

        assertSame(route, WaypointerCommands.resolveGuiFocus(manager, route.id()));
        assertNull(WaypointerCommands.resolveGuiFocus(manager, "stale"));
        assertNull(WaypointerCommands.resolveGuiFocus(null, route.id()));
        assertNull(WaypointerCommands.resolveGuiFocus(manager, ""));
    }

    @Test
    void guiParsesFocusedIdsWithoutShadowingTheDungeonLiteral() throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = registeredDispatcher();
        CommandNode<FabricClientCommandSource> gui = dispatcher.getRoot()
                .getChild("wp").getChild("gui");

        assertNotNull(gui.getChild("dungeon"));
        assertNotNull(gui.getChild("groupId"));
        for (String command : List.of(
                "wp gui 123e4567-e89b-12d3-a456-426614174000",
                "waypointer gui \"route:id with spaces\"",
                "wp gui dungeon")) {
            ParseResults<FabricClientCommandSource> parsed = dispatcher.parse(command, null);
            assertTrue(parsed.getExceptions().isEmpty(), parsed.getExceptions().toString());
            assertTrue(parsed.getReader().getRemaining().isEmpty(),
                    () -> "unparsed command suffix: " + parsed.getReader().getRemaining());
        }
    }

    @Test
    void waypointLabelSuggestionsUseTheEditorNumbers() {
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(0, 0, 0));
        route.add(Waypoint.at(1, 0, 0));
        route.add(Waypoint.at(2, 0, 0));
        route.toggleSubwaypoint(1);
        SuggestionsBuilder builder = new SuggestionsBuilder("wp remove ", "wp remove ".length());

        assertEquals(3, WaypointerCommandSuggestions.suggestWaypointLabels(route, builder));
        assertEquals(List.of("1", "1.1", "2"), builder.build().getList().stream()
                .map(Suggestion::getText).toList());
    }

    @Test
    void partialCommandsAnswerWithUsageInsteadOfFallingThroughToTheServer() throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = registeredDispatcher();
        List<String> partial = new ArrayList<>();
        collectPartial(dispatcher.getRoot().getChild("wp"), "/wp", partial);
        assertEquals(List.of(), partial, "every partial /wp command needs its own reply");

        List<Component> errors = new ArrayList<>();
        List<Component> feedback = new ArrayList<>();
        FabricClientCommandSource source = (FabricClientCommandSource) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{FabricClientCommandSource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "sendError" -> { errors.add((Component) args[0]); yield null; }
                    case "sendFeedback" -> { feedback.add((Component) args[0]); yield null; }
                    default -> throw new AssertionError("Unexpected command source call: " + method.getName());
                });

        assertEquals(0, dispatcher.execute("wp route gradient 077FFF", source));
        assertEquals(1, errors.size());
    }

    private static void collectPartial(CommandNode<FabricClientCommandSource> node, String path,
                                       List<String> out) {
        for (CommandNode<FabricClientCommandSource> child : node.getChildren()) {
            String childPath = path + " " + child.getUsageText();
            if (child.getCommand() == null && child.getRedirect() == null) out.add(childPath);
            collectPartial(child, childPath, out);
        }
    }

    @Test
    void importRetargetingUsesCommandLayerRuleWithoutOverwritingExplicitZones() throws Exception {
        WaypointGroup firstUnknown = WaypointGroup.create("SkyHanni A", Zone.UNKNOWN.id());
        WaypointGroup explicitZone = WaypointGroup.create("Waypointer Native", "dungeon_f7");
        WaypointGroup secondUnknown = WaypointGroup.create("SkyHanni B", Zone.UNKNOWN.id());

        int retargeted = invokeRetargetUnknownGroups(
                List.of(firstUnknown, explicitZone, secondUnknown),
                new Zone("hub", "Hub"));

        assertTrue(retargeted == 2, "two UNKNOWN-zone groups should be retargeted");
        assertTrue("hub".equals(firstUnknown.zoneId()), "first unknown group should move to current zone");
        assertTrue("hub".equals(secondUnknown.zoneId()), "second unknown group should move to current zone");
        assertTrue("dungeon_f7".equals(explicitZone.zoneId()), "explicit source zone should be preserved");
        assertTrue(invokeRetargetUnknownGroups(
                List.of(WaypointGroup.create("No Target", Zone.UNKNOWN.id())), null) == 0);
        assertTrue(invokeRetargetUnknownGroups(
                List.of(WaypointGroup.create("Unknown Target", Zone.UNKNOWN.id())), Zone.UNKNOWN) == 0);
    }

    @Test
    void importRetargetingAssignsUnknownMineshaftOnlyToCurrentLayout() throws Exception {
        WaypointGroup firstInside = WaypointGroup.create("Inside A", "mineshaft_unknown");
        WaypointGroup secondInside = WaypointGroup.create("Inside B", "mineshaft");
        WaypointGroup genericUnknown = WaypointGroup.create("No zone", Zone.UNKNOWN.id());
        WaypointGroup explicitHub = WaypointGroup.create("Hub", "hub");
        WaypointGroup otherLayout = WaypointGroup.create("Other layout", "mineshaft_topaz_1");
        Zone layout = Zone.fromId("mineshaft_ruby_1");

        assertEquals(3, invokeRetargetUnknownGroups(List.of(firstInside, secondInside,
                genericUnknown, explicitHub, otherLayout), layout));
        assertEquals("mineshaft_ruby_1", firstInside.zoneId());
        assertEquals("mineshaft_ruby_1", secondInside.zoneId());
        assertEquals("mineshaft_ruby_1", genericUnknown.zoneId());
        assertEquals("hub", explicitHub.zoneId());
        assertEquals("mineshaft_topaz_1", otherLayout.zoneId());

        for (Zone outside : List.of(Zone.fromId("hub"), Zone.fromId("dwarven_mines"),
                Zone.fromId("mineshaft_unknown"))) {
            WaypointGroup route = WaypointGroup.create("Outside", "mineshaft_unknown");
            assertEquals(0, invokeRetargetUnknownGroups(List.of(route), outside));
            assertEquals("mineshaft_unknown", route.zoneId());
        }
    }

    private static int invokeRetargetUnknownGroups(List<WaypointGroup> groups, Zone target) {
        return WaypointerShareCommands.retargetUnknownGroups(groups, target);
    }

    @Test
    void addressedCommandsExecuteAgainstTheirRouteAndCompleteOnlyItsMoveDestinations() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        WaypointGroup pinned = WaypointGroup.create("Pinned", "hub");
        pinned.add(Waypoint.at(0, 0, 0));
        manager.add(pinned);
        manager.setRecordingTarget(pinned);
        WaypointGroup divan = WaypointGroup.create("Divan", "crystal_hollows_structure_mines_of_divan");
        for (int i = 0; i < 5; i++) divan.add(Waypoint.at(i, 70, i));
        manager.add(divan);
        var dispatcher = registeredDispatcher(manager);
        List<Component> errors = new ArrayList<>();
        FabricClientCommandSource source = (FabricClientCommandSource) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{FabricClientCommandSource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "sendError" -> { errors.add((Component) args[0]); yield null; }
                    case "sendFeedback" -> null;
                    default -> throw new AssertionError(method.getName());
                });
        assertEquals(1, dispatcher.execute("wp route @mod1 rename New name", source));
        assertEquals("New name", divan.name());
        assertEquals(1, dispatcher.execute("wp route @mod1 radius 3.5", source));
        assertEquals(3.5, divan.defaultRadius());
        assertEquals(1, dispatcher.execute("wp route @mod1 mode static", source));
        assertEquals(WaypointGroup.LoadMode.STATIC, divan.loadMode());
        assertSame(pinned, manager.recordingTarget());
        assertSame(divan, WaypointerCommands.resolveGuiFocus(manager, "@mod1"));
        assertEquals(5, dispatcher.execute("wp waypoints @mod1", source));
        String partial = "wp move @mod1#1 @";
        var completions = dispatcher.getCompletionSuggestions(dispatcher.parse(partial, source)).join();
        assertEquals(List.of("@mod1#1", "@mod1#2", "@mod1#3", "@mod1#4", "@mod1#5"),
                completions.getList().stream().map(Suggestion::getText).toList());
        assertEquals(1, dispatcher.execute("wp move @mod1#1 @mod1#5", source));
        assertEquals(0, divan.get(4).x());
        assertEquals(0, dispatcher.execute("wp move @mod1#1 @hub1#1", source));
        assertEquals(1, errors.size());
        assertEquals(1, dispatcher.execute("wp route pinned radius 4", source));
        assertEquals(4.0, pinned.defaultRadius());
        assertEquals(1, dispatcher.execute("wp route rename Still pinned", source));
        assertEquals("Still pinned", pinned.name());
    }

    @Test
    void routesAreAddedToAndSteppedByIdAndNeverDeletedByAWaypointId() throws Exception {
        var manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        WaypointGroup pinned = WaypointGroup.create("Pinned", "hub");
        WaypointGroup other = WaypointGroup.create("Other", "garden");
        for (int i = 0; i < 3; i++) {
            pinned.add(Waypoint.at(i, 64, 0));
            other.add(Waypoint.at(i, 64, 0));
        }
        manager.add(pinned);
        manager.add(other);
        manager.setRecordingTarget(pinned);
        String id = com.babbur.waypointer.core.RouteIds.routeId(other);
        var dispatcher = registeredDispatcher(manager);
        List<Component> errors = new ArrayList<>();
        var source = (FabricClientCommandSource) Proxy.newProxyInstance(
                FabricClientCommandSource.class.getClassLoader(),
                new Class<?>[] { FabricClientCommandSource.class }, (proxy, method, args) -> {
                    if (method.getName().equals("sendError")) errors.add((Component) args[0]);
                    return null;
                });

        assertEquals(1, dispatcher.execute("wp route " + id + " skip", source));
        assertEquals(1, other.currentIndex());
        assertEquals(1, dispatcher.execute("wp route " + id + " unskip", source));
        assertEquals(0, other.currentIndex());
        assertEquals(0, dispatcher.execute("wp route " + id + " unskip", source));
        assertEquals(1, dispatcher.execute("wp route " + id + " skip", source));
        assertEquals(1, dispatcher.execute("wp route " + id + " reset", source));
        assertEquals(0, other.currentIndex());
        assertEquals(0, pinned.currentIndex());

        errors.clear();
        assertEquals(0, dispatcher.execute("wp route " + id + " add Here", source));
        assertEquals(1, errors.size(), "standing in another area");
        assertEquals(1, dispatcher.execute("wp route " + id + " add at 7 70 9 Chest", source));
        assertEquals(4, other.size());
        assertEquals("Chest", other.get(3).name());
        assertEquals(1, dispatcher.execute("wp route " + id + " add 8 71 10 Lever", source));
        assertEquals(5, other.size());
        assertEquals("Lever", other.get(4).name());
        assertEquals(8, other.get(4).x());
        errors.clear();
        assertEquals(0, dispatcher.execute("wp route " + id + " add 8 71", source));
        assertEquals(1, errors.size(), "two numbers are a half-typed position, not a name");
        assertEquals(5, other.size());
        other.remove(4);
        assertEquals(3, pinned.size());

        errors.clear();
        for (String command : List.of(" delete", " delete confirm")) {
            assertEquals(0, dispatcher.execute("wp route " + id + "#1" + command, source));
        }
        assertEquals(2, errors.size());
        assertNotNull(manager.get(other.id()));
        assertSame(pinned, manager.recordingTarget());
        assertEquals(1, dispatcher.execute("wp route " + id + " delete confirm", source));
        assertNull(manager.get(other.id()));
    }

    @Test
    void removeTakesAWaypointOrARouteByIdWithOrWithoutItsNumber() throws Exception {
        var manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("crystal_hollows"));
        WaypointGroup divan = WaypointGroup.create("Divan", "crystal_hollows_structure_mines_of_divan");
        WaypointGroup hollows = WaypointGroup.create("Hollows", "crystal_hollows");
        for (int i = 0; i < 6; i++) {
            divan.add(Waypoint.at(i, 64, 0));
            hollows.add(Waypoint.at(i, 64, 0));
        }
        manager.add(divan);
        manager.add(hollows);
        manager.setRecordingTarget(hollows);
        var dispatcher = registeredDispatcher(manager);
        List<Component> errors = new ArrayList<>();
        var source = (FabricClientCommandSource) Proxy.newProxyInstance(
                FabricClientCommandSource.class.getClassLoader(),
                new Class<?>[] { FabricClientCommandSource.class }, (proxy, method, args) -> {
                    if (method.getName().equals("sendError")) errors.add((Component) args[0]);
                    return null;
                });

        assertEquals(1, dispatcher.execute("wp remove @mod#5", source));
        assertEquals(List.of(0, 1, 2, 3, 5), divan.waypoints().stream().map(Waypoint::x).toList());
        assertEquals(1, dispatcher.execute("wp remove @mod1#1", source));
        assertEquals(List.of(1, 2, 3, 5), divan.waypoints().stream().map(Waypoint::x).toList());
        assertEquals(1, dispatcher.execute("wp remove 2", source));
        assertEquals(5, hollows.size(), "a plain number still means the target");

        assertEquals(0, dispatcher.execute("wp remove @mod", source));
        assertNotNull(manager.get(divan.id()), "a route is only removed once confirmed");

        WaypointGroup second = WaypointGroup.create("Second", divan.zoneId());
        second.add(Waypoint.at(9, 64, 0));
        manager.add(second);
        assertEquals(0, dispatcher.execute("wp remove @mod#1", source));
        assertEquals(0, dispatcher.execute("wp remove @mod confirm", source));
        assertEquals(2, errors.size(), "either route could be meant");
        assertEquals(4, divan.size());
        assertEquals(1, second.size());

        assertEquals(1, dispatcher.execute("wp remove @mod1 confirm", source));
        assertNull(manager.get(divan.id()));
        assertNotNull(manager.get(second.id()));
        assertNotNull(manager.get(hollows.id()));
    }

    @Test
    void hexColoursAreAcceptedAndCompletedWithALeadingHash() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(0, 64, 0));
        manager.add(route);
        var dispatcher = registeredDispatcher(manager);
        FabricClientCommandSource source = silentSource();

        assertEquals(1, dispatcher.execute("wp route color #4FE05A", source));
        assertEquals(0x4FE05A, route.staticColor());
        assertEquals(1, dispatcher.execute("wp route gradient #00BFFF ff3040", source));
        assertEquals(0x00BFFF, route.gradientStartColor());
        assertEquals(0xFF3040, route.gradientEndColor());

        List<String> completions = dispatcher.getCompletionSuggestions(
                        dispatcher.parse("wp route color #", source)).join()
                .getList().stream().map(Suggestion::getText).toList();
        assertFalse(completions.isEmpty());
        assertTrue(completions.stream().allMatch(text -> text.startsWith("#")), completions.toString());
    }

    @Test
    void routeNamesWithSpacesAreSuggestedInAFormOneWordArgumentsAccept() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        WaypointGroup route = WaypointGroup.create("Ruby route", "hub");
        route.add(Waypoint.at(0, 64, 0));
        manager.add(route);
        var dispatcher = registeredDispatcher(manager);
        FabricClientCommandSource source = silentSource();
        String typed = "wp waypoints Ru";

        List<Suggestion> completions = dispatcher.getCompletionSuggestions(
                dispatcher.parse(typed, source)).join().getList();

        assertEquals(1, completions.size());
        assertEquals(1, dispatcher.execute(completions.get(0).apply(typed), source),
                "the completed command lists the route's one waypoint");
    }

    private static FabricClientCommandSource silentSource() {
        return (FabricClientCommandSource) Proxy.newProxyInstance(
                FabricClientCommandSource.class.getClassLoader(),
                new Class<?>[] { FabricClientCommandSource.class }, (proxy, method, args) -> null);
    }

    private static CommandDispatcher<FabricClientCommandSource> registeredDispatcher() throws Exception {
        return registeredDispatcher(new ActiveGroupManager());
    }

    private static CommandDispatcher<FabricClientCommandSource> registeredDispatcher(ActiveGroupManager manager) throws Exception {
        CommandDispatcher<FabricClientCommandSource> dispatcher = new CommandDispatcher<>();
        WaypointerCommands commands = new WaypointerCommands(
                TestServices.of(manager, new WaypointerConfig()),
                new ChatImportCache(),
                WaypointerCommandTreeTest::doNothingOpenGui);
        LiteralCommandNode<FabricClientCommandSource> root = commands.register(dispatcher, "wp");
        commands.registerAlias(dispatcher, "wptr", root);
        commands.registerAlias(dispatcher, "waypointer", root);
        return dispatcher;
    }

    private static void doNothingOpenGui() {
    }
}
