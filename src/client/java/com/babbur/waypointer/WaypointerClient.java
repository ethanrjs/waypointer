package com.babbur.waypointer;

import com.babbur.waypointer.api.internal.DefaultWaypointerApi;
import com.babbur.waypointer.api.WaypointerApi;
import com.babbur.waypointer.api.WaypointerApiEntrypoints;
import com.babbur.waypointer.catalog.PublishedSources;
import com.babbur.waypointer.chat.ChatCoordDetector;
import com.babbur.waypointer.chat.ChatImportCache;
import com.babbur.waypointer.chat.ChatImportDetector;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.commands.WaypointerCommands;
import com.babbur.waypointer.commands.DungeonCommands;
import com.babbur.waypointer.commands.CrystalHollowsCommands;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.Storage;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointerConfigCodec;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsMinimap;
import com.babbur.waypointer.crystal.CrystalHollowsStore;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRouteSync;
import com.babbur.waypointer.crystal.FairyGrottoRoutes;
import com.babbur.waypointer.crystal.CrystalHollowsTracker;
import com.babbur.waypointer.crystal.MetalDetectorController;
import com.babbur.waypointer.mineshaft.FrozenCorpseController;
import com.babbur.waypointer.crystal.StructureRelayController;
import com.babbur.waypointer.crystal.WishingCompassController;
import com.babbur.waypointer.debug.ServerTimingDiagnostics;
import com.babbur.waypointer.dungeon.DungeonBossGate;
import com.babbur.waypointer.dungeon.DungeonChestInteractionGuard;
import com.babbur.waypointer.dungeon.EtherwarpAlignmentCue;
import com.babbur.waypointer.dungeon.DungeonRoomRouteSync;
import com.babbur.waypointer.dungeon.DungeonRoomTimer;
import com.babbur.waypointer.dungeon.DungeonRoomZoneBridge;
import com.babbur.waypointer.dungeon.DungeonStateTracker;
import com.babbur.waypointer.dungeon.DungeonTriggerDetector;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import com.babbur.waypointer.codec.DungeonRouteImporter;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.input.WaypointRepositionMode;
import com.babbur.waypointer.input.WaypointerKeybinds;
import com.babbur.waypointer.catalog.MinecraftAccountAutoLink;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRoutes;
import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;
import com.babbur.waypointer.dungeon.DungeonRoomWaypointPlacement;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.i18n.RemoteLocales;
import com.babbur.waypointer.location.LocationTracker;
import com.babbur.waypointer.progression.DungeonRoomRoutes;
import com.babbur.waypointer.progression.ProximityTracker;
import com.babbur.waypointer.progression.TempWaypointCleaner;
import com.babbur.waypointer.progression.WorldJoinProgressReset;
import com.babbur.waypointer.render.TracerRenderer;
import com.babbur.waypointer.render.WaypointRenderer;
import com.babbur.waypointer.render.HappySnowmanSession;
import com.babbur.waypointer.render.gpu.OverlayRenderer;
import com.babbur.waypointer.screen.WaypointerGuiScreens;
import com.babbur.waypointer.screen.WaypointerScreen;
import com.babbur.waypointer.screen.WaypointerZoneCatalog;
import com.babbur.waypointer.update.WaypointerUpdateChecker;
import com.babbur.waypointer.util.FileMoves;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

public final class WaypointerClient implements ClientModInitializer {

    private static final String LEGACY_PERF_BACKUP = "perf-test-backup.wpc";

    /** Set once when the client has started; see {@link #services()}. */
    private static volatile ClientServices services;

    private ClientServices built;
    private OverlayRenderer overlayRenderer;
    private boolean dungeonRouteInDungeonContext;
    private Screen suspendedWaypointerGuiScreen;
    private String lastMenuArea;

    /**
     * The client's services, or null before the client has started. Only for code Minecraft or
     * Fabric calls with no way to pass them in (mixins, static callbacks) and for game tests;
     * everything else is handed what it needs when it is made.
     */
    public static ClientServices services() {
        return services;
    }

    /** Route names the manager makes itself, in the player's language when they are made. */
    private static ActiveGroupManager.RouteNamer translatedRouteNamer() {
        return new ActiveGroupManager.RouteNamer() {
            @Override
            public String newRoute(Zone zone) {
                return Component.translatable("waypointer.route.default_name",
                        zone.displayName().toLowerCase(Locale.ROOT)).getString();
            }

            @Override
            public String temporary() {
                return Component.translatable("waypointer.screen.main.route.temporary").getString();
            }
        };
    }

