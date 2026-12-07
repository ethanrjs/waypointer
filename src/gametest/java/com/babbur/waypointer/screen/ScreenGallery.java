package com.babbur.waypointer.screen;

import com.babbur.waypointer.GameTestServices;
import com.babbur.waypointer.codec.WaypointExportCodec;

import com.babbur.waypointer.TestModes;
import com.babbur.waypointer.update.WaypointerUpdates;
import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.CatalogPage;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogPublishResult;
import com.babbur.waypointer.catalog.MinecraftLinkException;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRouteInstaller;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.codec.WaypointExportCodec;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.screen.ui.Theme;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Screenshots the main screens at several GUI scales; runs only with -PscreenGallery (see build.gradle). */
@SuppressWarnings("UnstableApiUsage")
public final class ScreenGallery implements FabricClientGameTest {

    private static final int[] SCALES = {2, 4};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!TestModes.requested(TestModes.SCREEN_GALLERY)) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestModes.awaitPrivateWorld(context, world);
            run(context);
        }
    }

    private static void run(ClientGameTestContext context) {
        int previousScale = context.computeOnClient(client -> client.options.guiScale().get());
        try {
            String routeId = context.computeOnClient(client -> seed(GameTestServices.live().manager()));
            for (int scale : SCALES) {
                context.runOnClient(client -> {
                    client.options.guiScale().set(scale);
                    client.resizeGui();
                });
                shootAll(context, routeId, scale);
                checkIdMenus(context, routeId, scale);
            }
        } finally {
            context.runOnClient(client -> {
                MinecraftCompat.setScreen(client, null);
                client.options.guiScale().set(previousScale);
                client.resizeGui();
            });
        }
    }

    private static void checkIdMenus(ClientGameTestContext context, String routeId, int scale) {
        ActiveGroupManager manager = GameTestServices.live().manager();
        var config = GameTestServices.live().config();
        boolean labels = config.showRouteIdsInMenus();
        String clipboard = context.computeOnClient(client -> client.keyboardHandler.getClipboard());
        try {
            context.runOnClient(client -> config.setShowRouteIdsInMenus(false));
            shoot(context, "id-labels-hidden", scale,
                    () -> new GroupEditScreen(null, GameTestServices.of(manager, config), manager.get(routeId), 2));
            context.runOnClient(client -> {
                GroupEditScreen editor = (GroupEditScreen) MinecraftCompat.screen(client);
                invoke(editor, "openWaypointMenu", new Class<?>[]{int.class, double.class, double.class},
                        2, editor.width * 0.45, editor.height * 0.3);
                copyIdFromMenu(editor, RouteIds.waypointId(manager.get(routeId), 2));
                if (!client.keyboardHandler.getClipboard().equals(RouteIds.waypointId(manager.get(routeId), 2))) {
                    throw new AssertionError("Copy waypoint ID failed with labels hidden");
                }
            });
            context.waitTicks(2);
            context.takeScreenshot("gallery-id-waypoint-copy-hidden-s" + scale);
            shoot(context, "id-route-copy-hidden", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
            context.runOnClient(client -> {
                WaypointerScreen screen = (WaypointerScreen) MinecraftCompat.screen(client);
                screen.openRouteRowMenu(manager.get(routeId), screen.width * 0.35, screen.height * 0.3);
                copyIdFromMenu(screen, RouteIds.routeId(manager.get(routeId)));
                if (!client.keyboardHandler.getClipboard().equals(RouteIds.routeId(manager.get(routeId)))) {
                    throw new AssertionError("Copy route ID failed with labels hidden");
                }
            });
            context.waitTicks(2);
            context.takeScreenshot("gallery-id-route-copy-hidden-s" + scale);
        } finally {
            context.runOnClient(client -> {
                config.setShowRouteIdsInMenus(labels);
                client.keyboardHandler.setClipboard(clipboard);
            });
        }
    }

    private static void copyIdFromMenu(Screen screen, String expected) {
        ContextMenuOverlay menu = (ContextMenuOverlay) field(screen, "contextMenu");
        if ((int) field(menu, "y") + (int) field(menu, "height") > screen.height) {
            throw new AssertionError("Copy ID menu extends below the screen");
        }
        @SuppressWarnings("unchecked")
        List<ContextMenuOverlay.Item> items = (List<ContextMenuOverlay.Item>) field(menu, "items");
        ContextMenuOverlay.Item item = items.stream().filter(row -> expected.equals(row.hint()))
                .findFirst().orElseThrow(() -> new AssertionError("Missing Copy ID for " + expected));
        if (!item.enabled()) throw new AssertionError("Copy ID is disabled for " + expected);
        item.action().run();
        menu.keyPressed(com.babbur.waypointer.compat.InputCompat.KEY_UP);
    }

    private static void shootAll(ClientGameTestContext context, String routeId, int scale) {
        ActiveGroupManager manager = GameTestServices.live().manager();
        var config = GameTestServices.live().config();
        shoot(context, "hub", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
        shoot(context, "editor", scale, () -> new GroupEditScreen(null, GameTestServices.of(manager, config),
                manager.get(routeId), 2));
        context.runOnClient(client -> {
            GroupEditScreen editor = (GroupEditScreen) MinecraftCompat.screen(client);
            invoke(editor, "openWaypointMenu", new Class<?>[]{int.class, double.class, double.class},
                    2, editor.width * 0.45, editor.height * 0.3);
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-editor-menu-s" + scale);
        String roomRouteId = context.computeOnClient(client -> {
            var room = WaypointGroup.create("Arrow Trap", "arrow-trap");
            room.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
            room.add(new Waypoint(4, 70, 4, "", 0x9C2EFF,
                    Waypoint.FLAG_SKIP_ON_STAND
                            | Waypoint.FLAG_DUNGEON_ETHERWARP, 0.0));
            room.add(new Waypoint(9, 70, 9, "", 0x2EE0FF,
                    Waypoint.FLAG_SKIP_ON_INTERACT
                            | Waypoint.FLAG_DUNGEON_SECRET, 0.0));
            GameTestServices.live().manager().add(room);
            return room.id();
        });
        shoot(context, "editor-dungeon", scale, () -> new GroupEditScreen(null, GameTestServices.of(GameTestServices.live().manager(), config),
                GameTestServices.live().manager().get(roomRouteId), 0));
        double[] typeCell = new double[2];
        context.runOnClient(client -> {
            GroupEditScreen editor = (GroupEditScreen) MinecraftCompat.screen(client);
            setField(editor, "dungeonTypePickerIndex", 0);
            Object bounds = invoke(editor, "dungeonTypePickerBounds", new Class<?>[0]);
            Object cell = invoke(editor, "dungeonTypePickerCell",
                    new Class<?>[]{bounds.getClass(), int.class}, bounds, 0);
            double guiScale = client.getWindow().getGuiScale();
            typeCell[0] = ((int) invoke(cell, "left", new Class<?>[0]) + 6) * guiScale;
            typeCell[1] = ((int) invoke(cell, "top", new Class<?>[0]) + 6) * guiScale;
        });
        context.getInput().setCursorPos(typeCell[0], typeCell[1]);
        context.waitTicks(2);
        context.takeScreenshot("gallery-editor-dungeon-types-s" + scale);
        context.runOnClient(client -> GameTestServices.live().manager().remove(roomRouteId));
        shoot(context, "settings", scale, () -> new SettingsScreen(null, GameTestServices.of(config)));
        shoot(context, "settings-appearance", scale, () -> SettingsScreen.atSetting(null, GameTestServices.of(config), "showTracer"));
        shoot(context, "appearance-route", scale, () -> {
            WaypointGroup route = manager.get(routeId);
            return SettingsScreen.forAppearance(null, GameTestServices.of(config),
                    AppearanceTarget.route(manager, config, route, manager::fireDataChanged));
        });
        shoot(context, "appearance-waypoint", scale, () -> SettingsScreen.forAppearance(null, GameTestServices.of(config), AppearanceTarget.waypoint(manager, config,
                        manager.get(routeId), 5, manager::fireDataChanged)));
        shoot(context, "appearance-zone", scale, () -> SettingsScreen.forAppearance(null, GameTestServices.of(config),
                AppearanceTarget.zone(config, "mineshaft")));
        shoot(context, "add-named", scale, () -> new AddNamedWaypointScreen(null, manager, config,
                manager.get(routeId)));
        shoot(context, "export", scale, () -> new ExportScreen(null, config, List.of(manager.get(routeId)),
                manager.get(routeId).name()));
        shoot(context, "export-routes", scale, () -> ExportScreen.forGroups(null, config, manager,
                manager.allGroups().stream().filter(group -> !group.temp()).limit(4).toList(), "Private World"));
        shoot(context, "export-rooms", scale, () -> ExportScreen.forGroups(null, config, manager,
                galleryRooms(), "Dungeon Rooms"));
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), "selectExportTarget",
                new Class<?>[]{WaypointExportCodec.Target.class}, WaypointExportCodec.Target.ODIN));
        context.waitTicks(3);
        context.takeScreenshot("gallery-export-rooms-odin-s" + scale);
        shoot(context, "folder", scale, () -> new RouteFolderEditScreen(null, manager,
                manager.get(routeId).zoneId(), null, List.of()));
        shoot(context, "color-picker", scale, () -> new ColorPickerScreen(null, "Waypoint color",
                0x4FB3C4, rgb -> { }));
        shoot(context, "painter", scale, () -> new WaypointPainterScreen(null, config, manager,
                manager.get(routeId)));
        shoot(context, "feedback", scale, () -> new FeedbackScreen(null, GameTestServices.of(config)));
        shoot(context, "add-temp", scale, () -> new AddTempScreen(null, manager, config));
        double opacity = config.menuOpacity();
        context.runOnClient(client -> config.setMenuOpacity(0.45));
        shoot(context, "editor-see-through", scale, () -> new GroupEditScreen(null, GameTestServices.of(manager, config),
                manager.get(routeId), 2));
        context.runOnClient(client -> config.setMenuOpacity(opacity));
        shoot(context, "hub-route-menu", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
        context.runOnClient(client -> {
            WaypointerScreen hub = (WaypointerScreen) MinecraftCompat.screen(client);
            hub.openRouteRowMenu(manager.get(routeId), hub.width * 0.35, hub.height * 0.3);
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-hub-route-menu-open-s" + scale);
        List<String> notes = List.of("#Added", "- Toggle waypoints keybind, unbound by default",
                "#Changes", "- Crystal Hollows route names shortened in route browser",
                "#Fixed", "- Performance issues");
        for (WaypointerUpdates.Phase phase : List.of(WaypointerUpdates.Phase.READY,
                WaypointerUpdates.Phase.DOWNLOADING, WaypointerUpdates.Phase.STAGED)) {
            WaypointerUpdates.preview("1.12.1", "1.12.2", notes, phase);
            shoot(context, "settings-update-" + phase.name().toLowerCase(java.util.Locale.ROOT), scale,
                    () -> SettingsScreen.atCategory(null, GameTestServices.of(config), SettingsScreen.UPDATE_ID));
        }
        shoot(context, "minimap-editor", scale, () -> new CrystalHollowsMinimapEditorScreen(null, config, GameTestServices.live().crystalHollowsTracker()));
        shoot(context, "minimap-options", scale, MinimapOptionsScreen::new);
        shoot(context, "debug", scale, () -> new DebugInspectScreen(null, null));
        shoot(context, "hub-new-menu", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
        call(context, "toggleNewMenu");
        context.takeScreenshot("gallery-hub-new-menu-open-s" + scale);
        shoot(context, "hub-zones", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
        call(context, "openIslandDropdown");
        context.takeScreenshot("gallery-hub-zones-open-s" + scale);
        shoot(context, "hub-before-empty", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
        context.runOnClient(client -> {
            WaypointerScreen hub = (WaypointerScreen) MinecraftCompat.screen(client);
            hub.selectedZoneId = "garden";
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-hub-empty-zone-s" + scale);
        shoot(context, "hub-before-zone-click", scale, () -> new WaypointerScreen(GameTestServices.of(manager, config)));
        double[] zoneButton = new double[2];
        context.runOnClient(client -> {
            var button = (AbstractWidget)
                    field(MinecraftCompat.screen(client), "islandSelectorBtn");
            double guiScale = client.getWindow().getGuiScale();
            zoneButton[0] = (button.getX() + button.getWidth() / 2.0) * guiScale;
            zoneButton[1] = (button.getY() + button.getHeight() / 2.0) * guiScale;
        });
        context.getInput().setCursorPos(zoneButton[0], zoneButton[1]);
        context.getInput().pressMouse(0);
        context.waitTicks(2);
        context.getInput().typeChars("gal");
        context.waitTicks(2);
        context.takeScreenshot("gallery-hub-zones-typed-s" + scale);
        shoot(context, "settings-search", scale, () -> new SettingsScreen(null, GameTestServices.of(config)));
        context.runOnClient(client -> {
            SettingsScreen screen = (SettingsScreen) MinecraftCompat.screen(client);
            screen.searchBox().setValue("tracer");
        });
        context.waitTicks(3);
        context.takeScreenshot("gallery-settings-search-results-s" + scale);
        context.runOnClient(client -> {
            SettingsScreen screen = (SettingsScreen) MinecraftCompat.screen(client);
            screen.searchBox().setValue("room");
        });
        context.waitTicks(3);
        context.takeScreenshot("gallery-settings-search-room-s" + scale);
        shoot(context, "appearance-scope", scale, () -> SettingsScreen.forAppearance(null, GameTestServices.of(config),
                AppearanceTarget.zone(config, "mineshaft")));
        context.runOnClient(client -> {
            SettingsScreen screen = (SettingsScreen) MinecraftCompat.screen(client);
            invoke(screen, "openScopeMenu", new Class<?>[]{Button.class},
                    field(screen, "scopeSwitcher"));
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-appearance-scope-open-s" + scale);
        shootCatalog(context, scale);
        shoot(context, "route-icon", scale, () -> new RouteIconPickerScreen(null, "minecraft:diamond_pickaxe*",
                "dwarven_mines", spec -> { }));
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            ((EditBox) field(screen, "searchBox")).setValue("glass");
        });
        context.waitTicks(3);
        context.takeScreenshot("gallery-route-icon-search-s" + scale);
        context.runOnClient(client -> {
            MinecraftCompat.setScreen(client, null);
            RoutePublishScreen.open(null, GameTestServices.of(config), manager.get(routeId));
        });
        context.waitTicks(5);
        context.takeScreenshot("gallery-publish-s" + scale);
        shootPublishFlow(context, scale, 0, 0);
        if (scale == SCALES[0]) shootPublishFlow(context, scale, 320, 240);
        context.runOnClient(client -> MinecraftCompat.setScreen(client, null));
    }

    // Walks the publish flow with hand-made routes and a hand-driven session; nothing is sent
    // to the catalog. A non-zero size lays the screen out as if the window were that small.
    private static void shootPublishFlow(ClientGameTestContext context, int scale, int width, int height) {
        String suffix = (width > 0 ? "-" + width + "x" + height : "") + "-s" + scale;
        List<WaypointGroup> routes = publishRoutes();
        context.runOnClient(client -> {
            MinecraftCompat.setScreen(client, null);
            RoutePublishScreen.open(null, GameTestServices.live(), routes.getFirst());
            Screen screen = MinecraftCompat.screen(client);
            Object form = field(screen, "form");
            invoke(form, "setTitle", new Class<?>[]{String.class}, "");
        });
        publishLayout(context, width, height);
        context.takeScreenshot("gallery-publish-details-empty" + suffix);
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            Object form = field(screen, "form");
            invoke(form, "setTitle", new Class<?>[]{String.class}, "Glacite tungsten loop");
            invoke(form, "setDescription", new Class<?>[]{String.class},
                    "Tungsten and umber nodes through the Glacite Tunnels, ordered for one clean lap.");
        });
        publishLayout(context, width, height);
        context.takeScreenshot("gallery-publish-details-filled" + suffix);
        context.runOnClient(client -> ((RoutePublishScreen) MinecraftCompat.screen(client))
                .addRoutes(routes.subList(1, routes.size())));
        publishLayout(context, width, height);
        context.takeScreenshot("gallery-publish-details-routes" + suffix);
        publishPage(context, "VISIBILITY");
        publishLayout(context, width, height);
        context.takeScreenshot("gallery-publish-visibility-public" + suffix);
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), "chooseVisibility",
                new Class<?>[]{CatalogPublishRequest.Visibility.class},
                CatalogPublishRequest.Visibility.UNLISTED));
        context.waitTicks(2);
        context.takeScreenshot("gallery-publish-visibility-unlisted" + suffix);

        publishState(context, "VERIFYING_ACCOUNT", false, null, false);
        publishLayout(context, width, height);
        context.takeScreenshot("gallery-publish-progress-verifying" + suffix);
        publishState(context, "PUBLISHING", false, null, false);
        context.waitTicks(3);
        context.takeScreenshot("gallery-publish-progress-uploading" + suffix);
        publishState(context, "AWAITING_REVIEW", true, null, false);
        context.waitTicks(30);
        context.takeScreenshot("gallery-publish-progress-reviewing" + suffix);
        publishState(context, "SUCCEEDED", true, null, true);
        context.waitTicks(30);
        context.takeScreenshot("gallery-publish-progress-published" + suffix);
        publishState(context, "PUBLISHING", false, null, false);
        context.waitTicks(3);
        publishState(context, "FAILED", true, catalogFailure(422, "content_flagged",
                "The route text was flagged by moderation."), false);
        context.waitTicks(3);
        context.takeScreenshot("gallery-publish-progress-flagged" + suffix);
        publishState(context, "FAILED", true, catalogFailure(409, "title_taken",
                "That title is taken."), false);
        context.waitTicks(3);
        context.takeScreenshot("gallery-publish-progress-rejected" + suffix);
        publishState(context, "FAILED", true, new java.util.concurrent.TimeoutException(), false);
        context.waitTicks(3);
        context.takeScreenshot("gallery-publish-progress-no-response" + suffix);
        publishState(context, "FAILED", false, new MinecraftLinkException(
                MinecraftLinkException.Reason.ACCOUNT_REQUIRED, "gallery"), false);
        context.waitTicks(3);
        context.takeScreenshot("gallery-publish-progress-account-required" + suffix);
        publishState(context, "FAILED", false, new MinecraftLinkException(
                MinecraftLinkException.Reason.SERVICES_UNAVAILABLE, "gallery"), false);
        context.waitTicks(3);
        context.takeScreenshot("gallery-publish-progress-minecraft-unavailable" + suffix);
        context.runOnClient(client -> MinecraftCompat.setScreen(client, null));
    }

    private static List<WaypointGroup> publishRoutes() {
        String[][] specs = {{"Glacite tungsten", "dwarven_mines", "minecraft:diamond_pickaxe*"},
                {"Ruby veins", "crystal_hollows", "minecraft:red_stained_glass"},
                {"Topaz shortcut", "crystal_hollows", "minecraft:yellow_stained_glass"},
                {"Fairy souls", "hub", "minecraft:ghast_tear*"},
                {"Hideonleaf spots", "galatea", "minecraft:oak_leaves"},
                {"Invisibug", "galatea", "minecraft:spider_eye"}};
        List<WaypointGroup> routes = new java.util.ArrayList<>();
        for (int r = 0; r < specs.length; r++) {
            WaypointGroup route = WaypointGroup.create(specs[r][0], specs[r][1]);
            for (int i = 0; i < 6 + r * 5; i++) route.add(Waypoint.at(i * 9, 70, r * 7 - i));
            route.setIcon(specs[r][2]);
            routes.add(route);
        }
        return routes;
    }

    private static void publishPage(ClientGameTestContext context, String page) {
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            Object flow = field(screen, "flow");
            invoke(flow, "goTo", new Class<?>[]{flowPage()}, enumValueOf(flowPage(), page));
            invoke(screen, "rebuildWidgets", new Class<?>[0]);
        });
        context.waitTicks(2);
    }

    private static Class<?> flowPage() {
        try {
            return Class.forName("com.babbur.waypointer.screen.RoutePublishFlow$Page");
        } catch (ClassNotFoundException e) { throw new AssertionError(e); }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValueOf(Class<?> type, String constant) {
        return Enum.valueOf((Class) type, constant);
    }

    private static void publishLayout(ClientGameTestContext context, int width, int height) {
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            if (width > 0) {
                screen.width = width;
                screen.height = height;
            }
            invoke(screen, "rebuildWidgets", new Class<?>[0]);
        });
        context.waitTicks(3);
    }

    private static void publishState(ClientGameTestContext context, String phase, boolean bodySent,
                                     Throwable failure, boolean published) {
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            Object session = field(screen, "session");
            setField(session, "phase", enumValue(session, "phase", phase));
            setField(session, "bodySent", bodySent);
            setField(session, "failure", failure);
            setField(session, "result", published
                    ? new CatalogPublishResult(catalogRoutes().getFirst()) : null);
            setField(session, "publishedPayload", published ? "WP:gallery" : null);
            try {
                invoke(screen, "applySessionState", new Class<?>[]{Class.forName(
                                "com.babbur.waypointer.screen.CatalogPublishSession$Snapshot")},
                        invoke(session, "snapshot", new Class<?>[0]));
            } catch (ClassNotFoundException e) { throw new AssertionError(e); }
        });
    }

    private static Throwable catalogFailure(int status, String code, String message) {
        try {
            var constructor = CatalogApiException.class.getDeclaredConstructor(
                    int.class, String.class, String.class);
            constructor.setAccessible(true);
            return constructor.newInstance(status, code, message);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void shootCatalog(ClientGameTestContext context, int scale) {
        context.runOnClient(client -> {
            var screen = new RouteCatalogScreen(null, RouteCatalogClient.production(), GameTestServices.live());
            setField(screen, "listRequested", true);
            MinecraftCompat.setScreen(client, screen);
            invoke(screen, "applyPage", new Class<?>[]{CatalogPage.class, boolean.class},
                    new CatalogPage(catalogRoutes(), false, null), false);
            @SuppressWarnings("unchecked")
            var previews = (Map<String, Object>) field(screen, "previews");
            previews.put(catalogRoutes().get(0).id(), previewOf(sampleRoute()));
            previews.put(catalogRoutes().getLast().id(), previewOf(sampleRoute()));
            invoke(screen, "rebuildWidgets", new Class<?>[0]);
        });
        context.waitTicks(3);
        context.takeScreenshot("gallery-catalog-s" + scale);
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), "toggleSortMenu", new Class<?>[0]));
        context.waitTicks(2);
        context.takeScreenshot("gallery-catalog-sort-s" + scale);
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            invoke(screen, "toggleSortMenu", new Class<?>[0]);
            var browser = field(screen, "browser");
            invoke(browser, "setTagFilter", new Class<?>[]{String.class},
                    CatalogRouteSummary.TAG_MINING_CULT);
            invoke(screen, "applyFilters", new Class<?>[0]);
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-catalog-mining-cult-s" + scale);
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            invoke(field(screen, "browser"), "setTagFilter", new Class<?>[]{String.class}, (Object) null);
            invoke(screen, "applyFilters", new Class<?>[0]);
            if (!(boolean) field(screen, "wideLayout")) {
                var route = invoke(screen, "selectedRoute", new Class<?>[0]);
                invoke(screen, "openRoute", new Class<?>[]{CatalogRouteSummary.class}, route);
            }
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-catalog-detail-s" + scale);
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), "openRoute",
                new Class<?>[]{CatalogRouteSummary.class}, catalogRoutes().getLast()));
        context.waitTicks(2);
        context.takeScreenshot("gallery-catalog-requires-s" + scale);
        shootMyRoutes(context, scale);
        shootRouteView(context, scale);
        shootCatalogStates(context, scale, 0, 0);
        shootMyRoutesStates(context, scale, 0, 0);
        shootUpdateFlow(context, scale, 0, 0);
        if (scale == SCALES[0]) {
            shootCatalogStates(context, scale, 320, 240);
            shootMyRoutesStates(context, scale, 320, 240);
            shootUpdateFlow(context, scale, 320, 240);
        }
    }

    private static void shootRouteView(ClientGameTestContext context, int scale) {
        context.runOnClient(client -> {
            var base = catalogRoutes().getFirst();
            var summary = new CatalogRouteSummary(base.id(), "4 Vein Diamond Route",
                    "[important]\n-All the waypoints called \"TP(Xend)\" are NOT something you need to worry about "
                            + "too much, they just give an idea of where you should end.\n-Some of the block waypoints "
                            + "will sometimes be bedrock if you have max (or close to) mining spread, but it still "
                            + "works very well.\n\nStart at the Dwarven Base Camp and follow the numbers. Each vein "
                            + "respawns before you loop back, so you can keep going without waiting.",
                    "RokiYT2030", "", false, CatalogPublishRequest.Visibility.PUBLIC, "dwarven_mines", "Dwarven Mines", 16, 1,
                    CatalogProtocol.currentCodecVersion(), 2, 184,
                    base.createdAt(), base.updatedAt(), base.sharePath(),
                    List.of(CatalogRouteSummary.TAG_MINING_CULT), "", "", false);
            var details = new CatalogRouteDetails(summary,
                    WaypointCodec.encodeCatalog(List.of(sampleRoute())));
            var screen = new CatalogRouteInstallScreen(null, RouteCatalogClient.production(),
                    GameTestServices.live(), summary.id());
            setField(screen, "requested", true);
            MinecraftCompat.setScreen(client, screen);
            setField(screen, "prepared", CatalogRouteInstaller.prepare(details));
            setField(screen, "preview", previewOf(sampleRoute()));
            setField(screen, "phase", enumValue(screen, "phase", "READY"));
            invoke(screen, "refreshInstallState", new Class<?>[0]);
            invoke(screen, "refreshInstallButton", new Class<?>[0]);
        });
        context.waitTicks(3);
        context.takeScreenshot("gallery-route-view-s" + scale);
        context.runOnClient(client -> {
            var screen = new CatalogRouteInstallScreen(null, RouteCatalogClient.production(),
                    GameTestServices.live(), catalogRoutes().getLast().id());
            setField(screen, "requested", true);
            MinecraftCompat.setScreen(client, screen);
            IllegalArgumentException tooNew = null;
            try {
                CatalogProtocol.requireInstallable(catalogRoutes().getLast());
            } catch (IllegalArgumentException expected) {
                tooNew = expected;
            }
            try {
                invoke(screen, "onLoaded", new Class<?>[]{long.class,
                                Class.forName(CatalogRouteInstallScreen.class.getName() + "$Loaded"), Throwable.class},
                        field(screen, "fetchGeneration"), null, tooNew);
            } catch (ClassNotFoundException e) { throw new AssertionError(e); }
        });
        context.waitTicks(2);
        context.takeScreenshot("gallery-route-view-requires-s" + scale);
        context.runOnClient(client -> MinecraftCompat.setScreen(client, null));
    }


    // A throwaway signing key in the test run directory; the gallery never sends a request with it.
    private static com.babbur.waypointer.catalog.PublisherIdentity galleryIdentity() {
        return new PublisherIdentityStore(java.nio.file.Path.of("gallery-identity.json")).loadOrCreate();
    }

    private static String sized(String name, int scale, int width, int height) {
        return "gallery-" + name + (width > 0 ? "-" + width + "x" + height : "") + "-s" + scale;
    }

    private static void layoutAs(ClientGameTestContext context, int width, int height) {
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            if (width > 0) {
                screen.width = width;
                screen.height = height;
            }
            invoke(screen, "rebuildWidgets", new Class<?>[0]);
        });
        context.waitTicks(3);
    }

    private static RouteCatalogScreen catalogScreen(List<CatalogRouteSummary> routes) {
        var screen = new RouteCatalogScreen(null, RouteCatalogClient.production(), GameTestServices.live());
        setField(screen, "listRequested", true);
        return screen;
    }

    @SuppressWarnings("unchecked")
    private static void shootCatalogStates(ClientGameTestContext context, int scale, int width, int height) {
        // The browser with its maps loaded, cached under the key the screen really uses.
        context.runOnClient(client -> {
            var screen = catalogScreen(catalogRoutes());
            MinecraftCompat.setScreen(client, screen);
            invoke(screen, "applyPage", new Class<?>[]{CatalogPage.class, boolean.class},
                    new CatalogPage(catalogRoutes(), false, null), false);
            var previews = (Map<String, Object>) field(screen, "previews");
            for (var route : catalogRoutes()) {
                previews.put(CatalogSessionCache.previewKey(route), previewOf(sampleRoute()));
            }
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("catalog-map", scale, width, height));
        if (width == 0) {
            // Long titles and publisher names must truncate cleanly in rows and the detail.
            context.runOnClient(client -> {
                var screen = catalogScreen(List.of());
                MinecraftCompat.setScreen(client, screen);
                var base = catalogRoutes();
                List<CatalogRouteSummary> longRoutes = List.of(
                        route(base.get(0).id(), "The extremely long Glacite tungsten and umber mega loop with mineshafts",
                                "Ordered for one clean lap.", "AVeryLongPublisherName_123", true, "dwarven_mines",
                                "Dwarven Mines", 160, 41200, Instant.now().toString(), Instant.now().toString(),
                                List.of(CatalogRouteSummary.TAG_MINING_CULT)),
                        base.get(1), base.get(2), base.getLast());
                invoke(screen, "applyPage", new Class<?>[]{CatalogPage.class, boolean.class},
                        new CatalogPage(longRoutes, false, null), false);
            });
            layoutAs(context, width, height);
            context.takeScreenshot(sized("catalog-long-names", scale, width, height));
        }
        // Nothing matched the search.
        context.runOnClient(client -> {
            var screen = catalogScreen(List.of());
            MinecraftCompat.setScreen(client, screen);
            invoke(screen, "applyPage", new Class<?>[]{CatalogPage.class, boolean.class},
                    new CatalogPage(List.of(), false, null), false);
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("catalog-empty", scale, width, height));
        context.runOnClient(client -> {
            var screen = catalogScreen(List.of());
            setField(screen, "listLoading", true);
            MinecraftCompat.setScreen(client, screen);
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("catalog-loading", scale, width, height));
        context.runOnClient(client -> {
            var screen = catalogScreen(List.of());
            setField(screen, "lastLoadFailed", true);
            MinecraftCompat.setScreen(client, screen);
            setField(screen, "statusText", net.minecraft.network.chat.Component.translatable(
                    "waypointer.screen.route_catalog.error.request_failed"));
            setField(screen, "statusColor", Theme.DANGER);
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("catalog-error", scale, width, height));
        // Install in flight: the button says so and stays disabled.
        context.runOnClient(client -> {
            var screen = catalogScreen(catalogRoutes());
            MinecraftCompat.setScreen(client, screen);
            invoke(screen, "applyPage", new Class<?>[]{CatalogPage.class, boolean.class},
                    new CatalogPage(catalogRoutes(), false, null), false);
            setField(screen, "detailLoading", true);
            setField(screen, "statusText", net.minecraft.network.chat.Component.translatable(
                    "waypointer.screen.route_catalog.status.preparing_install"));
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("catalog-installing", scale, width, height));
        if (width > 0) {
            shootRouteViewSized(context, scale, width, height);
        }
        context.runOnClient(client -> MinecraftCompat.setScreen(client, null));
    }

    private static void shootRouteViewSized(ClientGameTestContext context, int scale, int width, int height) {
        context.runOnClient(client -> {
            var base = catalogRoutes().getFirst();
            var details = new CatalogRouteDetails(base, WaypointCodec.encodeCatalog(List.of(sampleRoute())));
            var screen = new CatalogRouteInstallScreen(null, RouteCatalogClient.production(),
                    GameTestServices.live(), base.id());
            setField(screen, "requested", true);
            MinecraftCompat.setScreen(client, screen);
            setField(screen, "prepared", CatalogRouteInstaller.prepare(details));
            setField(screen, "preview", previewOf(sampleRoute()));
            setField(screen, "phase", enumValue(screen, "phase", "READY"));
            invoke(screen, "refreshInstallState", new Class<?>[0]);
            invoke(screen, "refreshInstallButton", new Class<?>[0]);
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("route-view", scale, width, height));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static PublishedRoutesScreen myRoutes(boolean withRecords) {
        var screen = new PublishedRoutesScreen(null, GameTestServices.live(), RouteCatalogClient.production(),
                PublisherIdentityStore.defaultLocation(), CatalogPublicationRegistry.defaultLocation());
        setField(screen, "loading", false);
        setField(screen, "recordsPending", false);
        setField(screen, "identity", galleryIdentity());
        if (!withRecords) return screen;
        String api = RouteCatalogClient.production().apiRoot();
        String week = Instant.now().minus(Duration.ofDays(6)).toString();
        List<CatalogPublication> mine = List.of(
                publication("AAAAAAAAAAAAAAAAAAAAA1", "Glacite tungsten loop", "dwarven_mines", 3, true, week, api),
                publication("AAAAAAAAAAAAAAAAAAAAA5", "Gemstone grinding route", "crystal_hollows", 1, true, week, api),
                publication("AAAAAAAAAAAAAAAAAAAAA9", "Practice route", "hub", 2, false, week, api));
        invoke(field(screen, "model"), "replace", new Class<?>[]{List.class}, mine);
        var summaries = (Map<String, Object>) field(screen, "summaries");
        for (var route : catalogRoutes()) summaries.put(route.id(), route);
        for (var publication : mine) {
            ((Map<String, Object>) field(screen, "previews")).put(publication.routeId(), previewOf(sampleRoute()));
        }
        try {
            Class<Enum> state = (Class<Enum>) Class.forName("com.babbur.waypointer.screen.PublishedRoutesScreen$LinkState");
            var links = (Map<String, Object>) field(screen, "links");
            links.put(mine.get(0).routeId(), Enum.valueOf(state, "CHANGED"));
            links.put(mine.get(1).routeId(), Enum.valueOf(state, "SAME"));
            links.put(mine.get(2).routeId(), Enum.valueOf(state, "NOT_LINKED"));
        } catch (ClassNotFoundException e) { throw new AssertionError(e); }
        return screen;
    }

    private static void selectMine(ClientGameTestContext context, String routeId) {
        context.runOnClient(client -> invoke(field(MinecraftCompat.screen(client), "model"), "select",
                new Class<?>[]{String.class}, routeId));
    }

    private static void shootMyRoutesStates(ClientGameTestContext context, int scale, int width, int height) {
        if (width > 0) {
            context.runOnClient(client -> {
                var screen = myRoutes(true);
                MinecraftCompat.setScreen(client, screen);
                invoke(field(screen, "model"), "select", new Class<?>[]{String.class}, "AAAAAAAAAAAAAAAAAAAAA1");
            });
            layoutAs(context, width, height);
            context.takeScreenshot(sized("my-routes", scale, width, height));
        }
        context.runOnClient(client -> MinecraftCompat.setScreen(client, myRoutes(true)));
        selectMine(context, "AAAAAAAAAAAAAAAAAAAAA5");
        layoutAs(context, width, height);
        context.takeScreenshot(sized("my-routes-same", scale, width, height));
        selectMine(context, "AAAAAAAAAAAAAAAAAAAAA9");
        layoutAs(context, width, height);
        context.takeScreenshot(sized("my-routes-not-linked", scale, width, height));
        // Narrow layouts open the selected route on its own page, as the catalog does.
        context.runOnClient(client -> {
            Screen screen = MinecraftCompat.screen(client);
            invoke(screen, "select", new Class<?>[]{String.class}, "AAAAAAAAAAAAAAAAAAAAA1");
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("my-routes-detail", scale, width, height));
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), "confirmDelete", new Class<?>[0]));
        context.waitTicks(2);
        if (width > 0) layoutAs(context, width, height);
        context.takeScreenshot(sized("my-routes-delete-confirm", scale, width, height));
        context.runOnClient(client -> MinecraftCompat.setScreen(client, myRoutes(false)));
        layoutAs(context, width, height);
        context.takeScreenshot(sized("my-routes-empty", scale, width, height));
        context.runOnClient(client -> {
            var screen = myRoutes(false);
            setField(screen, "recordsPending", true);
            MinecraftCompat.setScreen(client, screen);
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("my-routes-loading", scale, width, height));
        context.runOnClient(client -> MinecraftCompat.setScreen(client, null));
    }

    private static void shootUpdateFlow(ClientGameTestContext context, int scale, int width, int height) {
        String api = RouteCatalogClient.production().apiRoot();
        CatalogPublication publication = publication("AAAAAAAAAAAAAAAAAAAAA1", "Glacite tungsten loop",
                "dwarven_mines", 3, true, Instant.now().toString(), api);
        var identity = galleryIdentity();
        context.runOnClient(client -> {
            var home = myRoutes(true);
            MinecraftCompat.setScreen(client, new PublishedRouteEditScreen(home, GameTestServices.live(), RouteCatalogClient.production(),
                    identity, CatalogPublicationRegistry.defaultLocation(), publication));
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("route-edit", scale, width, height));
        context.runOnClient(client -> {
            var edit = (PublishedRouteEditScreen) MinecraftCompat.screen(client);
            invoke(edit, "chooseVisibility", new Class<?>[]{CatalogPublishRequest.Visibility.class},
                    CatalogPublishRequest.Visibility.UNLISTED);
        });
        context.waitTicks(2);
        context.takeScreenshot(sized("route-edit-changed", scale, width, height));
        context.runOnClient(client -> {
            var edit = (PublishedRouteEditScreen) MinecraftCompat.screen(client);
            MinecraftCompat.setScreen(client, new RouteReuploadScreen(edit, GameTestServices.live(),
                    RouteCatalogClient.production(), identity, CatalogPublicationRegistry.defaultLocation(),
                    publication));
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("route-reupload-empty", scale, width, height));
        context.runOnClient(client -> ((RouteReuploadScreen) MinecraftCompat.screen(client))
                .addRoutes(publishRoutes().subList(0, 3)));
        layoutAs(context, width, height);
        context.takeScreenshot(sized("route-reupload", scale, width, height));

        // The progress page, driven by hand: an operation that never completes on its own.
        var pending = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CompletableFuture<CatalogPublication>>();
        var sent = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var verifying = new java.util.concurrent.atomic.AtomicReference<
                com.babbur.waypointer.catalog.MinecraftAccountLinker.Progress>();
        context.runOnClient(client -> {
            var reupload = MinecraftCompat.screen(client);
            var home = myRoutes(true);
            MinecraftCompat.setScreen(client, new CatalogUpdateProgressScreen(reupload, home, publication,
                    "gallery", (progress, bodySent) -> {
                        sent.set(bodySent);
                        verifying.set(progress);
                        progress.verifying(true);
                        var future = new java.util.concurrent.CompletableFuture<CatalogPublication>();
                        pending.set(future);
                        return future;
                    }, null));
        });
        layoutAs(context, width, height);
        context.takeScreenshot(sized("route-update-verifying", scale, width, height));
        context.runOnClient(client -> verifying.get().verifying(false));
        context.waitTicks(3);
        context.takeScreenshot(sized("route-update-uploading", scale, width, height));
        context.runOnClient(client -> sent.get().run());
        context.waitTicks(30);
        context.takeScreenshot(sized("route-update-reviewing", scale, width, height));
        context.runOnClient(client -> pending.get().completeExceptionally(
                (Throwable) catalogFailure(422, "content_flagged", "flagged")));
        context.waitTicks(3);
        context.takeScreenshot(sized("route-update-flagged", scale, width, height));
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), "pressPrimary", new Class<?>[0]));
        context.waitTicks(2);
        context.runOnClient(client -> {
            var reupload = MinecraftCompat.screen(client);
            MinecraftCompat.setScreen(client, new CatalogUpdateProgressScreen(reupload, myRoutes(true), publication,
                    "gallery", (progress, bodySent) -> {
                        bodySent.run();
                        return java.util.concurrent.CompletableFuture.completedFuture(publication);
                    }, null));
        });
        layoutAs(context, width, height);
        context.waitTicks(30);
        context.takeScreenshot(sized("route-update-published", scale, width, height));
        context.runOnClient(client -> MinecraftCompat.setScreen(client, null));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Object owner, String fieldName, String constant) {
        try {
            Class type = owner.getClass().getDeclaredField(fieldName).getType();
            return Enum.valueOf(type, constant);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void shootMyRoutes(ClientGameTestContext context, int scale) {
        context.runOnClient(client -> {
            var screen = new PublishedRoutesScreen(null, GameTestServices.live(), RouteCatalogClient.production(),
                    PublisherIdentityStore.defaultLocation(),
                    CatalogPublicationRegistry.defaultLocation());
            setField(screen, "loading", false);
            setField(screen, "recordsPending", false);
            setField(screen, "identity", galleryIdentity());
            String api = RouteCatalogClient.production().apiRoot();
            String week = Instant.now().minus(Duration.ofDays(6)).toString();
            List<CatalogPublication> mine = List.of(
                    publication("AAAAAAAAAAAAAAAAAAAAA1", "Glacite tungsten loop", "dwarven_mines", 3, true, week, api),
                    publication("AAAAAAAAAAAAAAAAAAAAA5", "Gemstone grinding route", "crystal_hollows", 1, true, week, api),
                    publication("AAAAAAAAAAAAAAAAAAAAA9", "Practice route", "hub", 2, false, week, api));
            invoke(field(screen, "model"), "replace", new Class<?>[]{List.class}, mine);
            invoke(field(screen, "model"), "select", new Class<?>[]{String.class}, mine.getFirst().routeId());
            var summaries = (Map<String, Object>) field(screen, "summaries");
            for (var route : catalogRoutes()) summaries.put(route.id(), route);
            ((Map<String, Object>) field(screen, "previews")).put(mine.getFirst().routeId(), previewOf(sampleRoute()));
            try {
                Class<Enum> state = (Class<Enum>) Class.forName("com.babbur.waypointer.screen.PublishedRoutesScreen$LinkState");
                var links = (Map<String, Object>) field(screen, "links");
                links.put(mine.get(0).routeId(), Enum.valueOf(state, "CHANGED"));
                links.put(mine.get(1).routeId(), Enum.valueOf(state, "SAME"));
                links.put(mine.get(2).routeId(), Enum.valueOf(state, "NOT_LINKED"));
            } catch (ClassNotFoundException e) { throw new AssertionError(e); }
            MinecraftCompat.setScreen(client, screen);
        });
        context.waitTicks(3);
        context.takeScreenshot("gallery-my-routes-s" + scale);
    }

    private static CatalogPublication publication(
            String id, String title, String zone, int version, boolean isPublic, String created, String api) {
        return new CatalogPublication(id, "publisher", "Kaeso", title,
                "Ordered for one clean lap; check the mineshaft at the end.",
                isPublic ? CatalogPublishRequest.Visibility.PUBLIC
                        : CatalogPublishRequest.Visibility.UNLISTED,
                zone, version, 9, created, "/r/" + id, api, "0".repeat(64), Instant.now());
    }

    private static Object previewOf(WaypointGroup route) {
        try {
            var of = Class.forName("com.babbur.waypointer.screen.CatalogRoutePreview")
                    .getDeclaredMethod("of", List.class);
            of.setAccessible(true);
            return of.invoke(null, List.of(route));
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static WaypointGroup sampleRoute() {
        WaypointGroup route = WaypointGroup.create("Glacite tungsten", "dwarven_mines");
        int[][] points = {{0, 120, 0}, {14, 118, -6}, {30, 116, -4}, {44, 117, 8}, {52, 119, 24},
                {48, 121, 40}, {36, 120, 52}, {20, 118, 58}, {4, 116, 54}, {-8, 115, 44},
                {-14, 117, 30}, {-6, 119, 22}, {6, 121, 26}, {18, 120, 34}, {26, 118, 22}, {16, 117, 10}};
        for (int[] p : points) route.add(Waypoint.at(p[0], p[1], p[2]));
        route.toggleSubwaypoint(12);
        return route;
    }

    private static final Map<String, String> ICONS = Map.of(
            "AAAAAAAAAAAAAAAAAAAAA1", "minecraft:diamond_pickaxe*",
            "AAAAAAAAAAAAAAAAAAAAA2", "minecraft:red_stained_glass",
            "AAAAAAAAAAAAAAAAAAAAA3", "minecraft:oak_leaves",
            "AAAAAAAAAAAAAAAAAAAAA4", "minecraft:spider_eye",
            "AAAAAAAAAAAAAAAAAAAAA5", "minecraft:amethyst_cluster",
            "AAAAAAAAAAAAAAAAAAAAA6", "",
            "AAAAAAAAAAAAAAAAAAAAA7", "minecraft:redstone",
            "AAAAAAAAAAAAAAAAAAAAA8", "");

    private static List<CatalogRouteSummary> catalogRoutes() {
        String now = Instant.now().toString();
        String week = Instant.now().minus(Duration.ofDays(6)).toString();
        String months = Instant.now().minus(Duration.ofDays(70)).toString();
        String mc = CatalogRouteSummary.TAG_MINING_CULT;
        return List.of(
                route("AAAAAAAAAAAAAAAAAAAAA1", "Glacite tungsten loop", "Tungsten and umber nodes through the Glacite Tunnels, ordered for one clean lap with a mineshaft check at the end.",
                        "Kaeso", true, "dwarven_mines", "Dwarven Mines", 16, 412, week, now, List.of(mc)),
                route("AAAAAAAAAAAAAAAAAAAAA2", "Ruby under Amethyst Quadrant", "Ruby veins below the amethyst quadrant.",
                        "AAAHHHHHH", false, "crystal_hollows", "Crystal Hollows", 27, 126, months, week, List.of(mc)),
                route("AAAAAAAAAAAAAAAAAAAAA3", "Hideonleaf spots", "Every hideonleaf spawn on Galatea.",
                        "YourWhiteAngel", false, "galatea", "Galatea", 51, 88, months, months, List.of()),
                route("AAAAAAAAAAAAAAAAAAAAA4", "Invisibug", "Invisibug spawns, clockwise.",
                        "Liquing1", false, "galatea", "Galatea", 44, 61, week, week, List.of()),
                route("AAAAAAAAAAAAAAAAAAAAA5", "Gemstone grinding route", "Topaz and jade in one lap.",
                        "Mining Cult", true, "crystal_hollows", "Crystal Hollows", 38, 302, months, now, List.of(mc)),
                route("AAAAAAAAAAAAAAAAAAAAA6", "Voidling Extremist", "Voidling spawns in the End.",
                        "casihaingoai", false, "the_end", "The End", 5, 22, week, week, List.of()),
                route("AAAAAAAAAAAAAAAAAAAAA7", "Automaton spawns", "Lost Precursor City automatons.",
                        "BABBUR2", true, "crystal_hollows", "Crystal Hollows", 32, 240, months, months, List.of()),
                tooNew(route("AAAAAAAAAAAAAAAAAAAAA8", "Torrhus tree protection", "Critter trees in Torrhus Canyon.",
                        "M2AT", false, "torrhus_canyon", "Torrhus Canyon", 4, 9, now, now, List.of())));
    }

    private static CatalogRouteSummary tooNew(CatalogRouteSummary route) {
        return new CatalogRouteSummary(route.id(), route.title(), route.description(), route.authorName(),
                route.publisherId(), route.publisherVerified(), route.visibility(), route.zoneId(),
                route.zoneLabel(), route.waypointCount(), route.groupCount(), 12, route.version(),
                route.downloads(), route.createdAt(), route.updatedAt(), route.sharePath(), route.tags(),
                route.icon(), "1.14.0", route.publisherMigrated());
    }

    private static CatalogRouteSummary route(
            String id, String title, String description, String author, boolean verified, String zoneId,
            String zoneLabel, int waypoints, long installs, String created, String updated, List<String> tags) {
        return new CatalogRouteSummary(id, title, description, author, "", verified,
                CatalogPublishRequest.Visibility.PUBLIC, zoneId, zoneLabel, waypoints, 1,
                CatalogProtocol.currentCodecVersion(), 1, installs, created, updated, "/r/" + id, tags,
                ICONS.getOrDefault(id, ""), "", verified);
    }

    private static void setField(Object owner, String name, Object value) {
        try {
            var f = owner.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(owner, value);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void call(ClientGameTestContext context, String method) {
        context.runOnClient(client -> invoke(MinecraftCompat.screen(client), method, new Class<?>[0]));
        context.waitTicks(2);
    }

    private static Object field(Object owner, String name) {
        try {
            var f = owner.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(owner);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void shoot(ClientGameTestContext context, String name, int scale, Supplier<Screen> open) {
        context.runOnClient(client -> MinecraftCompat.setScreen(client, open.get()));
        context.waitTicks(3);
        context.takeScreenshot("gallery-" + name + "-s" + scale);
    }

    private static Object invoke(Object owner, String name, Class<?>[] types, Object... args) {
        try {
            Class<?> type = owner.getClass();
            while (true) {
                try {
                    var method = type.getDeclaredMethod(name, types);
                    method.setAccessible(true);
                    return method.invoke(owner, args);
                } catch (NoSuchMethodException missing) {
                    type = type.getSuperclass();
                    if (type == null) throw missing;
                }
            }
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static List<WaypointGroup> galleryRooms() {
        List<WaypointGroup> rooms = new java.util.ArrayList<>();
        for (String id : new String[]{"arrow-trap", "altar", "andesite", "atlas", "admin", "blue-skulls",
                "beams", "bridges", "buttons", "cages", "chambers", "dueces"}) {
            WaypointGroup room = WaypointGroup.create("FlameOfWar", id);
            room.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
            room.add(new Waypoint(4, 70, 4, "", 0x9C2EFF,
                    Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_ETHERWARP, 0.0));
            room.add(new Waypoint(9, 70, 9, "Chest", 0x2EE0FF,
                    Waypoint.FLAG_SKIP_ON_INTERACT | Waypoint.FLAG_DUNGEON_SECRET, 0.0));
            rooms.add(room);
        }
        return rooms;
    }

    private static String seed(ActiveGroupManager manager) {
        String zone = manager.currentZone() == null ? "private_world" : manager.currentZone().id();
        WaypointGroup ruby = WaypointGroup.create("Ruby route", zone);
        String[] names = {"Start", "", "Ledge", "", "", "&aDrop down", "", "", "", "", "", "", "", "Finish"};
        for (int i = 0; i < names.length; i++) {
            ruby.add(new Waypoint(10 + i * 37, 70 + (i % 3), 20 - i * 13,
                    names[i], 0xFF4040 + i * 0x0800, 0, 0.0));
        }
        ruby.toggleSubwaypoint(2);
        ruby.setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        ruby.setIcon("minecraft:red_stained_glass");
        ruby.setStyleOverride(WaypointStyle.EMPTY.with("labelScale", 1.5).with("showTracer", true));
        ruby.setWaypointStyle(5, WaypointStyle.EMPTY.with("waypointMarkerScale", 1.5));
        manager.add(ruby);
        WaypointGroup topaz = WaypointGroup.create("Topaz shortcut", zone);
        for (int i = 0; i < 6; i++) topaz.add(Waypoint.at(-10 - i * 4, 71, 5 + i));
        topaz.setEnabled(false);
        topaz.setIcon("minecraft:yellow_stained_glass");
        manager.add(topaz);
        WaypointGroup souls = WaypointGroup.create("Fairy souls", zone);
        for (int i = 0; i < 9; i++) souls.add(Waypoint.at(i * 7, 68, -i * 5));
        souls.setStyleOverride(WaypointStyle.EMPTY.with("showTracer", true));
        souls.setIcon("minecraft:ghast_tear*");
        manager.add(souls);
        manager.createFolder("Gemstones", zone, List.of(ruby.id(), topaz.id()));
        for (int i = 0; i < 4; i++) {
            WaypointGroup extra = WaypointGroup.create("Practice route " + (i + 1), zone);
            extra.add(Waypoint.at(i, 70, i));
            manager.add(extra);
        }
        manager.addTempWaypoint(3, 70, 3, "Teammate");
        manager.noteRouteEdited(ruby);
        manager.fireDataChanged();
        return ruby.id();
    }
}
