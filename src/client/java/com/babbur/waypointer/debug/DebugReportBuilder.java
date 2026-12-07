package com.babbur.waypointer.debug;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.MinecraftLink;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.codec.DecodeDebug;
import com.babbur.waypointer.codec.ImportFailures;
import com.babbur.waypointer.codec.RouteLibraryCodec;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.Storage;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRoutes;
import com.babbur.waypointer.crystal.SkyblockerAuthentication;
import com.babbur.waypointer.crystal.SkyblockerStructureController;
import com.babbur.waypointer.crystal.StructureRelayController;
import com.babbur.waypointer.debug.DebugReport.Row;
import com.babbur.waypointer.debug.DebugReport.Tone;
import com.babbur.waypointer.debug.DebugReportExport.Category;
import com.babbur.waypointer.debug.DebugReportIds.Keys;
import com.babbur.waypointer.dungeon.DungeonCoreSignature;
import com.babbur.waypointer.dungeon.DungeonRoom;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.DungeonRoomZoneBridge;
import com.babbur.waypointer.dungeon.DungeonStateTracker;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.i18n.RemoteLocales;
import com.babbur.waypointer.input.WaypointerKeybinds;
import com.babbur.waypointer.location.LocationTracker;
import com.babbur.waypointer.render.HudCaching;
import com.babbur.waypointer.render.RenderCost;
import com.babbur.waypointer.render.RenderDiagnostics;
import com.babbur.waypointer.render.gpu.OverlayRenderer;
import com.babbur.waypointer.screen.settings.Setting;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Builds the troubleshooting report shown by {@code /wp debug} and attached to feedback.
 *
 * <p>Capturing happens in two phases. {@link #capture} runs on the client thread and reads every piece of
 * live game and Waypointer state into immutable values; it is cheap. The {@link Supplier} it returns does
 * the slow, thread-safe work (file metadata, the log tail, route encoding, clipboard decoding) and
 * assembles the report, so the screen can run it on {@link #WORKER} and never block a frame.
 */
public final class DebugReportBuilder {

    static final String SCHEMA = "3";
    private static final int LOG_TAIL_LINES = 60;
    private static final String SECTION_KEY = "waypointer.debug.section.";
    private static final String SUBTITLE_KEY = "waypointer.debug.subtitle.";
    /** Sections whose full heading is too long for the screen's section list. */
    private static final Set<String> SHORT_SIDEBAR_LABELS = Set.of(
            DebugReportIds.SUMMARY, DebugReportIds.ACTIVE_MODS, DebugReportIds.SERVER_CONTEXT,
            DebugReportIds.STORAGE_HEALTH, DebugReportIds.PERFORMANCE, DebugReportIds.SETTINGS,
            DebugReportIds.TRACER_SETTINGS, DebugReportIds.DUNGEON_PATHS, DebugReportIds.ACTIVE_ROUTES,
            DebugReportIds.SAVED_ROUTES, DebugReportIds.IMPORT_FAILURES, DebugReportIds.CATALOG_FAILURES,
            DebugReportIds.ZLIB, DebugReportIds.DUNGEON_OVERVIEW, DebugReportIds.SETTINGS_CHANGES,
            DebugReportIds.CODEC_CLIPBOARD);

    /** One background thread, created on demand and released when idle. */
    private static final Executor WORKER = createWorker();

    private final Minecraft client;
    /** Null for a report without live Waypointer state. */
    private final ClientServices services;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final boolean feedback;
    private final List<Part> parts = new ArrayList<>();

    /** A slice of the report whose slow part runs in the second phase. */
    private record Part(String id, Category category, Supplier<List<DebugReport.Section>> finish) {}

    public record FeedbackSnapshot(String fullReport, String anonymizedReport) {
        public String report(boolean anonymize) {
            return anonymize ? anonymizedReport : fullReport;
        }
    }

    private DebugReportBuilder(Minecraft client, ClientServices services, boolean feedback) {
        this.client = client;
        this.services = services;
        this.manager = services == null ? null : services.manager();
        this.config = services == null ? null : services.config();
        this.feedback = feedback;
    }

    /**
     * Reads live state on the client thread. The returned supplier finishes the report and may run on any
     * thread. {@code services} may be null; live Waypointer sections are then skipped.
     */
    public static Supplier<DebugReport> capture(Minecraft client, ClientServices services,
                                                boolean includeClipboard) {
        requireClientThread(client);
        DebugReportBuilder builder = new DebugReportBuilder(client, services, !includeClipboard);
        builder.captureAll(includeClipboard);
        List<Part> parts = List.copyOf(builder.parts);
        return () -> finish(parts);
    }

    /** {@link #capture} followed by the second phase on the report worker thread. */
    public static CompletableFuture<DebugReport> captureAsync(Minecraft client, ClientServices services) {
        Supplier<DebugReport> finish = capture(client, services, true);
        return CompletableFuture.supplyAsync(finish, WORKER);
    }

    /** A complete report for feedback, with and without anonymization. Runs entirely on the client thread. */
    public static FeedbackSnapshot feedbackSnapshot(Minecraft client, ClientServices services) {
        return feedbackCapture(client, services).get();
    }

    /**
     * {@link #feedbackSnapshot} without holding up a frame: live state is read now, on the client
     * thread, and the log scan, route codes and anonymizing run on the report worker thread.
     */
    public static CompletableFuture<FeedbackSnapshot> feedbackSnapshotAsync(
            Minecraft client, ClientServices services) {
        return CompletableFuture.supplyAsync(feedbackCapture(client, services), WORKER);
    }

    /** Reads live state and the names to anonymize; the returned supplier may run on any thread. */
    private static Supplier<FeedbackSnapshot> feedbackCapture(Minecraft client, ClientServices services) {
        Supplier<DebugReport> finish = capture(client, services, false);
        List<String> sensitiveValues = new ArrayList<>();
        sensitiveValues.add(client.getUser().getName());
        sensitiveValues.add(System.getProperty("user.name", ""));
        sensitiveValues.add(System.getProperty("user.home", ""));
        if (client.level != null) {
            for (var player : client.level.players()) sensitiveValues.add(player.getName().getString());
        }
        if (client.getConnection() != null) {
            for (var player : client.getConnection().getListedOnlinePlayers()) {
                sensitiveValues.add(player.getProfile().name());
            }
        }
        return () -> {
            List<DebugReportExport.Section> sections = finish.get().exportSections();
            return new FeedbackSnapshot(
                    DebugReportAnonymizer.removeSecrets(
                            DebugReportExport.format(sections, DebugReportExport.Options.allEnabled())),
                    DebugReportAnonymizer.anonymize(sections, sensitiveValues));
        };
    }

    private static void requireClientThread(Minecraft client) {
        if (!client.isSameThread()) {
            throw new IllegalStateException("Capture the debug report on the client thread.");
        }
    }

    private static Executor createWorker() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "waypointer-debug-report");
                    thread.setDaemon(true);
                    return thread;
                });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private static DebugReport finish(List<Part> parts) {
        List<DebugReport.Section> sections = new ArrayList<>();
        for (Part part : parts) {
            try {
                sections.addAll(part.finish().get());
            } catch (Throwable error) {
                sections.add(unavailable(part.id(), part.category(), error));
            }
        }
        return new DebugReport(sections);
    }

    private void captureAll(boolean includeClipboard) {
        safely(DebugReportIds.SUMMARY, Category.CORE, this::summary);
        safely(DebugReportIds.PC_SPECS, Category.PC_SPECS, this::pcSpecs);
        safely(DebugReportIds.ZLIB, Category.CORE, this::zlib);
        safely(DebugReportIds.ACTIVE_MODS, Category.ACTIVE_MODS, this::activeMods);

        if (manager == null || config == null) {
            Draft unavailable = draft(DebugReportIds.PERFORMANCE, subtitle("unavailable"), Category.CORE);
            unavailable.warn("Unavailable", "Open this screen through /wp debug to capture live Waypointer state.");
            ready(unavailable);
        } else {
            safely(DebugReportIds.SERVER_CONTEXT, Category.SERVER_CONTEXT, this::serverContext);
            safely(DebugReportIds.SERVER_TIMING, Category.SERVER_CONTEXT, this::serverTiming);
            safely(DebugReportIds.CRYSTAL_HOLLOWS, Category.SERVER_CONTEXT, this::crystalHollows);
            safely(DebugReportIds.STRUCTURE_SHARING, Category.SERVER_CONTEXT, this::structureSharing);
            safely(DebugReportIds.PUBLISHING_IDENTITY, Category.SERVER_CONTEXT, this::publishingIdentity);
            safely(DebugReportIds.STORAGE_HEALTH, Category.CORE, this::storageHealth);
            safely(DebugReportIds.CLIENT_RUNTIME, Category.CORE, this::clientRuntime);
            safely(DebugReportIds.HUD_CACHING, Category.CORE, this::hudCaching);
            safely(DebugReportIds.LANGUAGE, Category.SETTINGS_AND_CHANGES, this::language);
            safely(DebugReportIds.ROUTE_ACTIVATION, Category.ROUTES_AND_WAYPOINTS, this::routeActivation);
            safely(DebugReportIds.ROUTE_IDS, Category.ROUTES_AND_WAYPOINTS, this::routeIds);
            safely(DebugReportIds.SAVED_ROUTES, Category.ROUTES_AND_WAYPOINTS, this::savedRoutes);
            safely(DebugReportIds.IMPORT_FAILURES, Category.RECENT_LOGS_AND_ACTIVITY, this::importFailures);
            safely(DebugReportIds.CATALOG_FAILURES, Category.RECENT_LOGS_AND_ACTIVITY, this::catalogFailures);
            safely(DebugReportIds.PERFORMANCE, Category.CORE, this::performance);
            safely(DebugReportIds.SETTINGS, Category.SETTINGS_AND_CHANGES, this::settings);
            safely(DebugReportIds.TRACER_SETTINGS, Category.SETTINGS_AND_CHANGES, this::tracerSettings);
            safely(DebugReportIds.LIVE_TRACER, Category.SETTINGS_AND_CHANGES, this::renderDiagnostics);
            safely(DebugReportIds.KEYBINDS, Category.SETTINGS_AND_CHANGES, this::keybinds);
            safely(DebugReportIds.ACTIVE_ROUTES, Category.ROUTES_AND_WAYPOINTS, this::activeRoutes);
        }

        safely(DebugReportIds.DUNGEON_OVERVIEW, Category.SERVER_CONTEXT, this::dungeon);
        safely(DebugReportIds.SETTINGS_CHANGES, Category.SETTINGS_AND_CHANGES, this::settingsChanges);
        safely(DebugReportIds.UI_ACTIVITY, Category.RECENT_LOGS_AND_ACTIVITY, this::recentActivity);
        if (includeClipboard) safely(DebugReportIds.CODEC_CLIPBOARD, Category.ROUTES_AND_WAYPOINTS, this::clipboard);
    }

    // ---- section plumbing ----

    private static final class Draft {
        private final String id;
        private final Component title;
        private final Component sidebarLabel;
        private final Component subtitle;
        private final Category category;
        private final List<Row> rows = new ArrayList<>();

        Draft(String id, Component title, Component sidebarLabel, Component subtitle, Category category) {
            this.id = id;
            this.title = title;
            this.sidebarLabel = sidebarLabel;
            this.subtitle = subtitle;
            this.category = category;
        }

        Draft value(String key, String value, Tone tone) {
            rows.add(new Row.Value(key, value, tone));
            return this;
        }

        Draft kv(String key, String value) {
            return value(key, value, Tone.PLAIN);
        }

        Draft dim(String key, String value) {
            return value(key, value, Tone.DIM);
        }

        Draft warn(String key, String value) {
            return value(key, value, Tone.WARN);
        }

        Draft flag(String key, boolean value) {
            return value(key, String.valueOf(value), value ? Tone.ON : Tone.OFF);
        }

        Draft onOff(String key, boolean value) {
            return value(key, value ? "on" : "off", value ? Tone.ON : Tone.OFF);
        }

        Draft number(String key, String value) {
            return value(key, value, Tone.NUMBER);
        }

        Draft note(String text) {
            rows.add(new Row.Note(text));
            return this;
        }

        Draft add(Row row) {
            rows.add(row);
            return this;
        }

        DebugReport.Section build() {
            return new DebugReport.Section(id, title, sidebarLabel, subtitle, category, rows);
        }
    }

    static Component sectionTitle(String id) {
        return Component.translatable(SECTION_KEY + id);
    }

    static Component sidebarLabel(String id) {
        return SHORT_SIDEBAR_LABELS.contains(id)
                ? Component.translatable(SECTION_KEY + id + ".short") : sectionTitle(id);
    }

    private static Component subtitle(String key, Object... args) {
        return Component.translatable(SUBTITLE_KEY + key, args);
    }

    private static Draft draft(String id, Component subtitle, Category category) {
        return new Draft(id, sectionTitle(id), sidebarLabel(id), subtitle, category);
    }

    private static DebugReport.Section unavailable(String id, Category category, Throwable error) {
        Draft draft = new Draft(id,
                Component.translatable(SECTION_KEY + "unavailable", sectionTitle(id)),
                Component.translatable(SECTION_KEY + "unavailable.short", sidebarLabel(id)),
                subtitle("capture_failed"), category);
        draft.warn("Reason", error.getClass().getSimpleName()
                + (error.getMessage() == null ? "" : ": " + DebugReport.oneLine(error.getMessage())));
        return draft.build();
    }

    /** Adds sections that are already complete. */
    private void ready(Draft... drafts) {
        List<DebugReport.Section> sections = new ArrayList<>(drafts.length);
        for (Draft draft : drafts) sections.add(draft.build());
        List<DebugReport.Section> done = List.copyOf(sections);
        parts.add(new Part(drafts[0].id, drafts[0].category, () -> done));
    }

    /** Adds a part whose sections are produced in the second phase; {@code finish} must be thread-safe. */
    private void later(String id, Category category, Supplier<List<DebugReport.Section>> finish) {
        parts.add(new Part(id, category, finish));
    }

    private void safely(String id, Category category, Runnable capture) {
        int before = parts.size();
        try {
            capture.run();
        } catch (Throwable error) {
            while (parts.size() > before) parts.removeLast();
            DebugReport.Section failed = unavailable(id, category, error);
            parts.add(new Part(id, category, () -> List.of(failed)));
        }
    }

    // ---- sections ----

    private void summary() {
        Draft d = draft(DebugReportIds.SUMMARY, subtitle("schema", SCHEMA), Category.CORE);
        d.kv("Captured", Instant.now().toString());
        d.kv("Report schema", SCHEMA);
        d.kv("Waypointer", loadedModVersion(Waypointer.MOD_ID));
        d.kv("Minecraft", loadedModVersion("minecraft"));
        d.kv("Fabric Loader", loadedModVersion("fabricloader"));
        d.dim("Command", feedback ? "Settings > Send Feedback" : "/wp debug");
        d.dim(Keys.PRIVACY, feedback
                ? "Review this snapshot before sending. Clipboard contents are not collected."
                : "Sensitive sections require confirmation before copying.");
        ready(d);
    }

    private void pcSpecs() {
        Draft d = draft(DebugReportIds.PC_SPECS, subtitle("review"), Category.PC_SPECS);
        Runtime runtime = Runtime.getRuntime();
        d.kv("Operating system", System.getProperty("os.name", "unknown") + " " + System.getProperty("os.version", ""));
        d.kv("Architecture", System.getProperty("os.arch", "unknown"));
        d.kv("Java", System.getProperty("java.version", "unknown")
                + " (" + System.getProperty("java.vendor", "unknown") + ")");
        d.dim("Java runtime", System.getProperty("java.vm.name", "unknown")
                + " " + System.getProperty("java.runtime.version", ""));
        String cpuModel = System.getenv("PROCESSOR_IDENTIFIER");
        d.kv("CPU", cpuModel == null || cpuModel.isBlank()
                ? "model unavailable; " + runtime.availableProcessors() + " logical processors" : cpuModel);
        d.number("Logical CPUs", String.valueOf(runtime.availableProcessors()));
        try {
            var operatingSystem = ManagementFactory.getOperatingSystemMXBean();
            if (operatingSystem instanceof com.sun.management.OperatingSystemMXBean extended) {
                d.kv("System memory", formatBytes(extended.getTotalMemorySize()));
            }
        } catch (Throwable ignored) {
            d.warn("System memory", "Unavailable");
        }
        d.kv("JVM memory", formatBytes(runtime.totalMemory() - runtime.freeMemory())
                + " used / " + formatBytes(runtime.maxMemory()) + " max");

        String gpuVendor = "unavailable";
        String gpuBackend = "unavailable";
        String gpuImplementation = "unavailable";
        try {
            var device = RenderSystem.tryGetDevice();
            if (device != null) {
                MinecraftCompat.GpuInfo gpu = MinecraftCompat.gpuInfo(device);
                gpuVendor = gpu.vendor();
                gpuBackend = gpu.backend();
                gpuImplementation = gpu.implementation();
            }
        } catch (Throwable ignored) {
            // The report says "unavailable".
        }
        d.kv("GPU vendor", gpuVendor);
        d.kv("GPU backend", gpuBackend);
        d.dim("GPU", gpuImplementation);

        try {
            var window = client.getWindow();
            d.kv("Window", window.getWidth() + "x" + window.getHeight() + " physical, "
                    + window.getGuiScaledWidth() + "x" + window.getGuiScaledHeight() + " GUI");
            d.onOff("VSync", client.options.enableVsync().get());
            d.number("FPS limit", String.valueOf(client.options.framerateLimit().get()));
        } catch (Throwable ignored) {
            d.warn("Video settings", "Unavailable");
        }
        ready(d);
    }

    private void zlib() {
        // Compresses and decodes sample routes: second phase.
        later(DebugReportIds.ZLIB, Category.CORE, () -> List.of(zlibSection()));
    }

    private static DebugReport.Section zlibSection() {
        Draft d = draft(DebugReportIds.ZLIB, null, Category.CORE);
        ZlibDiagnostics.Report report = ZlibDiagnostics.report();
        d.value("Output", report.classic() ? "same as classic zlib"
                : "differs from classic zlib (zlib-ng or another build)", report.classic() ? Tone.GOOD : Tone.WARN);
        d.dim("Fingerprint", report.fingerprint());
        d.dim("Loaded zlib", switch (report.libraries().scan()) {
            case NOT_LINUX -> "not readable on this system";
            case UNREADABLE -> "unreadable";
            case LISTED -> report.libraries().names().isEmpty()
                    ? "none loaded (Java's own copy)" : String.join(", ", report.libraries().names());
        });
        d.dim("LD_PRELOAD", switch (report.preload()) {
            case NOT_SET -> "not set";
            case WITH_ZLIB -> "set, includes a zlib";
            case WITHOUT_ZLIB -> "set, no zlib";
        });
        d.flag("Writes same catalog text", report.sameCatalogText());
        catalogCheck(d, "Reads classic zlib route", report.classicRouteCheck());
        catalogCheck(d, "Reads its own route", report.ownRouteCheck());
        return d.build();
    }

    private static void catalogCheck(Draft d, String label, ZlibDiagnostics.RouteCheck check) {
        d.value(label, check.accepted() ? "accepted" : "rejected: " + check.failure(),
                check.accepted() ? Tone.GOOD : Tone.BAD);
    }

    private void activeMods() {
        List<ModContainer> mods = new ArrayList<>(FabricLoader.getInstance().getAllMods());
        mods.sort(Comparator
                .comparing((ModContainer mod) -> mod.getMetadata().getId(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(mod -> mod.getMetadata().getName(), String.CASE_INSENSITIVE_ORDER));
        Draft d = draft(DebugReportIds.ACTIVE_MODS, subtitle("loaded", mods.size()), Category.ACTIVE_MODS);
        for (ModContainer mod : mods) {
            d.dim(mod.getMetadata().getId(), DebugReport.oneLine(mod.getMetadata().getName()) + ": "
                    + mod.getMetadata().getVersion().getFriendlyString());
        }
        ready(d);
    }

    private void serverContext() {
        Draft d = draft(DebugReportIds.SERVER_CONTEXT, subtitle("live_context"), Category.SERVER_CONTEXT);
        var server = client.getCurrentServer();
        d.kv(Keys.CONNECTION, server == null
                ? (client.level == null ? "Not connected" : "Local or address unavailable") : server.ip);
        d.flag("World loaded", client.level != null);
        var zone = manager.currentZone();
        d.kv(Keys.WAYPOINTER_ZONE, zone == null
                ? "(none)" : DebugReport.oneLine(zone.displayName()) + " (" + DebugReport.oneLine(zone.id()) + ")");
        Player player = client.player;
        if (player == null) {
            d.warn("Player", "Unavailable");
        } else {
            d.number("Player position", String.format(Locale.ROOT,
                    "%.3f, %.3f, %.3f", player.getX(), player.getY(), player.getZ()));
            d.number("Player block", player.blockPosition().getX() + ", "
                    + player.blockPosition().getY() + ", " + player.blockPosition().getZ());
            d.kv("View", String.format(Locale.ROOT, "yaw %.1f, pitch %.1f", player.getYRot(), player.getXRot()));
        }
        d.dim(Keys.HYPIXEL_MOD_API, DebugSignals.hypixelApiLine());
        d.dim("Location detection", LocationTracker.debugLine());
        ready(d);
    }

    private void crystalHollows() {
        Draft d = draft(DebugReportIds.CRYSTAL_HOLLOWS,
                Component.translatable("waypointer.crystal.debug.subtitle"), Category.SERVER_CONTEXT);
        d.dim(Component.translatable("waypointer.crystal.debug.state").getString(), DebugSignals.crystalHollowsLine(
                services == null ? null : services.crystalHollowsTracker(),
                services == null ? null : services.crystalHollowsCompass()));
        var tracker = services == null ? null : services.crystalHollowsTracker();
        d.dim("Detection", DebugSignals.crystalDetectorLine(tracker == null ? null : tracker.debugSnapshot()));
        if (tracker != null && tracker.lobby() != null) {
            var lobby = tracker.lobby();
            d.dim("Lobby age", Math.max(0, System.currentTimeMillis() - lobby.firstSeenMillis()) + " ms");
            d.dim("Crystal states", lobby.crystals().toString());
            for (var sighting : lobby.sightings()) {
                d.dim("Structure evidence", DebugSignals.structureEvidenceLine(sighting));
            }
        }
        Draft compassDraft = draft(DebugReportIds.WISHING_COMPASS, null, Category.SERVER_CONTEXT);
        var compass = services == null ? null : services.crystalHollowsCompass();
        if (compass == null) {
            compassDraft.dim("Controller", "not installed");
        } else {
            var solver = compass.solver();
            compassDraft.dim("Solver", "state=" + solver.state() + ", lastEvent=" + compass.lastEvent());
            compassDraft.dim("Solution", DebugSignals.compassSolutionLine(solver.lastResult().orElse(null)));
            for (var ray : solver.completedRays()) {
                compassDraft.dim("Captured ray", "zone=" + ray.zone() + ", use=" + ray.usePosition()
                        + ", origin=" + ray.origin() + ", direction=" + ray.direction()
                        + ", points=" + ray.pointCount() + ", lengthBlocks=" + ray.lengthBlocks());
            }
            compassDraft.dim("Retained target", DebugSignals.structureEvidenceLine(
                    tracker == null ? null : tracker.compassTargetSighting()));
            if (tracker != null) compassDraft.dim("Navigation", tracker.compassNavigationSnapshot().toString());
        }
        ready(d, compassDraft);
    }

    private void structureSharing() {
        Draft d = draft(DebugReportIds.STRUCTURE_SHARING, null, Category.SERVER_CONTEXT);
        var relay = StructureRelayController.debugSnapshot();
        d.value("Waypointer relay", relay.status().id(), DebugReportTones.socket(relay.status()));
        d.kv("Relay availability", "installed=" + relay.installed() + ", enabled="
                + relay.enabled() + ", lobby=" + relay.lobbyActive());
        d.kv("Relay connection", "connected=" + relay.connected() + ", connecting="
                + relay.connecting() + ", subscribed=" + relay.subscribed());
        d.kv("Relay auth", relay.authentication().id());
        d.kv("Relay retry", relay.backoffRemainingMillis() + " ms / " + relay.failures() + " failures");
        d.kv("Relay counters", "sent=" + relay.sentCacheCount() + ", window="
                + relay.publicationWindowCount() + ", generation=" + relay.generation());
        d.kv("Relay inbound queue", queueCount(relay.inboundQueueCount()));

        var skyblocker = SkyblockerStructureController.debugSnapshot();
        d.value("Skyblocker", skyblocker.status().id(), DebugReportTones.socket(skyblocker.status()));
        d.kv("Skyblocker flags", "installed=" + skyblocker.installed() + ", enabled="
                + skyblocker.enabled() + ", lobby=" + skyblocker.lobbyActive());
        d.kv("Skyblocker connection", "connected=" + skyblocker.connected() + ", connecting="
                + skyblocker.connecting() + ", subscribed=" + skyblocker.subscribed());
        d.value("Skyblocker auth", skyblocker.denied() ? "Denied" : skyblocker.authentication().id(),
                skyblocker.denied() ? Tone.BAD : DebugReportTones.authentication(skyblocker.authentication()));
        d.kv("Skyblocker retry", skyblocker.backoffRemainingMillis() + " ms / " + skyblocker.failures() + " failures");
        d.kv("Skyblocker counters", "published=" + skyblocker.publishedCount() + ", received="
                + skyblocker.receivedCount() + ", generation=" + skyblocker.generation());
        d.kv("Skyblocker queue", queueCount(skyblocker.inboundQueueCount()));
        d.value("Skyblocker last failure", skyblocker.lastFailureCause()
                        + " / " + skyblocker.lastFailureStage() + " / status " + skyblocker.lastFailureStatus(),
                skyblocker.lastFailureCause() == SkyblockerAuthentication.FailureCause.NONE ? Tone.DIM : Tone.BAD);
        ready(d);
    }

    private static String queueCount(int count) {
        return count < 0 ? "Unavailable" : String.valueOf(count);
    }

    private void publishingIdentity() {
        String account = client.getUser().getName();
        DebugSignals.CatalogFailure catalogFailure = DebugSignals.catalogFailure();
        // Reading the identity files and checking their keys is disk and signature work: second phase.
        later(DebugReportIds.PUBLISHING_IDENTITY, Category.SERVER_CONTEXT, () -> {
            Draft d = draft(DebugReportIds.PUBLISHING_IDENTITY, subtitle("local_inspection"),
                    Category.SERVER_CONTEXT);
            d.kv(Keys.MINECRAFT_ACCOUNT, account);
            d.value("Last catalog failure", catalogFailure == null ? "None" : catalogFailure.toString(),
                    catalogFailure == null ? Tone.GOOD : Tone.BAD);
            var diagnostics = PublisherIdentityStore.inspectDefaultLocation();
            publisherIdentity(d, "Active", diagnostics.profile());
            publisherIdentity(d, "Shared", diagnostics.shared());
            DebugReportTones.Labelled comparison = DebugReportTones.identityComparison(diagnostics.comparison());
            d.value("Profile / shared", comparison.label(), comparison.tone());
            return List.of(d.build());
        });
    }

    private static void publisherIdentity(Draft d, String label, PublisherIdentityStore.IdentityStatus identity) {
        boolean valid = identity.publisherId() != null;
        d.value(label + " signing key", switch (identity.state()) {
            case VERIFIED -> "Valid";
            case NOT_CONFIGURED -> "not configured";
            case MISSING -> "missing";
            case UNREADABLE -> "unreadable or invalid";
        }, valid ? Tone.GOOD : DebugReportTones.identityState(identity.state()));
        d.kv(label + " " + Keys.PUBLISHER_ID, shortPublisherId(identity.publisherId()));
        d.kv(label + " " + Keys.PUBLISHER_NAME, identity.publisherName() == null ? "(none)" : identity.publisherName());
        if (!valid) return;
        MinecraftLink link = identity.minecraftLink();
        boolean expired = link != null && link.expiresWithin(Instant.now(), Duration.ZERO);
        d.value(label + " Minecraft link", link == null ? "Not linked"
                        : expired ? "Expired" : link.verified() ? "Linked" : "Linked (unverified)",
                link == null || expired ? Tone.WARN : Tone.GOOD);
        if (link == null) return;
        d.kv(label + " account " + Keys.PUBLISHER_ID, shortPublisherId(link.accountPublisherId()));
        d.kv(label + " account " + Keys.PUBLISHER_NAME, link.publisherName());
        d.kv(label + " linked " + Keys.MINECRAFT_ACCOUNT, link.minecraftName());
        d.kv(label + " linked " + Keys.MINECRAFT_UUID, link.minecraftUuid());
        d.kv(label + " link expires", link.expiresAt().toString());
    }

    static String shortPublisherId(String id) {
        return DebugReportIds.shortPublisherId(id);
    }

    private void serverTiming() {
        var timing = ServerTimingDiagnostics.estimator().snapshot(System.nanoTime());
        Draft d = draft(DebugReportIds.SERVER_TIMING, null, Category.SERVER_CONTEXT);
        d.value("Quality", switch (timing.quality()) {
            case UNAVAILABLE -> "Unavailable";
            case STALE -> "Stale";
            case FROZEN -> "Frozen";
            case WARMING_UP -> "Warming up";
            case UNCERTAIN -> "Uncertain";
            case PROVISIONAL -> "Provisional";
            case STABLE -> "Stable";
        }, DebugReportTones.timingQuality(timing.quality()));
        d.dim("Measurement", "Server-clock estimate");
        d.kv("Tick target", timingNumber(timing.targetTps(), " TPS") + (timing.frozen() ? " / frozen" : " / running"));
        timingWindow(d, "Observed TPS 10s", timing.shortWindow());
        timingWindow(d, "Observed TPS 60s", timing.mediumWindow());
        timingWindow(d, "Observed TPS 180s", timing.longWindow());
        d.kv("Robust trend 60s", timingNumber(timing.mediumWindow().trendTps(), " TPS"));
        d.kv("Packet age", timingNumber(timing.packetAgeSeconds(), " s"));
        d.kv("Max packet gap 60s", timingNumber(timing.longestPacketGapMillis(), " ms"));
        d.kv("Delivery jitter p95", timingNumber(timing.mediumWindow().deliveryJitterMillis(), " ms"));
        d.kv("Tab latency latest", timing.latestPing() < 0 ? "Unavailable" : timing.latestPing() + " ms");
        d.kv("Tab latency 60s", "median " + timingNumber(timing.medianPing(), " ms")
                + " / p95 " + timingNumber(timing.p95Ping(), " ms"));
        d.kv("Ping spread p95-p5", timingNumber(timing.pingJitter(), " ms"));
        d.kv("Tab latency age", timingNumber(timing.pingAgeSeconds(), " s"));
        d.value("Client stalls 60s", timing.clientStalls() + " / max "
                        + timingNumber(timing.longestClientStallMillis(), " ms"),
                timing.clientStalls() > 0 ? Tone.WARN : Tone.GOOD);
        d.kv("Clock resets", timing.discontinuities() + " / " + switch (timing.resetReason()) {
            case NOT_CONNECTED -> "not connected";
            case JOINED_SERVER -> "joined server";
            case DISCONNECTED -> "disconnected";
            case WORLD_CHANGED -> "world changed";
            case SERVER_RESPAWN -> "server respawn/world transfer";
            case CLOCK_DISCONTINUITY -> "server clock discontinuity or long observation gap";
        });
        ready(d);
    }

    private static void timingWindow(Draft d, String label, ServerTickEstimator.Window window) {
        d.kv(label, timingNumber(window.observedTps(), " TPS") + " / "
                + window.samples() + " samples / " + timingNumber(window.seconds(), " s"));
    }

    static String timingNumber(double value, String unit) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.2f%s", value, unit) : "Unavailable";
    }

    private void storageHealth() {
        Path configDirectory = FabricLoader.getInstance().getConfigDir().resolve(Waypointer.MOD_ID);
        Path publications = CatalogPublicationRegistry.defaultLocation().file();
        Storage storage = services == null ? null : services.storage();
        Storage.DebugSnapshot snapshot = storage == null ? null : storage.debugSnapshot();
        later(DebugReportIds.STORAGE_HEALTH, Category.CORE, () -> {
            Draft d = draft(DebugReportIds.STORAGE_HEALTH, null, Category.CORE);
            fileHealth(d, "Main config", configDirectory.resolve("config.json"));
            fileHealth(d, "Dungeon config", configDirectory.resolve("dungeon.json"));
            fileHealth(d, "Crystal Hollows", configDirectory.resolve("crystal_hollows.json"));
            fileHealth(d, "Publications", publications);
            if (snapshot == null) {
                d.warn("Storage", "Unavailable");
                return List.of(d.build());
            }
            d.kv("Route file", snapshot.fileName());
            d.flag("Exists", snapshot.exists());
            d.kv("Size", snapshot.sizeBytes() < 0L ? "unavailable" : formatBytes(snapshot.sizeBytes()));
            d.dim("Modified", snapshot.modifiedAtMillis() < 0L
                    ? "unavailable" : Instant.ofEpochMilli(snapshot.modifiedAtMillis()).toString());
            d.flag("Saver attached", snapshot.attached());
            d.flag("Writes blocked", snapshot.writesBlocked());
            d.flag("Snapshot ready", snapshot.snapshotReady());
            d.dim("Session I/O", snapshot.snapshotsCaptured() + " snapshots, " + snapshot.writesCompleted() + " writes");
            try (var files = Files.list(configDirectory)) {
                long quarantined = files
                        .filter(path -> path.getFileName().toString().startsWith("waypoints.json.invalid"))
                        .count();
                d.number("Invalid quarantines", String.valueOf(quarantined));
            } catch (Exception ignored) {
                d.warn("Invalid quarantines", "Unavailable");
            }
            return List.of(d.build());
        });
    }

    private static void fileHealth(Draft d, String label, Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                d.kv(label, "Missing");
                return;
            }
            d.kv(label, file.getFileName() + ", " + formatBytes(Files.size(file))
                    + ", modified " + formatAge(Files.getLastModifiedTime(file).toMillis()));
        } catch (Exception ignored) {
            d.warn(label, "Metadata unavailable");
        }
    }

    private void clientRuntime() {
        Draft d = draft(DebugReportIds.CLIENT_RUNTIME, subtitle("client_state"), Category.CORE);
        d.number("FPS", String.valueOf(client.getFps()));
        d.number("Waypointer frame cost", String.format(Locale.ROOT, "%.2f ms (recent average)",
                RenderCost.averageFrameMillis()));
        OverlayRenderer overlay = OverlayRenderer.activeOrNull();
        d.kv("Overlay", overlay == null ? "not installed"
                : overlay.effectiveCompositing() + ", " + overlay.lastDrawCalls() + " draw calls last frame");
        d.flag("Paused", client.isPaused());
        var screen = MinecraftCompat.screen(client);
        d.kv("Screen class", screen == null ? "(none)" : screen.getClass().getName());
        d.flag("Edit mode", services.repositionMode() != null && services.repositionMode().isEditModeEnabled());
        d.flag("Temporary focus", manager.tempWaypointFocusActive());
        d.number("JVM uptime", ManagementFactory.getRuntimeMXBean().getUptime() + " ms");
        var threads = ManagementFactory.getThreadMXBean();
        d.kv("JVM threads", threads.getThreadCount() + " current / " + threads.getPeakThreadCount() + " peak");
        for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            d.dim("GC " + collector.getName(), collector.getCollectionCount()
                    + " collections / " + collector.getCollectionTime() + " ms (session)");
        }
        ready(d);
    }

    private void hudCaching() {
        Draft d = draft(DebugReportIds.HUD_CACHING, null, Category.CORE);
        HudCaching.DebugSnapshot hud = HudCaching.debugSnapshot();
        d.kv("Detected", hud.detected() + (hud.abandoned() ? ", drawing on the HUD after an error" : ""));
        d.kv("HUD extraction", hudWindow(hud.extraction()));
        d.kv("GUI drawing", hudWindow(hud.drawing()));
        d.kv("Known clients and mods", hud.knownSources().isEmpty()
                ? "none found" : String.join(", ", hud.knownSources()));
        d.flag("Automatic switch", config.detectHudCaching());
        d.dim("Labels / tracers in world", config.inWorldLabels() + " / " + config.inWorldTracers());
        ready(d);
    }

    private static String hudWindow(HudCaching.Window window) {
        return window.measured() ? window.redraws() + " redraws in " + window.frames() + " frames"
                : "not measured yet";
    }

    private void language() {
        Draft d = draft(DebugReportIds.LANGUAGE, null, Category.SETTINGS_AND_CHANGES);
        String selected = client.getLanguageManager().getSelected();
        var locale = RemoteLocales.debugSnapshot(selected);
        d.kv("Selected language", selected);
        d.value("Trust manifest", locale.manifestValid() ? "valid" : "unavailable or invalid",
                locale.manifestValid() ? Tone.GOOD : Tone.WARN);
        d.flag("Remote enabled", locale.enabled());
        d.kv("Translation commit", locale.commit().isBlank() ? "(none)" : locale.commit());
        d.kv("Trusted languages", String.valueOf(locale.trustedLocales()));
        d.flag("Selected supported", locale.selectedSupported());
        d.flag("Overlay loaded", locale.overlayLoaded());
        d.flag("Reload applied", locale.reloadApplied());
        d.flag("Download pending", locale.downloading());
        d.number("Retry delay", locale.retryInMillis() + " ms");
        d.dim("Fallback", "Bundled English");
        ready(d);
    }

    private void routeActivation() {
        Draft d = draft(DebugReportIds.ROUTE_ACTIVATION, null, Category.ROUTES_AND_WAYPOINTS);
        for (String line : routeActivationLines(manager)) d.note(line);
        ready(d);
    }

    private void routeIds() {
        RouteIdDiagnostics.Report report = RouteIdDiagnostics.report(manager);
        Draft d = draft(DebugReportIds.ROUTE_IDS, report.problems().isEmpty()
                ? subtitle("no_problems") : subtitle("problems", report.problems().size()),
                Category.ROUTES_AND_WAYPOINTS);
        RouteIdDiagnostics.Summary summary = report.summary();
        d.kv("ID zone", summary.zoneId() == null
                ? "(none); IDs without a zone (@1) name nothing here"
                : summary.zoneId() + ", short name " + summary.shortName()
                        + (summary.sharedZone() == null ? "" : ", also finds " + summary.sharedZone() + " routes")
                        + "; @1 means " + summary.defaultId());
        d.kv("Command target", routeRef(summary.target())
                + (summary.target() == null ? "" : summary.targetPinned() ? " (pinned)" : " (automatic)"));
        d.kv("Saved routes", summary.savedRoutes() + ", with an ID: " + summary.routesWithId());
        d.flag("Shown in menus", config.showRouteIdsInMenus());
        for (RouteIdDiagnostics.ZoneIds zone : report.zones()) d.dim(zone.zoneId(), zoneIdsLine(zone));
        for (RouteIdDiagnostics.Problem problem : report.problems()) routeIdProblem(d, problem);
        ready(d);
    }

    private static String zoneIdsLine(RouteIdDiagnostics.ZoneIds zone) {
        StringBuilder line = new StringBuilder().append(zone.usedCount()).append(" in use");
        if (zone.usedCount() > 0) {
            line.append(" (").append(String.join(" ", zone.usedIds()));
            int hidden = zone.usedCount() - zone.usedIds().size();
            if (hidden > 0) line.append(" +").append(hidden);
            line.append(')');
        }
        return line.append(", next ").append(zone.nextId()).append(", retired ").append(zone.retired()).toString();
    }

    private static void routeIdProblem(Draft d, RouteIdDiagnostics.Problem problem) {
        switch (problem.kind()) {
            case NO_ID -> d.warn("No ID", "route " + problem.route().shortInternalId() + " in " + problem.zoneId()
                    + ", " + switch (problem.reason()) {
                        case NOT_NUMBERED -> "not numbered yet";
                        case NUMBER_FROM_PREVIOUS_ZONE -> "number " + problem.number() + " belongs to its previous zone";
                        case ZONE_NOT_TYPABLE -> "its zone ID cannot be typed in an ID";
                    });
            case DUPLICATE -> d.warn("Duplicate " + problem.routeId(), "routes " + problem.other().shortInternalId()
                    + " and " + problem.route().shortInternalId());
            case UNREACHABLE -> d.warn("Unreachable " + problem.routeId(), "typing it finds "
                    + (problem.other() == null ? "nothing" : routeRef(problem.other())));
        }
    }

    private static String routeRef(RouteIdDiagnostics.RouteRef route) {
        if (route == null) return "(none)";
        if (route.routeId() != null) return route.routeId();
        return route.temporary() ? "temporary waypoints" : "route " + route.shortInternalId() + " (no ID)";
    }

    private void importFailures() {
        List<ImportFailures.Recent> failures = ImportFailures.recent();
        Draft d = draft(DebugReportIds.IMPORT_FAILURES, subtitle("this_session", failures.size()),
                Category.RECENT_LOGS_AND_ACTIVITY);
        if (failures.isEmpty()) d.dim("Imports", "No failed imports this session.");
        for (ImportFailures.Recent failure : failures) {
            d.warn(Instant.ofEpochMilli(failure.atMillis()).toString(),
                    failure.origin() + ", " + failure.kind().name().toLowerCase(Locale.ROOT)
                            + ", " + failure.length() + " chars, starts " + failure.prefix());
            d.dim("Decoder detail", failure.detail());
        }
        ready(d);
    }

    private void catalogFailures() {
        List<CatalogFailures.Recent> failures = CatalogFailures.recent();
        Draft d = draft(DebugReportIds.CATALOG_FAILURES, subtitle("this_session", failures.size()),
                Category.RECENT_LOGS_AND_ACTIVITY);
        if (failures.isEmpty()) d.dim("Community routes", "No failures this session.");
        for (CatalogFailures.Recent failure : failures) {
            d.warn(Instant.ofEpochMilli(failure.atMillis()).toString(),
                    failure.action() + " " + DebugReport.oneLine(failure.subject())
                            + (failure.count() > 1 ? ", " + failure.count() + " times" : ""));
            d.dim("Cause", failure.detail());
        }
        ready(d);
    }

    /**
     * Why routes are not showing, as one tally per reason. A route in another zone is inactive by
     * design, so listing each one buried the report; the counts say how many there are of each.
     */
    static String inactiveRouteSummary(ActiveGroupManager manager) {
        Map<String, Integer> reasons = new LinkedHashMap<>();
        int inactive = 0;
        for (WaypointGroup group : manager.allGroups()) {
            List<String> why = manager.inactiveReasons(group);
            if (why.isEmpty()) continue;
            inactive++;
            for (String reason : why) reasons.merge(reason, 1, Integer::sum);
        }
        if (inactive == 0) return "Inactive routes: 0";
        StringBuilder out = new StringBuilder("Inactive routes: ").append(inactive).append(" (");
        boolean first = true;
        for (Map.Entry<String, Integer> reason : reasons.entrySet()) {
            if (!first) out.append(", ");
            out.append(reason.getKey()).append(": ").append(reason.getValue());
            first = false;
        }
        return out.append(')').toString();
    }

    private void savedRoutes() {
        List<SavedRoute> routes = savedRouteInventory(manager);
        Draft d = draft(DebugReportIds.SAVED_ROUTES, subtitle("saved", routes.size()), Category.ROUTES_AND_WAYPOINTS);
        if (routes.isEmpty()) d.dim("Routes", "No saved routes.");
        for (SavedRoute route : routes) d.dim(route.id(), route.detail());
        ready(d);
    }

    /** One saved route, identified by its route id and described without names. */
    record SavedRoute(String id, String detail) {}

    /** Every saved route in every zone, by ID and without names: what it is and how it is set up. */
    static List<SavedRoute> savedRouteInventory(ActiveGroupManager manager) {
        List<SavedRoute> out = new ArrayList<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (group.temp() || group.runtimeOnly()) continue;
            String id = RouteIds.routeId(group);
            int subs = 0;
            int disabled = 0;
            int named = 0;
            int styled = 0;
            for (int i = 0; i < group.size(); i++) {
                if (group.isSubwaypoint(i)) subs++;
                if (group.isWaypointDisabled(i)) disabled++;
                if (group.get(i).hasName()) named++;
                if (!group.get(i).styleOverride().isEmpty()) styled++;
            }
            StringBuilder detail = new StringBuilder()
                    .append(group.routeKind().name().toLowerCase(Locale.ROOT))
                    .append(' ').append(group.loadMode().name().toLowerCase(Locale.ROOT))
                    .append(group.enabled() ? ", shown" : ", hidden")
                    .append(", waypoints=").append(group.size() - subs)
                    .append(" sub=").append(subs)
                    .append(" disabled=").append(disabled)
                    .append(" named=").append(named)
                    .append(" styled=").append(styled)
                    .append(", radius=").append(group.defaultRadius())
                    .append('/').append(group.radiusSource().name().toLowerCase(Locale.ROOT));
            if (manager.folderForGroup(group.id()) != null) detail.append(", in a folder");
            if (group.catalogProvenance() != null) {
                detail.append(", catalog v").append(group.catalogProvenance().routeVersion());
            }
            if (CrystalHollowsStructureRoutes.isStructureRoute(group)) detail.append(", structure-relative");
            out.add(new SavedRoute(id == null ? "(no ID) " + group.zoneId() : id, detail.toString()));
        }
        return out;
    }

    static List<String> routeActivationLines(ActiveGroupManager manager) {
        var active = manager.activeGroups();
        String zone = manager.currentZone() == null ? null : manager.currentZone().id();
        long inZone = manager.allGroups().stream().filter(group -> group.zoneId().equals(zone)).count();
        long enabledInZone = manager.allGroups().stream()
                .filter(group -> group.zoneId().equals(zone) && group.enabled()).count();
        long runtime = manager.allGroups().stream().filter(WaypointGroup::runtimeOnly).count();
        long catalog = manager.allGroups().stream().filter(group -> group.catalogProvenance() != null).count();
        return List.of("All waypoints toggled off: " + manager.waypointsHidden(),
                "Current-zone routes: " + inZone + " total, " + enabledInZone + " enabled, "
                        + active.size() + " active (includes previews)",
                "Completed dungeon routes in zone: " + manager.completedDungeonRoomGroupsInCurrentZone().size(),
                "Library sources: " + runtime + " runtime-only, " + catalog + " catalog-linked",
                inactiveRouteSummary(manager),
                "Folders: " + manager.folders().size(),
                "Temporary focus: " + manager.tempWaypointFocusActive());
    }

    private void settings() {
        DungeonConfig dungeonConfig = services == null ? null : services.dungeonConfig();
        Draft d = draft(DebugReportIds.SETTINGS, subtitle("catalog_entries", SettingsCatalog.allSettings().size()),
                Category.SETTINGS_AND_CHANGES);
        for (SettingsCatalog.Category category : SettingsCatalog.categories()) {
            d.note("[" + category.id() + "]");
            for (SettingsCatalog.Group group : category.groups()) {
                for (Setting setting : group.settings()) {
                    if (setting.store() == Setting.Store.NONE) continue;
                    if (setting.store() == Setting.Store.DUNGEON && dungeonConfig == null) {
                        d.warn(setting.id(), "Unavailable");
                        continue;
                    }
                    d.kv(setting.id(), setting.formatValue(setting.displayed(config, dungeonConfig)));
                }
            }
        }
        d.note("[Internal troubleshooting state]");
        d.number("configSchemaVersion", String.valueOf(config.configSchemaVersion()));
        d.kv("painterPalette", formatPalette(config.waypointPainterPalette()));
        d.kv("painterDefault", config.waypointPainterDefaultPaint() == null
                ? "(none)" : "configured (hash " + config.waypointPainterDefaultPaint().hashCode() + ")");
        if (dungeonConfig != null) {
            d.flag("debugLogRoomChanges", dungeonConfig.debugLogRoomChanges());
            d.kv("defaultDirection", dungeonConfig.defaultDirection());
        }
        ready(d);
    }

    private void activeRoutes() {
        List<WaypointGroup> activeGroups = manager.activeGroups();
        Player player = client.player;
        List<List<Row>> prefixes = new ArrayList<>(activeGroups.size());
        List<WaypointGroup> snapshots = new ArrayList<>(activeGroups.size());
        for (int groupIndex = 0; groupIndex < activeGroups.size(); groupIndex++) {
            WaypointGroup group = activeGroups.get(groupIndex);
            Draft rows = draft(DebugReportIds.ACTIVE_ROUTES, null, Category.ROUTES_AND_WAYPOINTS);
            rows.note("Route " + (groupIndex + 1) + " of " + activeGroups.size());
            rows.kv(Keys.NAME, group.name().isBlank() ? "(unnamed)" : group.name());
            WaypointGroup stored = DungeonRoomRouteLibrary.durableEditTarget(manager, group);
            String routeId = RouteIds.routeId(stored);
            rows.kv(Keys.ROUTE_ID, routeId == null ? "(none)"
                    : stored == group ? routeId : routeId + " (of the saved route this one mirrors)");
            rows.dim(Keys.INTERNAL_ID, group.id());
            rows.kv(Keys.ZONE, group.zoneId());
            rows.kv("Route kind", group.routeKind().name());
            RouteFolder folder = stored == null ? null : manager.folderForGroup(stored.id());
            rows.dim("Folder", folder == null ? "(none)" : "yes");
            if (group.catalogProvenance() != null) {
                rows.dim("Catalog", "route " + DebugReport.oneLine(group.catalogProvenance().routeId())
                        + " v" + group.catalogProvenance().routeVersion());
            }
            rows.kv("Source", routeSource(group));
            rows.dim("Coordinates", routeCoordinateSpace(group));
            rows.kv("State", "enabled=" + group.enabled()
                    + ", mode=" + group.loadMode()
                    + ", temp=" + group.temp()
                    + ", runtimeOnly=" + group.runtimeOnly());
            rows.kv("Progress", "currentIndex=" + group.currentIndex()
                    + ", currentMain=" + group.currentMainIndex()
                    + ", mainOrdinal=" + group.currentMainOrdinal() + "/" + group.mainWaypointCount()
                    + ", complete=" + group.isComplete());
            rows.kv("Route behavior", "skipAhead=" + group.skipAheadEnabled()
                    + ", defaultRadius=" + group.defaultRadius()
                    + ", activeSubParent=" + group.activeSubwaypointParentIndex());
            rows.kv("Navigation state", "focusedVisibleIndex=" + group.focusedVisibleIndex()
                    + ", proximitySuppressedIndex=" + group.proximitySuppressedIndex()
                    + ", standSkipHoldIndex=" + group.standSkipHoldIndex());
            int current = group.currentIndex();
            if (current >= 0 && current < group.size()) {
                rows.dim("Current " + group.displayIndexLabel(current), waypointLine(group, current, player));
            }
            prefixes.add(rows.rows);
            snapshots.add(group.exportSnapshot());
        }
        Component activeSubtitle = subtitle("active", activeGroups.size());
        later(DebugReportIds.ACTIVE_ROUTES, Category.ROUTES_AND_WAYPOINTS, () -> {
            Draft d = draft(DebugReportIds.ACTIVE_ROUTES, activeSubtitle, Category.ROUTES_AND_WAYPOINTS);
            if (snapshots.isEmpty()) d.dim("Routes", "No routes are active in the current zone.");
            for (int i = 0; i < snapshots.size(); i++) {
                prefixes.get(i).forEach(d::add);
                d.add(routeCode(snapshots.get(i)));
            }
            return List.of(d.build());
        });
    }

    private static Row routeCode(WaypointGroup group) {
        try {
            return new Row.Code(Keys.ROUTE_CODE, WaypointCodec.encode(List.of(group)));
        } catch (RuntimeException failure) {
            return new Row.Value(Keys.ROUTE_CODE, "unavailable: " + failure.getMessage(), Tone.WARN);
        }
    }

    private static String waypointLine(WaypointGroup group, int i, Player player) {
        Waypoint waypoint = group.get(i);
        StringBuilder value = new StringBuilder();
        value.append("block=(").append(waypoint.x()).append(',').append(waypoint.y())
                .append(',').append(waypoint.z()).append(')');
        value.append(String.format(Locale.ROOT, " world=(%.3f,%.3f,%.3f)",
                waypoint.centerX(), waypoint.centerY(), waypoint.centerZ()));
        if (waypoint.hasName()) value.append(" name=\"").append(DebugReport.oneLine(waypoint.name())).append('"');
        value.append(String.format(Locale.ROOT, " color=#%06X flags=0x%X",
                waypoint.color() & 0xFFFFFF, waypoint.flags()));
        value.append(" disabled=").append(waypoint.isDisabled())
                .append(" staticReached=").append(group.isStaticWaypointReached(i));
        double radius = waypoint.customRadius() > 0.0 ? waypoint.customRadius() : group.defaultRadius();
        value.append(" radius=").append(radius);
        if (waypoint.isTemp()) {
            value.append(" temp=").append(waypoint.tempMode())
                    .append(" expiresAt=").append(waypoint.expiresAtMillis());
        }
        if (player != null) {
            double dx = waypoint.centerX() - player.getX();
            double dy = waypoint.centerY() - player.getY();
            double dz = waypoint.centerZ() - player.getZ();
            value.append(String.format(Locale.ROOT, " distance=%.2f", Math.sqrt(dx * dx + dy * dy + dz * dz)));
        }
        return value.toString();
    }

    private void tracerSettings() {
        Draft d = draft(DebugReportIds.TRACER_SETTINGS, null, Category.SETTINGS_AND_CHANGES);
        d.onOff("Tracer", config.showTracer());
        d.number("Tracer opacity", String.valueOf(config.tracerOpacity()));
        d.number("Tracer thickness", config.tracerThickness() + " px");
        d.flag("Inherits color", config.matchTracerToWaypointColor());
        d.flag("Hide static tracer", config.hideTracerOnStaticRoutes());
        d.flag("Hide near player", config.hideWaypointsNearPlayer());
        d.number("Near-player radius", config.hideWaypointsNearRadius() + " blocks");
        d.flag("Iris HUD fallback", config.irisShaderHudFallback());
        d.flag("Dungeon entry path to first waypoint", config.showDungeonEntryPathToFirstWaypoint());
        d.flag("Continue dungeon path after first", config.showDungeonEntryPathToFollowingWaypoints());
        ready(d);
    }

    private void keybinds() {
        WaypointerKeybinds keybinds = services == null ? null : services.keybinds();
        Draft d = draft(DebugReportIds.KEYBINDS, keybinds == null ? subtitle("unavailable") : subtitle("live_bindings"),
                Category.SETTINGS_AND_CHANGES);
        if (keybinds == null) {
            d.warn("Bindings", "Unavailable");
            ready(d);
            return;
        }
        for (WaypointerKeybinds.DebugBinding binding : keybinds.debugSnapshot()) {
            if (binding.conflicts().isEmpty()) {
                d.dim(binding.translationKey(), binding.boundKey());
            } else {
                d.warn(binding.translationKey(), binding.boundKey()
                        + ", conflicts with " + String.join(", ", binding.conflicts()));
            }
        }
        ready(d);
    }

    private void renderDiagnostics() {
        RenderDiagnostics.Snapshot snapshot = RenderDiagnostics.snapshot();
        RenderDiagnostics.TracerSettings tracer = snapshot.tracer();
        RenderDiagnostics.DungeonPathSettings pathSettings = snapshot.dungeonPath();

        Draft live = draft(DebugReportIds.LIVE_TRACER, snapshot.updatedAtEpochMillis() <= 0L
                        ? subtitle("not_captured") : Component.literal(formatAge(snapshot.updatedAtEpochMillis())),
                Category.SETTINGS_AND_CHANGES);
        live.flag("Tracer enabled", tracer.enabled());
        live.number("Opacity / thickness", tracer.opacity() + " / " + tracer.thickness() + " px");
        live.flag("Inherits color", tracer.inheritsWaypointColor());
        live.kv("Hide near player", tracer.hideNearPlayer() + " (radius " + tracer.hideNearPlayerRadius() + ")");
        live.flag("Hide static tracer", tracer.hideOnStaticRoutes());
        live.flag("Iris HUD configured", tracer.irisHudFallbackConfigured());
        live.flag("Iris HUD active", tracer.irisHudFallbackActive());
        live.flag("Entry path to first", pathSettings.entryPathToFirstWaypoint());
        live.flag("Continue after first", pathSettings.continueAfterFirstWaypoint());

        Draft paths = draft(DebugReportIds.DUNGEON_PATHS, subtitle("groups", snapshot.groups().size()),
                Category.ROUTES_AND_WAYPOINTS);
        if (snapshot.groups().isEmpty()) {
            paths.dim("Groups", "No active DungeonRoomData route groups were rendered.");
        }
        for (int i = 0; i < snapshot.groups().size(); i++) {
            RenderDiagnostics.GroupSnapshot group = snapshot.groups().get(i);
            paths.note("Dungeon group " + (i + 1) + " of " + snapshot.groups().size());
            paths.kv(Keys.GROUP, group.groupName().isBlank() ? "(unnamed)" : group.groupName());
            paths.dim(Keys.GROUP_ID_ZONE, DebugReport.oneLine(group.groupId()) + " / " + DebugReport.oneLine(group.zoneId()));
            paths.kv("Load / index", group.loadMode() + " / " + group.currentIndex());
            RenderDiagnostics.TargetSnapshot target = group.currentTarget();
            if (target == null) {
                paths.warn("Current target", "(none)");
            } else {
                paths.number("Target block", target.blockX() + ", " + target.blockY() + ", " + target.blockZ());
                paths.number("Target world", String.format(Locale.ROOT, "%.3f, %.3f, %.3f",
                        target.worldX(), target.worldY(), target.worldZ()));
                paths.dim(Keys.TARGET_NAME, target.name().isBlank() ? "(unnamed)" : target.name());
            }
            paths.flag("Entry-path eligible", group.entryPathEligible());
            paths.flag("Straight suppressed", group.straightTracerSuppressed());
            paths.flag("Straight submitted", group.straightTracerSubmitted());
            paths.flag("Path submitted", group.dungeonPathSubmitted());
            RenderDiagnostics.PathSnapshot path = group.path();
            paths.kv("Path cache", path.cacheStatus() + ", age "
                    + String.format(Locale.ROOT, "%.2f ms", path.cacheAgeMillis()));
            paths.kv("Path result", path.result() + ", " + path.pointCount() + " points");
            paths.number("Compute time", String.format(Locale.ROOT, "%.3f ms", path.computeTimeMillis()));
            paths.dim("Raw start / goal", blockPosition(path.rawStart()) + " -> " + blockPosition(path.rawGoal()));
            paths.dim("Resolved start / goal", blockPosition(path.resolvedStart())
                    + " -> " + blockPosition(path.resolvedGoal()));
            paths.kv("Expansions", path.expansions() + " / " + path.expansionLimit());
            paths.dim("Path reason", path.reason());
            paths.warn("Final outcome", group.finalOutcome());
        }
        ready(live, paths);
    }

    private static String blockPosition(RenderDiagnostics.BlockPosition position) {
        return position == null ? "(none)" : position.x() + "," + position.y() + "," + position.z();
    }

    private void settingsChanges() {
        List<ConfigChangeHistory.Entry> changes = ConfigChangeHistory.snapshot();
        Draft d = draft(DebugReportIds.SETTINGS_CHANGES, subtitle("this_session", changes.size()),
                Category.SETTINGS_AND_CHANGES);
        d.dim("Scope", "Settings UI changes in this game session only.");
        if (changes.isEmpty()) d.dim("History", "No settings changes recorded this session.");
        for (ConfigChangeHistory.Entry change : changes) {
            String value = change.kind().equals("bulk")
                    ? change.subject()
                    : change.subject() + ": " + change.before() + " -> " + change.after();
            d.dim(formatAge(change.capturedAtMillis()), value);
        }
        ready(d);
    }

    private void recentActivity() {
        List<DebugEventLog.Entry> events = DebugEventLog.snapshot();
        Draft activity = draft(DebugReportIds.UI_ACTIVITY, subtitle("events", events.size()),
                Category.RECENT_LOGS_AND_ACTIVITY);
        if (events.isEmpty()) activity.dim("Activity", "No recent Waypointer UI/input events recorded.");
        for (DebugEventLog.Entry event : events) activity.dim(Keys.EVENT, event.plainText());
        DebugReport.Section activitySection = activity.build();
        later(DebugReportIds.UI_ACTIVITY, Category.RECENT_LOGS_AND_ACTIVITY, () -> {
            List<String> logs = DebugLogTail.capture(LOG_TAIL_LINES);
            Draft d = draft(DebugReportIds.LOG_LINES, subtitle("lines", logs.size()), Category.RECENT_LOGS_AND_ACTIVITY);
            if (logs.isEmpty()) d.dim("latest.log", "No recent relevant lines found or log unavailable.");
            for (String line : logs) d.dim(Keys.LOG, line);
            return List.of(activitySection, d.build());
        });
    }

    private void dungeon() {
        DebugSignals.DungeonDebugSnapshot snapshot = DebugSignals.dungeonDebugSnapshot(
                services == null ? null : services.dungeonTracker());
        DungeonStateTracker.DebugSnapshot tracker = snapshot == null ? null : snapshot.tracker;
        Draft overview = draft(DebugReportIds.DUNGEON_OVERVIEW,
                tracker == null ? subtitle("not_installed") : Component.literal(tracker.roomName),
                Category.SERVER_CONTEXT);
        overview.dim("Config", DebugSignals.dungeonConfigLine(config,
                services == null ? null : services.dungeonConfig()));
        overview.dim("Zone source", "Scoreboard sidebar");
        if (tracker == null) {
            overview.warn("Tracker", "Dungeon tracker is not installed.");
        } else {
            overview.flag("In dungeon", tracker.inDungeon);
            overview.kv("Room", tracker.roomPresent ? tracker.roomName : "(none)");
            overview.kv("Room id", tracker.roomId);
            overview.kv("Confidence", DebugSignals.detectionConfidenceLabel(tracker.confidence));
            overview.kv("Type/shape", tracker.roomType + " / " + tracker.roomShape);
            overview.kv("Direction", tracker.roomDirection
                    + " effective=" + tracker.effectiveDirection + " override=" + tracker.directionOverride);
            overview.number("Corner", tracker.physicalCornerX + ", " + tracker.physicalCornerZ);
            overview.kv("Segments", formatSegments(tracker.roomSegments));
        }

        Draft detection = draft(DebugReportIds.ROOM_DETECTION,
                tracker == null ? subtitle("unavailable") : Component.literal(tracker.lastScanStage),
                Category.SERVER_CONTEXT);
        if (tracker == null) {
            detection.warn("Unavailable", "No tracker snapshot is available.");
        } else {
            detection.kv("Last scan", tracker.lastScanStage + " -> " + tracker.lastScanResult);
            detection.dim("Scan age", formatAge(tracker.lastScanAtMillis));
            detection.number("Scan time", formatNanos(tracker.lastScanDurationNanos));
            detection.kv("Player segment", formatSegment(tracker.lastPlayerSegment));
            detection.kv("Core signature", formatCoreSignature(tracker.lastPlayerSegmentSignature));
            detection.kv("Matched room", tracker.lastMatchedRoomName + " (" + tracker.lastMatchedRoomId + ")");
            detection.number("Matched pieces", String.valueOf(tracker.lastMatchedComponentCount));
            detection.number("Room cache", tracker.knownRoomCacheSize + " segment entries");
            detection.number("Core cache", tracker.coreSignatureCacheSize + " segment signatures");
            detection.dim(Keys.SCOREBOARD_TEXT, DebugSignals.scoreboardLine());
            detection.dim(Keys.TAB_TEXT, DebugSignals.tabListLine());
        }

        DungeonRoomZoneBridge.DebugSnapshot bridge = snapshot == null ? null : snapshot.bridge;
        Draft bridgeDraft = draft(DebugReportIds.ZONE_BRIDGE,
                bridge == null ? subtitle("unavailable") : Component.literal(bridge.lastAction()),
                Category.SERVER_CONTEXT);
        if (bridge == null) {
            bridgeDraft.warn("Unavailable", "No bridge snapshot is available.");
        } else {
            bridgeDraft.flag("Installed", bridge.installed());
            bridgeDraft.kv(Keys.CURRENT_ZONE, bridge.locationZone());
            bridgeDraft.kv(Keys.DUNGEON_ROOM, bridge.dungeonRoom());
            bridgeDraft.kv("Action", bridge.lastAction());
            bridgeDraft.dim("Reason", bridge.lastReason());
        }
        ready(overview, detection, bridgeDraft);
    }

    private void performance() {
        Player player = client.player;
        PerformanceStats stats = player == null
                ? PerformanceStats.capture(manager, config)
                : PerformanceStats.capture(manager, config, player.getX(), player.getY(), player.getZ());

        Draft snapshot = draft(DebugReportIds.PERFORMANCE, null, Category.CORE);
        snapshot.kv("Captured", stats.capturedAt().toString());
        snapshot.dim("Meaning", "counts before camera/distance culling unless noted");

        Draft library = draft(DebugReportIds.ROUTE_LIBRARY, subtitle("points", stats.totalWaypoints()),
                Category.ROUTES_AND_WAYPOINTS);
        library.kv("Groups", stats.totalGroups() + " total, " + stats.enabledGroups() + " enabled, "
                + stats.tempGroups() + " temp");
        library.kv("Zones", stats.knownZoneCount() + " known");
        library.kv("Waypoints", stats.totalWaypoints() + " total, " + stats.tempWaypoints() + " temp");
        library.kv("Load modes", stats.staticGroups() + " static groups, " + stats.sequenceGroups() + " sequence groups");
        library.kv(Keys.LARGEST_GROUP, groupSummary(stats.largestGroup()));

        Draft zone = draft(DebugReportIds.ACTIVE_ZONE, subtitle("groups", stats.activeGroups()),
                Category.ROUTES_AND_WAYPOINTS);
        zone.number("Active points", stats.activeWaypoints() + " total");
        zone.number("Static points", String.valueOf(stats.activeStaticWaypoints()));
        zone.number("Sequence points", String.valueOf(stats.activeSequenceWaypoints()));
        zone.number("Renderable", stats.activeVisibleWaypoints() + " waypoint slots");
        zone.number("Label candidates", stats.activeLabelCandidates() + " before budget");
        zone.kv(Keys.LARGEST_ACTIVE, groupSummary(stats.largestActiveGroup()));

        Draft render = draft(DebugReportIds.RENDER_ESTIMATE, null, Category.SETTINGS_AND_CHANGES);
        render.kv("Box style", config.boxStyle().name());
        render.kv("Beacon mode", config.beaconBeamMode().name());
        render.number("Line vertices", String.valueOf(stats.estimatedLineBoxVertices()));
        render.number("Fill vertices", String.valueOf(stats.estimatedFillBoxVertices()));
        render.number("Beam vertices", String.valueOf(stats.estimatedBeamVertices()));
        render.number("Label budget", config.maxWaypointLabels() == 0
                ? "unlimited" : String.valueOf(config.maxWaypointLabels()));
        render.number("Static distance", config.maxStaticWaypointRenderDistance() <= 0.0
                ? "unlimited" : String.format(Locale.ROOT, "%.1f blocks", config.maxStaticWaypointRenderDistance()));

        Draft tick = draft(DebugReportIds.TICK_ESTIMATE, null, Category.SETTINGS_AND_CHANGES);
        tick.number("Proximity visits", stats.estimatedProximityIndexVisitsPerTick() + " nearby candidates/tick");
        tick.value("Skip-ahead", config.skipAheadMechanicEnabled() ? "enabled" : "disabled",
                config.skipAheadMechanicEnabled() ? Tone.ON : Tone.OFF);
        tick.value("Static reached hide", config.hideReachedStaticWaypointsUntilCycleComplete() ? "enabled" : "disabled",
                config.hideReachedStaticWaypointsUntilCycleComplete() ? Tone.ON : Tone.OFF);

        Draft toggles = draft(DebugReportIds.CONFIG_TOGGLES, null, Category.SETTINGS_AND_CHANGES);
        toggles.onOff("Names", config.showWaypointNames());
        toggles.onOff("Distances", config.showWaypointDistances());
        toggles.onOff("Backdrop", config.showLabelBackdrop());
        toggles.onOff("Tracer", config.showTracer());
        toggles.onOff("Hide static tracer", config.hideTracerOnStaticRoutes());

        Draft groups = draft(DebugReportIds.ACTIVE_GROUPS, Component.literal(String.valueOf(stats.activeGroupStats().size())),
                Category.ROUTES_AND_WAYPOINTS);
        if (stats.activeGroupStats().isEmpty()) groups.dim("None", "No active groups in the current zone.");
        for (PerformanceStats.GroupStats group : stats.activeGroupStats()) {
            groups.kv(shortGroupName(group), group.waypoints() + " pts, "
                    + group.renderableWaypoints() + " renderable, "
                    + group.labelCandidates() + " labels, "
                    + group.proximityIndexVisitsPerTick() + " tick candidates, "
                    + group.loadMode().toLowerCase(Locale.ROOT));
        }
        ready(snapshot, library, zone, render, tick, toggles, groups);
    }

    private static String groupSummary(PerformanceStats.GroupStats group) {
        if (group == null) return "(none)";
        return DebugReport.oneLine(shortGroupName(group)) + ": " + group.waypoints()
                + " pts, " + group.loadMode().toLowerCase(Locale.ROOT);
    }

    private static String shortGroupName(PerformanceStats.GroupStats group) {
        String name = group.name() == null || group.name().isBlank() ? "(unnamed)" : group.name();
        if (name.length() <= 28) return name;
        return name.substring(0, 25) + "...";
    }

    // ---- clipboard codec ----

    private void clipboard() {
        String text;
        try {
            text = client.keyboardHandler.getClipboard();
        } catch (Throwable error) {
            readyClipboardFailure("Clipboard could not be read: " + error.getClass().getSimpleName());
            return;
        }
        if (text == null || text.isBlank()) {
            readyClipboardFailure("Clipboard is empty. Copy a " + WaypointCodec.MAGIC
                    + " export to inspect its codec payload here.");
            return;
        }
        String clipboard = text.trim();
        later(DebugReportIds.CODEC_CLIPBOARD, Category.ROUTES_AND_WAYPOINTS, () -> decodeClipboard(clipboard));
    }

    private void readyClipboardFailure(String message) {
        ready(clipboardFailure(message));
    }

    private static Draft clipboardFailure(String message) {
        Draft d = draft(DebugReportIds.CODEC_CLIPBOARD, subtitle("not_loaded"), Category.ROUTES_AND_WAYPOINTS);
        d.warn("Status", message);
        d.dim("Hint", "Copy a Waypointer export and hit Refresh.");
        return d;
    }

    private static List<DebugReport.Section> decodeClipboard(String text) {
        String payload = text;
        if (RouteLibraryCodec.isPayload(payload)) {
            try {
                payload = RouteLibraryCodec.unwrapNativePayload(payload);
            } catch (IllegalArgumentException failure) {
                return List.of(clipboardFailure("Decode failed: " + failure.getMessage()).build());
            }
        }
        if (!WaypointCodec.isCodecString(payload)) {
            return List.of(clipboardFailure("Clipboard does not start with " + WaypointCodec.MAGIC
                    + ". Copy a Waypointer export string to inspect codec details.").build());
        }
        try {
            return codecSections(WaypointCodec.debugDecode(payload));
        } catch (IllegalArgumentException failure) {
            return List.of(clipboardFailure("Decode failed: " + failure.getMessage()).build());
        }
    }

    private static List<DebugReport.Section> codecSections(DecodeDebug d) {
        List<DebugReport.Section> sections = new ArrayList<>();
        Draft pipeline = draft(DebugReportIds.CODEC_PIPELINE, null, Category.ROUTES_AND_WAYPOINTS);
        pipeline.number("Input", d.inputChars() + " chars");
        pipeline.dim("Prefix", d.magic());
        pipeline.number("Payload", d.payloadChars() + " chars");
        pipeline.dim("Encoding", d.textEncoding());
        pipeline.number("Compressed", d.compressedBytes() + " bytes");
        pipeline.number("Raw body", d.rawBodyBytes() + " bytes");
        pipeline.number("Density", String.format(Locale.ROOT, "%.2f chars / raw byte", d.charsPerRawByte()));
        pipeline.number("Decode time", formatNanos(d.decodeNanos()));
        sections.add(pipeline.build());

        Draft header = draft(DebugReportIds.CODEC_HEADER, Component.literal(shortByte(d.headerByte())),
                Category.ROUTES_AND_WAYPOINTS);
        header.value("Byte", DebugReport.byteWithBits(d.headerByte()), Tone.HEX);
        header.kv("Version", "v" + d.version() + " (bits 0..3)");
        if (d.version() == 9 || d.version() == 10) {
            int contentKind = (d.headerByte() >>> 4) & 0b111;
            String contentKindName = switch (contentKind) {
                case 0 -> "general route";
                case 1 -> "compact full route";
                case 2 -> "coordinate-only route";
                case 3 -> d.version() == 10 ? "configuration" : "config (reserved)";
                case 4 -> d.version() == 10 ? "dungeon route collection" : "dungeon route (reserved)";
                case 5 -> "coordinate route with metadata";
                case 6 -> d.version() == 10 ? "route/library pack" : "reserved";
                case 7 -> d.version() == 10 ? "extended object" : "reserved";
                default -> "reserved";
            };
            header.note("bits 4-6  content kind = " + contentKind + " (" + contentKindName + ")");
            header.add(new Row.Bit(4, "contentKind bit 0", (contentKind & 0b001) != 0));
            header.add(new Row.Bit(5, "contentKind bit 1", (contentKind & 0b010) != 0));
            header.add(new Row.Bit(6, "contentKind bit 2", (contentKind & 0b100) != 0));
            header.add(new Row.Bit(7, "hasLabel", d.hasLabel()));
        } else {
            header.add(new Row.Bit(4, "includesNames", d.includesNames()));
            header.add(new Row.Bit(5, "hasLabel", d.hasLabel()));
            header.add(new Row.Bit(6, "anonymous", d.coordinateOnly()));
            header.add(new Row.Bit(7, "reserved", d.headerBit7()));
        }
        if (d.hasLabel()) {
            header.value("Label", d.label().isEmpty() ? "(empty after sanitize)" : "\"" + d.label() + "\"", Tone.STRING);
        }
        sections.add(header.build());

        int poolSize = d.stringPool().size();
        Draft pool = draft(DebugReportIds.CODEC_POOL,
                subtitle(poolSize == 1 ? "entry" : "entries", poolSize), Category.ROUTES_AND_WAYPOINTS);
        for (int i = 0; i < poolSize; i++) pool.add(new Row.PoolEntry(i, d.stringPool().get(i)));
        sections.add(pool.build());

        for (DecodeDebug.GroupDebug gd : d.groups()) {
            Component title = Component.translatable(SECTION_KEY + DebugReportIds.CODEC_GROUP, gd.index());
            Draft group = new Draft(DebugReportIds.CODEC_GROUP, title, title,
                    Component.literal(gd.name().isEmpty() ? "(unnamed)" : gd.name()), Category.ROUTES_AND_WAYPOINTS);
            WaypointGroup decodedGroup = d.decodedGroups().get(gd.index());
            group.kv(Keys.ZONE, gd.zoneId().isEmpty() ? "(none)" : gd.zoneId());
            if (gd.groupFlagsByte() < 0) {
                group.kv("Group flags", "n/a (compact layout)");
                group.kv("Coordinate model", gd.coordMode());
            } else {
                group.value("Group flags", DebugReport.byteWithBits(gd.groupFlagsByte()), Tone.HEX);
                group.add(new Row.Bit(0, d.version() == 2 ? "enabled" : "bodyless",
                        d.version() == 2 ? gd.enabled() : (gd.groupFlagsByte() & 1) != 0));
                group.add(new Row.Bit(1, "gradientAuto", gd.gradientAuto()));
                group.add(new Row.Bit(2, "loadSequence", gd.loadSequence()));
                group.add(new Row.Bit(3, "customRadius", gd.customRadius()));
                group.note("bits 4-5  coord mode = " + gd.coordMode() + " (ord " + gd.coordModeOrdinal() + ")");
                if (d.version() >= 5) group.add(new Row.Bit(6, "coordMode bit 2", (gd.groupFlagsByte() & 0x40) != 0));
                if (d.version() == 9) group.add(new Row.Bit(7, "persistentMeta", (gd.groupFlagsByte() & 0x80) != 0));
            }
            group.kv("Gradient mode", decodedGroup.gradientMode().name());
            group.flag("Skip ahead", decodedGroup.skipAheadEnabled());
            group.value("Static color", String.format(Locale.ROOT, "#%06X", decodedGroup.staticColor() & 0xFFFFFF), Tone.HEX);
            group.value("Gradient colors", String.format(Locale.ROOT, "#%06X -> #%06X",
                    decodedGroup.gradientStartColor() & 0xFFFFFF, decodedGroup.gradientEndColor() & 0xFFFFFF), Tone.HEX);
            group.number("Default radius", String.valueOf(gd.defaultRadius()));
            group.number("Current index", String.valueOf(gd.currentIndex()));
            group.number("Point count", String.valueOf(gd.pointCount()));
            if (gd.coordBlockBytes() < 0) {
                group.number("Compact payload", gd.bodyBlockBytes() + " bytes");
            } else {
                group.number("Coord bytes", gd.coordBlockBytes() + " (" + gd.coordMode() + ")");
                group.number("Body bytes", String.valueOf(gd.bodyBlockBytes()));
            }
            if (!gd.waypoints().isEmpty()) {
                group.add(new Row.Blank());
                for (DecodeDebug.WaypointDebug wp : gd.waypoints()) group.add(new Row.Waypoint(wp));
            }
            sections.add(group.build());
        }
        return sections;
    }

    // ---- formatting ----

    private static String loadedModVersion(String id) {
        return FabricLoader.getInstance().getModContainer(id)
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("unknown");
    }

    private static String routeSource(WaypointGroup group) {
        if (group.temp()) return "temporary session route";
        if (group.runtimeOnly() && group.id().startsWith("dungeon:auto:")) return "generated dungeon runtime mirror";
        if (group.runtimeOnly()) return "runtime/API overlay";
        return "persisted user route";
    }

    private static String routeCoordinateSpace(WaypointGroup group) {
        if (group.runtimeOnly() && group.id().startsWith("dungeon:auto:")) return "transformed world coordinates";
        if (group.routeKind() == WaypointGroup.RouteKind.DUNGEON) return "stored dungeon room-local coordinates";
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            var pivot = CrystalHollowsStructureRoutes.pivotFor(group);
            return "relative to " + CrystalHollowsStructureRoutes.structureFor(group).id()
                    + (pivot == null ? ", structure not located in this lobby"
                    : ", located at " + pivot.x() + "," + pivot.y() + "," + pivot.z());
        }
        return "world coordinates";
    }

    private static String formatPalette(int[] colors) {
        if (colors == null || colors.length == 0) return "(empty)";
        StringBuilder value = new StringBuilder();
        for (int color : colors) {
            if (!value.isEmpty()) value.append(' ');
            value.append(String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF));
        }
        return value.toString();
    }

    private static String formatSegments(List<Long> segments) {
        if (segments == null || segments.isEmpty()) return "(none)";
        StringBuilder builder = new StringBuilder();
        for (Long segment : segments) {
            if (!builder.isEmpty()) builder.append(", ");
            builder.append(formatSegment(segment == null ? Long.MIN_VALUE : segment));
        }
        return builder.toString();
    }

    private static String formatSegment(long segment) {
        if (segment == Long.MIN_VALUE) return "(none)";
        return DungeonRoom.segmentX(segment) + "," + DungeonRoom.segmentZ(segment);
    }

    private static String formatCoreSignature(DungeonCoreSignature signature) {
        if (signature == null) return "(none)";
        return "hash=" + signature.hash() + ", topY=" + signature.topY() + ", samples=" + signature.sampleCount();
    }

    static String formatAge(long timestampMillis) {
        if (timestampMillis <= 0L) return "(never)";
        long ageMillis = Math.max(0L, System.currentTimeMillis() - timestampMillis);
        if (ageMillis < 1_000L) return ageMillis + " ms ago";
        return String.format(Locale.ROOT, "%.1f s ago", ageMillis / 1_000.0);
    }

    private static String shortByte(int byteValue) {
        return String.format(Locale.ROOT, "0x%02X", byteValue & 0xFF);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        double kib = bytes / 1024.0;
        if (kib < 1024.0) return String.format(Locale.ROOT, "%.1f KiB", kib);
        double mib = kib / 1024.0;
        if (mib < 1024.0) return String.format(Locale.ROOT, "%.1f MiB", mib);
        return String.format(Locale.ROOT, "%.2f GiB", mib / 1024.0);
    }

    static String formatNanos(long nanos) {
        if (nanos < 1_000) return nanos + " ns";
        if (nanos < 1_000_000) return String.format(Locale.ROOT, "%.1f us", nanos / 1_000.0);
        if (nanos < 1_000_000_000L) return String.format(Locale.ROOT, "%.2f ms", nanos / 1_000_000.0);
        return String.format(Locale.ROOT, "%.2f s", nanos / 1_000_000_000.0);
    }
}