    static boolean shouldResetAfterDisconnect(Object disconnected, Object current) {
        return current == null || current == disconnected;
    }

    @Override
    public void onInitializeClient() {
        WaypointerConfig config = WaypointerConfig.load();
        recoverLegacyPerfTestBackup(config, legacyPerfBackupPath());
        DungeonConfig dungeonConfig = DungeonConfig.load();
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.setRouteNamer(translatedRouteNamer());
        manager.setDungeonRoomZones(zoneId -> DungeonRoomData.entry(zoneId) != null);
        Storage storage = Storage.defaultLocation();
        storage.load(manager);
        migrateLegacyDungeonRoutes(manager, storage, FabricLoader.getInstance().getConfigDir()
                .resolve(Waypointer.MOD_ID)
                .resolve("dungeon_rooms.json"));
        storage.attach(manager);
        manager.addZoneListener(this::onMenuAreaChanged);
        config.setDefaultReachRadiusListener((previous, current) -> {
            if (config.routesFollowDefaultReachRadius()) manager.followDefaultReachRadius(previous, current);
        });
        UniversalShareCodec.shareWithoutAngleBracketsWhen(config::shareCodesWithoutAngleBrackets);
        Runnable adoptDefaultReachRadius = () -> {
            if (config.routesFollowDefaultReachRadius()) manager.adoptDefaultReachRadius(config.defaultReachRadius());
        };
        adoptDefaultReachRadius.run();
        manager.addPersistentDataListener(adoptDefaultReachRadius);
        Minecraft minecraft = Minecraft.getInstance();
        WaypointGroup.setOwnerThread(minecraft::isSameThread);
        ServerTimingDiagnostics.install();
        WaypointerApi api = new DefaultWaypointerApi(manager, minecraft::isSameThread, minecraft, config);
        Surfaces.useMenuOpacity(config::menuOpacity);

        new LocationTracker(manager).install();
        CrystalHollowsStore crystalHollowsStore = CrystalHollowsStore.loadDefault();
        CrystalHollowsTracker crystalHollowsTracker = new CrystalHollowsTracker(manager, config, crystalHollowsStore);
        CrystalHollowsStructureRoutes.usePivotsFrom(crystalHollowsTracker);
        manager.setStructureZoneSource(() -> {
            var structure = crystalHollowsTracker.sidebarStructure();
            return crystalHollowsTracker.active() && CrystalHollowsStructureZones.supports(structure)
                    ? CrystalHollowsStructureZones.zoneId(structure) : null;
        });
        crystalHollowsTracker.install();
        CrystalHollowsStructureRouteSync structureRouteSync =
                new CrystalHollowsStructureRouteSync(manager, crystalHollowsTracker);
        structureRouteSync.install();
        FairyGrottoRoutes.install(manager, crystalHollowsTracker, structureRouteSync::sync);
        new CrystalHollowsMinimap(crystalHollowsTracker, config).install();
        WishingCompassController crystalHollowsCompass = new WishingCompassController(crystalHollowsTracker, config);
        crystalHollowsCompass.install();
        new MetalDetectorController(manager, crystalHollowsTracker, config).install();
        new FrozenCorpseController(manager, config).install();
        PublishedSources.install(FabricLoader.getInstance().getConfigDir()
                .resolve(Waypointer.MOD_ID).resolve("publisher").resolve("published-sources.json"));
        new StructureRelayController(crystalHollowsTracker, config).install();
        new CrystalHollowsCommands(crystalHollowsTracker, crystalHollowsCompass, config).install();

        DungeonStateTracker dungeonTracker = new DungeonStateTracker(manager, dungeonConfig);
        DungeonRoomWaypointPlacement.useRoomsFrom(dungeonTracker::currentRoom);
        WaypointRepositionMode repositionMode = new WaypointRepositionMode(config, () -> built);
        WaypointerKeybinds keybinds = new WaypointerKeybinds(this::openGui, manager, config, repositionMode);
        ChatImportCache chatImportCache = new ChatImportCache();
        ChatImportDetector chatImportDetector = new ChatImportDetector(config, chatImportCache);
        built = new ClientServices(config, dungeonConfig, manager, storage, api, dungeonTracker,
                crystalHollowsTracker, crystalHollowsCompass, repositionMode, keybinds, chatImportDetector);
        services = built;

        DungeonChestInteractionGuard chestInteractionGuard = new DungeonChestInteractionGuard();
        chestInteractionGuard.install();
        new ProximityTracker(manager, config, chestInteractionGuard, dungeonConfig).install();
        new TempWaypointCleaner(manager).install();
        new WorldJoinProgressReset(manager, config).install();
        HappySnowmanSession.install();
        WaypointRenderer waypointRenderer = new WaypointRenderer(manager, config, dungeonConfig,
                repositionMode::isEditModeEnabled);
        waypointRenderer.install();
        overlayRenderer = OverlayRenderer.install(waypointRenderer, manager, config);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            OverlayRenderer renderer = overlayRenderer;
            client.execute(() -> {
                if (renderer != null && renderer == overlayRenderer
                        && shouldResetAfterDisconnect(handler, client.getConnection())) {
                    renderer.resetScene();
                }
            });
        });
        new TracerRenderer(manager, config, dungeonConfig).install();
        new EtherwarpAlignmentCue(manager, config::etherwarpAlignmentSound).install();
        repositionMode.install();

        installDungeonSubsystem(built, chestInteractionGuard);

        new WaypointerCommands(built, chatImportCache, this::openGui).install();
        keybinds.install();
        new ChatCoordDetector(config, manager).install();
        chatImportDetector.install();
        RemoteLocales.install();
        WaypointerUpdateChecker.install(config);
        int apiEntrypoints = WaypointerApiEntrypoints.invokeFabricEntrypoints(api);
        if (apiEntrypoints > 0) {
            Waypointer.LOGGER.info("Invoked {} Waypointer API integration(s)", apiEntrypoints);
        }

        ClientTickEvents.END_CLIENT_TICK.register(client -> storage.pumpPendingSnapshot());
        ClientLifecycleEvents.CLIENT_STOPPING.register(this::onClientStopping);
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> MinecraftAccountAutoLink.onClientStarted());

        Waypointer.LOGGER.info("Waypointer client ready -- {} route(s) loaded", manager.allGroups().size());
    }

    private static Path legacyPerfBackupPath() {
        return FabricLoader.getInstance().getConfigDir()
                .resolve(Waypointer.MOD_ID).resolve(LEGACY_PERF_BACKUP);
    }

    static void recoverLegacyPerfTestBackup(WaypointerConfig config, Path backup) {
        if (config == null || backup == null) return;
        Path recovery = backup.resolveSibling(backup.getFileName() + ".recovery");
        try {
            if (Files.exists(backup)) {
                FileMoves.replace(backup, recovery);
            } else if (!Files.exists(recovery)) {
                return;
            }

            WaypointerConfig recovered = WaypointerConfigCodec.decode(
                    Files.readString(recovery).trim());
            config.replaceWith(recovered);
            Path archived = recovery.resolveSibling(
                    recovery.getFileName() + ".recovered-" + UUID.randomUUID());
            FileMoves.replace(recovery, archived);
            Waypointer.LOGGER.info(
                    "Recovered settings from an interrupted performance test; archived snapshot at {}",
                    archived);
        } catch (Exception failure) {
            Waypointer.LOGGER.warn(
                    "Could not recover legacy perf-test settings backup; retained it at {}",
                    recovery, failure);
        }
    }

    private void onClientStopping(Minecraft client) {
        if (overlayRenderer != null) {
            runShutdownStep("overlay renderer", overlayRenderer::close);
            overlayRenderer = null;
        }
        runShutdownStep("waypoint storage", built.storage()::flush);
        runShutdownStep("configuration", built.config()::flush);
        runShutdownStep("dungeon configuration", built.dungeonConfig()::flush);
        runShutdownStep("Crystal Hollows storage", built.crystalHollowsTracker()::flush);
    }

    static void migrateLegacyDungeonRoutes(ActiveGroupManager manager, Storage storage, Path legacyFile) {
        if (!Files.isRegularFile(legacyFile)) return;
        int migrated;
        try {
            DungeonRouteImporter.Result decoded =
                    DungeonRouteImporter.parse(Files.readString(legacyFile));
            migrated = DungeonRoomRouteLibrary.installMissingLegacyRoutes(
                    manager, decoded.groups());
            if (migrated > 0) {
                storage.save(manager);
                // Kept for the next launch: the migrated routes never reached waypoint storage.
                if (storage.debugSnapshot().writesBlocked()) return;
            }
        } catch (Exception failure) {
            Waypointer.LOGGER.warn(
                    "Could not migrate legacy dungeon routes from {}; leaving the file untouched",
                    legacyFile, failure);
            return;
        }
        Path retired = legacyFile.resolveSibling(legacyFile.getFileName() + ".migrated");
        try {
            Files.move(legacyFile, retired, StandardCopyOption.REPLACE_EXISTING);
            Waypointer.LOGGER.info(
                    "Migrated {} legacy dungeon route(s) into waypoint storage; kept {} as a backup",
                    migrated, retired);
        } catch (Exception failure) {
            Waypointer.LOGGER.warn(
                    "Migrated legacy dungeon routes but could not retire {}; it will be read again next launch",
                    legacyFile, failure);
        }
    }

    private static void runShutdownStep(String name, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException failure) {
            Waypointer.LOGGER.error("Failed to close {} during client shutdown", name, failure);
        }
    }

    private void openGui() {
        Minecraft mc = Minecraft.getInstance();
        Screen currentScreen = MinecraftCompat.screen(mc);
        if (WaypointerGuiScreens.owns(currentScreen)) {
            suspendedWaypointerGuiScreen = currentScreen;
            MinecraftCompat.setScreen(mc, null);
            return;
        }

        Screen resume = resumableWaypointerGuiScreen();
        if (resume != null) {
            suspendedWaypointerGuiScreen = null;
            MinecraftCompat.setScreen(mc, resume);
            return;
        }

        WaypointerScreen.open(built);
    }

    /**
     * Leaving an area makes the menu open on the new island again (issue #198): a main menu put
     * away with the keybind is not resumed, and the island picked in the menu is forgotten.
     */
    private void onMenuAreaChanged(Zone zone) {
        String area = WaypointerZoneCatalog.areaKey(zone == null ? Zone.UNKNOWN.id() : zone.id());
        if (!area.equals(lastMenuArea) && suspendedWaypointerGuiScreen instanceof WaypointerScreen) {
            suspendedWaypointerGuiScreen = null;
        }
        lastMenuArea = area;
        WaypointerZoneCatalog.onZoneChanged(zone);
    }

    private Screen resumableWaypointerGuiScreen() {
        Screen screen = suspendedWaypointerGuiScreen;
        if (screen == null) return null;
        if (!WaypointerGuiScreens.owns(screen)) {
            suspendedWaypointerGuiScreen = null;
            return null;
        }
        return screen;
    }

    private void installDungeonSubsystem(ClientServices services, DungeonChestInteractionGuard chestInteractionGuard) {
        ActiveGroupManager manager = services.manager();
        DungeonConfig dungeonConfig = services.dungeonConfig();
        DungeonStateTracker dungeonTracker = services.dungeonTracker();
        dungeonRouteInDungeonContext = false;
        manager.addZoneListener(zone -> onDungeonRouteContextChanged(manager, zone));
        Zone currentZone = manager.currentZone();
        if (currentZone != null) onDungeonRouteContextChanged(manager, currentZone);
        dungeonTracker.install();
        new DungeonRoomZoneBridge(manager, dungeonTracker).install();
        new DungeonRoomRouteSync(manager, dungeonTracker, dungeonConfig,
                services.repositionMode()::isEditModeEnabled).install();
        new DungeonTriggerDetector(dungeonTracker, dungeonConfig, manager).install();
        new DungeonRoomTimer(manager, dungeonTracker, dungeonConfig).install();
        new DungeonBossGate(manager, dungeonTracker).install();
        new DungeonCommands(manager, () -> WaypointerScreen.openDungeonRooms(services)).install();
    }

    private void onDungeonRouteContextChanged(ActiveGroupManager manager, Zone zone) {
        boolean nowBroadDungeon = isBroadDungeonRouteZone(zone);
        boolean nowDungeonContext = isDungeonRouteContextZone(zone);
        if (nowBroadDungeon && !dungeonRouteInDungeonContext) {
            resetDungeonRoomRouteGroupProgress(manager);
        }
        dungeonRouteInDungeonContext = nowDungeonContext;
    }

    private static void resetDungeonRoomRouteGroupProgress(ActiveGroupManager manager) {
        boolean changed = false;
        for (var group : manager.allGroups()) {
            if (!DungeonRoomRoutes.isDungeonRoomRoute(group)) continue;
            int beforeIndex = group.currentIndex();
            boolean beforeComplete = group.isComplete();
            group.resetProgress();
            if (beforeIndex != group.currentIndex() || beforeComplete != group.isComplete()) {
                changed = true;
            }
        }
        if (changed) {
            manager.fireDataChanged();
        }
    }

    private static boolean isDungeonRouteContextZone(Zone zone) {
        return DungeonRoomZoneBridge.isDungeonContextZone(zone);
    }

    private static boolean isBroadDungeonRouteZone(Zone zone) {
        return zone != null && Zone.isCatacombsFloor(zone.id());
    }
}
