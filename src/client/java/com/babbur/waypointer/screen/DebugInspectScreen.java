package com.babbur.waypointer.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.crystal.SkyblockerAuthentication;
import com.babbur.waypointer.crystal.SkyblockerStructureController;
import com.babbur.waypointer.crystal.StructureRelayController;
import com.babbur.waypointer.debug.ServerTickEstimator;
import com.babbur.waypointer.debug.ServerTimingDiagnostics;
import com.babbur.waypointer.i18n.RemoteLocales;
import com.babbur.waypointer.input.WaypointRepositionMode;
import com.babbur.waypointer.location.LocationTracker;
import com.mojang.blaze3d.systems.RenderSystem;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.codec.DecodeDebug;
import com.babbur.waypointer.codec.RouteLibraryCodec;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.config.Storage;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.debug.ConfigChangeHistory;
import com.babbur.waypointer.debug.DebugEventLog;
import com.babbur.waypointer.debug.DebugLogTail;
import com.babbur.waypointer.debug.DebugReportClipboard;
import com.babbur.waypointer.debug.DebugReportExport;
import com.babbur.waypointer.debug.DebugReportAnonymizer;
import com.babbur.waypointer.debug.DebugSignals;
import com.babbur.waypointer.debug.PerformanceStats;
import com.babbur.waypointer.debug.RouteIdDiagnostics;
import com.babbur.waypointer.debug.ZlibDiagnostics;
import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.codec.ImportFailures;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRoutes;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.input.WaypointerKeybinds;
import com.babbur.waypointer.render.HudCaching;
import com.babbur.waypointer.render.RenderCost;
import com.babbur.waypointer.render.RenderDiagnostics;
import com.babbur.waypointer.render.gpu.OverlayRenderer;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.babbur.waypointer.screen.settings.Setting;
import com.babbur.waypointer.dungeon.DungeonCoreSignature;
import com.babbur.waypointer.dungeon.DungeonRoom;
import com.babbur.waypointer.dungeon.DungeonRoomZoneBridge;
import com.babbur.waypointer.dungeon.DungeonStateTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.world.entity.player.Player;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.babbur.waypointer.screen.GuiTokens.ACCENT;
import static com.babbur.waypointer.screen.GuiTokens.BORDER;
import static com.babbur.waypointer.screen.GuiTokens.FOOTER_H;
import static com.babbur.waypointer.screen.GuiTokens.GAP;
import static com.babbur.waypointer.screen.GuiTokens.GAP_SECTION;
import static com.babbur.waypointer.screen.GuiTokens.GAP_TIGHT;
import static com.babbur.waypointer.screen.GuiTokens.HOVER;
import static com.babbur.waypointer.screen.GuiTokens.PAD_OUTER;
import static com.babbur.waypointer.screen.GuiTokens.ROW_H;
import static com.babbur.waypointer.screen.GuiTokens.SELECTED;
import static com.babbur.waypointer.screen.GuiTokens.SURFACE;
import static com.babbur.waypointer.screen.GuiTokens.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.GuiTokens.TEXT;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_MUTED;

public final class DebugInspectScreen extends Screen {


    private sealed interface Row {
        record Section(String title, DebugReportExport.Category category) implements Row {}
        record KV(String key, String value) implements Row {}
        record KVDim(String key, String value) implements Row {}
        record KVWarn(String key, String value) implements Row {}
        record KVStatus(String key, String value, int color) implements Row {}
        record Bit(int bit, String label, boolean set) implements Row {}
        record BitNote(String text) implements Row {}
        record PoolEntry(int index, String text) implements Row {}
        record WP(DecodeDebug.WaypointDebug wp) implements Row {}
        record Code(String key, String code) implements Row {}
        record Blank() implements Row {}
    }

    private record SectionAnchor(String label, int rowIndex) {}

    private static final int SCROLL_ROWS_PER_NOTCH = 3;
    private static final int DEBUG_SIDEBAR_W = 208;
    private static final int DEBUG_MAIN_MIN_W = 100;

    private static final long FEEDBACK_MS = 1500L;

    private static final int KEY_COL_W = 140;

    private static final int BIT_LABEL_OFFSET = 30;

    private static final int POOL_CONTENT_OFFSET = 30;

    private static final int ERROR_TONE = 0xFFCA7A7A;
    private static final int SUCCESS_TONE = 0xFF8BD49C;
    private static final int WARN_TONE = 0xFFE6C07B;
    private static final int NUMBER_TONE = 0xFF82AAFF;
    private static final int STRING_TONE = 0xFFC3E88D;
    private static final int HEX_TONE = 0xFFFFCB6B;
    private static final int KEYWORD_TONE = 0xFFC792EA;

    private final Screen parent;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;

    private DecodeDebug debug;
    private PerformanceStats performanceStats;
    private String lastError;
    private String codecError;
    private final List<Row> rows = new ArrayList<>();
    private final List<SectionAnchor> sections = new ArrayList<>();
    private int scrollRows;
    private int selectedSection;
    private int sidebarScrollRows;
    private int sidebarVisibleRows;

    private Button copyButton;
    private long copyFeedbackUntil;
    private String copyFeedbackKey = "waypointer.screen.debug.copied";
    private long rendererCaptureRequestedAt;
    private boolean awaitingFreshRendererCapture;
    private boolean feedbackCapture;

    private int sidebarX1, sidebarX2, sidebarContentTop;
    private int mainX1, mainX2, mainTop, mainBottom;
    private int visibleRowCount;

    public DebugInspectScreen(Screen parent, ActiveGroupManager manager,
                              WaypointerConfig config) {
        super(Component.translatable("waypointer.screen.debug.title"));
        this.parent = parent;
        this.manager = manager;
        this.config = config;
    }

    public static void open(Screen parent) {
        MinecraftCompat.setScreen(Minecraft.getInstance(), new DebugInspectScreen(parent));
    }

    public DebugInspectScreen(Screen parent) {
        this(parent, null, null);
    }

    public static void open(Screen parent, ActiveGroupManager manager,
                            WaypointerConfig config) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new DebugInspectScreen(parent, manager, config));
    }

    public static FeedbackSnapshot captureFeedbackSnapshot(ActiveGroupManager manager,
                                                            WaypointerConfig config) {
        Minecraft client = Minecraft.getInstance();
        if (!client.isSameThread()) {
            throw new IllegalStateException("Capture the debug snapshot on the client thread.");
        }
        DebugInspectScreen capture = new DebugInspectScreen(null, manager, config);
        capture.loadCombinedReport(false);
        List<String> sensitiveValues = new ArrayList<>();
        sensitiveValues.add(client.getUser().getName());
        sensitiveValues.add(System.getProperty("user.name", ""));
        sensitiveValues.add(System.getProperty("user.home", ""));
        if (client.level != null) {
            for (var player : client.level.players()) {
                sensitiveValues.add(player.getName().getString());
            }
        }
        if (client.getConnection() != null) {
            for (var player : client.getConnection().getListedOnlinePlayers()) {
                sensitiveValues.add(player.getProfile().name());
            }
        }
        List<DebugReportExport.Section> sections = capture.exportSections();
        return new FeedbackSnapshot(
                DebugReportAnonymizer.removeSecrets(
                        DebugReportExport.format(sections, DebugReportExport.Options.allEnabled())),
                DebugReportAnonymizer.anonymize(sections, sensitiveValues));
    }

    public record FeedbackSnapshot(String fullReport, String anonymizedReport) {
        public String report(boolean anonymize) {
            return anonymize ? anonymizedReport : fullReport;
        }
    }


    @Override
    protected void init() {
        if (manager != null && config != null) {
            RenderDiagnostics.setDetailedCaptureEnabled(true);
            rendererCaptureRequestedAt = System.currentTimeMillis();
            awaitingFreshRendererCapture = true;
        }
        List<GuiTokens.ButtonSpec> left = new ArrayList<>();
        left.add(new GuiTokens.ButtonSpec(
                Component.translatable("waypointer.screen.debug.refresh").getString(),
                this::loadCombinedReport));
        String copyLabel = Component.translatable(
                copyFeedbackUntil > System.currentTimeMillis()
                        ? copyFeedbackKey
                        : "waypointer.screen.debug.copy_report").getString();
        left.add(new GuiTokens.ButtonSpec(copyLabel, this::openCopyConfirmation));
        GuiTokens.ButtonSpec back = new GuiTokens.ButtonSpec(
                Component.translatable("gui.back").getString(), this::onClose);

        int footerY = height - FOOTER_H;
        GuiTokens.layoutFooter(width, footerY, left, back,
                b -> {
            if (copyLabel.contentEquals(b.getMessage().getString())) {
                copyButton = b;
            }
            addRenderableWidget(b);
        }, font);

        if (rows.isEmpty() && lastError == null) {
            loadCombinedReport();
        }
    }


    private void resetReportState() {
        this.debug = null;
        this.performanceStats = null;
        this.codecError = null;
        this.lastError = null;
        this.rows.clear();
        this.sections.clear();
        this.scrollRows = 0;
        this.selectedSection = 0;
        this.sidebarScrollRows = 0;
    }

    private void loadCombinedReport() {
        loadCombinedReport(true);
    }

    private void loadCombinedReport(boolean includeClipboard) {
        feedbackCapture = !includeClipboard;
        resetReportState();

        buildSafely("Report Summary", this::buildReportSummary);
        buildSafely("PC Specs", DebugReportExport.Category.PC_SPECS, this::buildPcSpecsReport);
        buildSafely("Compression and Zlib", this::buildZlibReport);
        buildSafely("Active Mods and Versions", DebugReportExport.Category.ACTIVE_MODS,
                this::buildActiveModsReport);

        if (manager == null || config == null) {
            addSection(rows, sections, "Performance Snapshot", "unavailable");
            rows.add(new Row.KVWarn("Unavailable",
                    "Open this screen through /wp debug to capture live Waypointer state."));
        } else {
            buildSafely("Server, Player, and Location", DebugReportExport.Category.SERVER_CONTEXT,
                    this::buildServerContextReport);
            buildSafely("Server Timing", DebugReportExport.Category.SERVER_CONTEXT,
                    this::buildServerTimingReport);
            buildSafely("Crystal Hollows Diagnostics", DebugReportExport.Category.SERVER_CONTEXT,
                    this::buildCrystalHollowsDiagnosticsReport);
            buildSafely("Structure Sharing Diagnostics", DebugReportExport.Category.SERVER_CONTEXT,
                    this::buildStructureSharingDiagnosticsReport);
            buildSafely("Publishing Identity", DebugReportExport.Category.SERVER_CONTEXT,
                    this::buildPublishingIdentityReport);
            buildSafely("Storage Health", this::buildStorageHealthReport);
            buildSafely("Client Runtime", this::buildClientRuntimeReport);
            buildSafely("HUD Caching", this::buildHudCachingReport);
            buildSafely("Language Loading", DebugReportExport.Category.SETTINGS_AND_CHANGES,
                    this::buildLanguageReport);
            buildSafely("Route Activation", DebugReportExport.Category.ROUTES_AND_WAYPOINTS,
                    this::buildRouteActivationReport);
            buildSafely("Route IDs", DebugReportExport.Category.ROUTES_AND_WAYPOINTS,
                    this::buildRouteIdReport);
            buildSafely("Saved Route Inventory", DebugReportExport.Category.ROUTES_AND_WAYPOINTS,
                    this::buildSavedRouteInventoryReport);
            buildSafely("Recent Import Failures", DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY,
                    this::buildImportFailureReport);
            buildSafely("Community Route Failures", DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY,
                    this::buildCatalogFailureReport);
            buildSafely("Performance Snapshot", this::buildLivePerformanceReport);
            buildSafely("Settings and Recent Changes", DebugReportExport.Category.SETTINGS_AND_CHANGES,
                    this::buildSettingsReport);
            buildSafely("Tracer and Dungeon Path Settings", DebugReportExport.Category.SETTINGS_AND_CHANGES,
                    this::buildTracerAndPathSettingsReport);
            buildSafely("Dungeon Entry Path Outcomes", DebugReportExport.Category.ROUTES_AND_WAYPOINTS,
                    this::buildRenderDiagnosticsReport);
            buildSafely("Keybinds", DebugReportExport.Category.SETTINGS_AND_CHANGES,
                    this::buildKeybindReport);
            buildSafely("Active Routes and Waypoints", DebugReportExport.Category.ROUTES_AND_WAYPOINTS,
                    this::buildActiveRoutesReport);
            buildSafely("Inactive Routes", DebugReportExport.Category.ROUTES_AND_WAYPOINTS,
                    this::buildInactiveRoutesReport);
        }

        buildSafely("Dungeon Diagnostics", DebugReportExport.Category.SERVER_CONTEXT,
                () -> buildDungeonDiagnosticsReport(DebugSignals.dungeonDebugSnapshot(), rows, sections));
        buildSafely("Recent Settings Changes", DebugReportExport.Category.SETTINGS_AND_CHANGES,
                this::buildRecentSettingsChangesReport);
        buildSafely("Recent Logs and Activity", DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY,
                this::buildRecentLogsAndActivityReport);
        if (includeClipboard) loadClipboardReport();
    }

    private void loadClipboardReport() {
        String text;
        try {
            text = minecraft.keyboardHandler.getClipboard();
        } catch (Throwable error) {
            this.codecError = "Clipboard could not be read: " + error.getClass().getSimpleName();
            buildCodecClipboardReport(rows, sections, codecError);
            return;
        }
        if (text == null || text.isBlank()) {
            this.codecError = "Clipboard is empty. Copy a " + WaypointCodec.MAGIC
                    + " export to inspect its codec payload here.";
            buildCodecClipboardReport(rows, sections, codecError);
            return;
        }
        String trimmed = text.trim();
        if (RouteLibraryCodec.isPayload(trimmed)) {
            try {
                trimmed = RouteLibraryCodec.unwrapNativePayload(trimmed);
            } catch (IllegalArgumentException failure) {
                this.codecError = "Decode failed: " + failure.getMessage();
                buildCodecClipboardReport(rows, sections, codecError);
                return;
            }
        }
        if (!WaypointCodec.isCodecString(trimmed)) {
            this.codecError = "Clipboard does not start with " + WaypointCodec.MAGIC
                    + ". Copy a Waypointer export string to inspect codec details.";
            buildCodecClipboardReport(rows, sections, codecError);
            return;
        }

        try {
            this.debug = WaypointCodec.debugDecode(trimmed);
            buildReport(this.debug, rows, sections);
        } catch (IllegalArgumentException e) {
            this.codecError = "Decode failed: " + e.getMessage();
            buildCodecClipboardReport(rows, sections, codecError);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (awaitingFreshRendererCapture
                && RenderDiagnostics.lastUpdatedAtEpochMillis() >= rendererCaptureRequestedAt) {
            awaitingFreshRendererCapture = false;
            loadCombinedReport();
        }
    }

    private void buildSafely(String label, Runnable builder) {
        buildSafely(label, DebugReportExport.Category.CORE, builder);
    }

    private void buildSafely(String label, DebugReportExport.Category category, Runnable builder) {
        try {
            builder.run();
        } catch (Throwable error) {
            addSection(rows, sections, label + " (Unavailable)", "capture failed", category);
            rows.add(new Row.KVWarn("Reason", error.getClass().getSimpleName()
                    + (error.getMessage() == null ? "" : ": " + oneLine(error.getMessage()))));
        }
    }

    private void buildReportSummary() {
        addSection(rows, sections, "Troubleshooting Report", "schema 3");
        rows.add(new Row.KV("Captured", Instant.now().toString()));
        rows.add(new Row.KV("Report schema", "3"));
        rows.add(new Row.KV("Waypointer", loadedModVersion(Waypointer.MOD_ID)));
        rows.add(new Row.KV("Minecraft", loadedModVersion("minecraft")));
        rows.add(new Row.KV("Fabric Loader", loadedModVersion("fabricloader")));
        rows.add(new Row.KVDim("Command", feedbackCapture ? "Settings > Send Feedback" : "/wp debug"));
        rows.add(new Row.KVDim("Privacy", feedbackCapture
                ? "Review this snapshot before sending. Clipboard contents are not collected."
                : "Sensitive sections require confirmation before copying."));
    }

    private void buildPcSpecsReport() {
        addSection(rows, sections, "PC Specs", "review before sharing",
                DebugReportExport.Category.PC_SPECS);
        Runtime runtime = Runtime.getRuntime();
        rows.add(new Row.KV("Operating system", oneLine(System.getProperty("os.name", "unknown")
                + " " + System.getProperty("os.version", ""))));
        rows.add(new Row.KV("Architecture", System.getProperty("os.arch", "unknown")));
        rows.add(new Row.KV("Java", System.getProperty("java.version", "unknown")
                + " (" + System.getProperty("java.vendor", "unknown") + ")"));
        rows.add(new Row.KVDim("Java runtime", oneLine(System.getProperty("java.vm.name", "unknown")
                + " " + System.getProperty("java.runtime.version", ""))));
        String cpuModel = System.getenv("PROCESSOR_IDENTIFIER");
        rows.add(new Row.KV("CPU", cpuModel == null || cpuModel.isBlank()
                ? "model unavailable; " + runtime.availableProcessors() + " logical processors"
                : oneLine(cpuModel)));
        rows.add(new Row.KV("Logical CPUs", String.valueOf(runtime.availableProcessors())));
        try {
            var operatingSystem = ManagementFactory.getOperatingSystemMXBean();
            if (operatingSystem instanceof com.sun.management.OperatingSystemMXBean extended) {
                rows.add(new Row.KV("System memory", formatBytes(extended.getTotalMemorySize())));
            }
        } catch (Throwable ignored) {
            rows.add(new Row.KVWarn("System memory", "Unavailable"));
        }
        rows.add(new Row.KV("JVM memory", formatBytes(runtime.totalMemory() - runtime.freeMemory())
                + " used / " + formatBytes(runtime.maxMemory()) + " max"));

        String gpuVendor = "unavailable";
        String gpuBackend = "unavailable";
        String gpuImplementation = "unavailable";
        try {
            var device = RenderSystem.tryGetDevice();
            if (device != null) {
                MinecraftCompat.GpuInfo gpu = MinecraftCompat.gpuInfo(device);
                gpuVendor = oneLine(gpu.vendor());
                gpuBackend = oneLine(gpu.backend());
                gpuImplementation = oneLine(gpu.implementation());
            }
        } catch (Throwable ignored) {
        }
        rows.add(new Row.KV("GPU vendor", gpuVendor));
        rows.add(new Row.KV("GPU backend", gpuBackend));
        rows.add(new Row.KVDim("GPU", gpuImplementation));

        try {
            rows.add(new Row.KV("Window", minecraft.getWindow().getWidth() + "x"
                    + minecraft.getWindow().getHeight() + " physical, "
                    + minecraft.getWindow().getGuiScaledWidth() + "x"
                    + minecraft.getWindow().getGuiScaledHeight() + " GUI"));
            rows.add(new Row.KV("VSync", minecraft.options.enableVsync().get() ? "on" : "off"));
            rows.add(new Row.KV("FPS limit", String.valueOf(minecraft.options.framerateLimit().get())));
        } catch (Throwable ignored) {
            rows.add(new Row.KVWarn("Video settings", "Unavailable"));
        }
    }

    private void buildZlibReport() {
        addSection(rows, sections, "Compression and Zlib", null);
        ZlibDiagnostics.Report report = ZlibDiagnostics.report();
        rows.add(new Row.KVStatus("Output", report.classic() ? "same as classic zlib"
                : "differs from classic zlib (zlib-ng or another build)",
                report.classic() ? SUCCESS_TONE : WARN_TONE));
        rows.add(new Row.KVDim("Fingerprint", report.fingerprint()));
        rows.add(new Row.KVDim("Loaded zlib", oneLine(report.libraries())));
        rows.add(new Row.KVDim("LD_PRELOAD", report.preload()));
        rows.add(new Row.KV("Writes same catalog text", String.valueOf(report.sameCatalogText())));
        addCatalogCheck("Reads classic zlib route", report.classicRouteCheck());
        addCatalogCheck("Reads its own route", report.ownRouteCheck());
    }

    private void addCatalogCheck(String label, String result) {
        rows.add(new Row.KVStatus(label, oneLine(result),
                result.equals("accepted") ? SUCCESS_TONE : ERROR_TONE));
    }

    private void buildActiveModsReport() {
        List<ModContainer> mods = new ArrayList<>(FabricLoader.getInstance().getAllMods());
        mods.sort(Comparator
                .comparing((ModContainer mod) -> mod.getMetadata().getId(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(mod -> mod.getMetadata().getName(), String.CASE_INSENSITIVE_ORDER));
        addSection(rows, sections, "Active Mods and Versions", mods.size() + " loaded",
                DebugReportExport.Category.ACTIVE_MODS);
        for (ModContainer mod : mods) {
            String id = oneLine(mod.getMetadata().getId());
            String name = oneLine(mod.getMetadata().getName());
            String version = oneLine(mod.getMetadata().getVersion().getFriendlyString());
            rows.add(new Row.KVDim(id, name + ": " + version));
        }
    }

    private void buildServerContextReport() {
        addSection(rows, sections, "Server, Player, and Location", "live context",
                DebugReportExport.Category.SERVER_CONTEXT);
        var server = minecraft.getCurrentServer();
        rows.add(new Row.KV("Connection", server == null
                ? (minecraft.level == null ? "Not connected" : "Local or address unavailable")
                : oneLine(server.ip)));
        rows.add(new Row.KV("World loaded", String.valueOf(minecraft.level != null)));

        var zone = manager.currentZone();
        rows.add(new Row.KV("Waypointer zone", zone == null
                ? "(none)" : oneLine(zone.displayName()) + " (" + oneLine(zone.id()) + ")"));
        var player = minecraft.player;
        if (player == null) {
            rows.add(new Row.KVWarn("Player", "Unavailable"));
        } else {
            rows.add(new Row.KV("Player position", String.format(Locale.ROOT,
                    "%.3f, %.3f, %.3f", player.getX(), player.getY(), player.getZ())));
            rows.add(new Row.KV("Player block", player.blockPosition().getX() + ", "
                    + player.blockPosition().getY() + ", " + player.blockPosition().getZ()));
            rows.add(new Row.KV("View", String.format(Locale.ROOT, "yaw %.1f, pitch %.1f",
                    player.getYRot(), player.getXRot())));
        }
        rows.add(new Row.KVDim("Hypixel Mod API", DebugSignals.hypixelApiLine()));
        rows.add(new Row.KVDim("Location detection", LocationTracker.debugLine()));
    }

    private void buildCrystalHollowsDiagnosticsReport() {
        addSection(rows, sections,
                Component.translatable("waypointer.crystal.debug.section").getString(),
                Component.translatable("waypointer.crystal.debug.subtitle").getString(),
                DebugReportExport.Category.SERVER_CONTEXT);
        rows.add(new Row.KVDim(
                Component.translatable("waypointer.crystal.debug.state").getString(),
                DebugSignals.crystalHollowsLine()));
        var tracker = WaypointerClient.crystalHollowsTracker();
        rows.add(new Row.KVDim("Detection", DebugSignals.crystalDetectorLine(tracker == null ? null : tracker.debugSnapshot())));
        if (tracker != null && tracker.lobby() != null) {
            var lobby = tracker.lobby();
            rows.add(new Row.KVDim("Lobby age", Math.max(0, System.currentTimeMillis() - lobby.firstSeenMillis()) + " ms"));
            rows.add(new Row.KVDim("Crystal states", lobby.crystals().toString()));
            for (var sighting : lobby.sightings()) {
                rows.add(new Row.KVDim("Structure evidence", DebugSignals.structureEvidenceLine(sighting)));
            }
        }
        addSection(rows, sections, "Wishing Compass Diagnostics", null, DebugReportExport.Category.SERVER_CONTEXT);
        var compass = WaypointerClient.crystalHollowsCompass();
        if (compass == null) {
            rows.add(new Row.KVDim("Controller", "not installed"));
        } else {
            var solver = compass.solver();
            rows.add(new Row.KVDim("Solver", "state=" + solver.state() + ", lastEvent=" + compass.lastEvent()));
            rows.add(new Row.KVDim("Solution", DebugSignals.compassSolutionLine(solver.lastResult().orElse(null))));
            for (var ray : solver.completedRays()) {
                rows.add(new Row.KVDim("Captured ray", "zone=" + ray.zone() + ", use=" + ray.usePosition()
                        + ", origin=" + ray.origin() + ", direction=" + ray.direction()
                        + ", points=" + ray.pointCount() + ", lengthBlocks=" + ray.lengthBlocks()));
            }
            rows.add(new Row.KVDim("Retained target", DebugSignals.structureEvidenceLine(tracker == null ? null : tracker.compassTargetSighting())));
            if (tracker != null) rows.add(new Row.KVDim("Navigation", tracker.compassNavigationSnapshot().toString()));
        }
    }

    private void buildStructureSharingDiagnosticsReport() {
        addSection(rows, sections, "Structure Sharing Diagnostics", null, DebugReportExport.Category.SERVER_CONTEXT);
        var relay = StructureRelayController.debugSnapshot();
        rows.add(new Row.KVStatus("Waypointer relay", relay.status(), socketStatusColor(relay.status())));
        rows.add(new Row.KV("Relay availability", "installed=" + relay.installed() + ", enabled="
                + relay.enabled() + ", lobby=" + relay.lobbyActive()));
        rows.add(new Row.KV("Relay connection", "connected=" + relay.connected() + ", connecting="
                + relay.connecting() + ", subscribed=" + relay.subscribed()));
        rows.add(new Row.KV("Relay auth", relay.authentication()));
        rows.add(new Row.KV("Relay retry", relay.backoffRemainingMillis() + " ms / " + relay.failures() + " failures"));
        rows.add(new Row.KV("Relay counters", "sent=" + relay.sentCacheCount() + ", window="
                + relay.publicationWindowCount() + ", generation=" + relay.generation()));
        rows.add(new Row.KV("Relay inbound queue", queueCount(relay.inboundQueueCount())));

        var skyblocker = SkyblockerStructureController.debugSnapshot();
        rows.add(new Row.KVStatus("Skyblocker", skyblocker.status(), socketStatusColor(skyblocker.status())));
        rows.add(new Row.KV("Skyblocker flags", "installed=" + skyblocker.installed() + ", enabled="
                + skyblocker.enabled() + ", lobby=" + skyblocker.lobbyActive()));
        rows.add(new Row.KV("Skyblocker connection", "connected=" + skyblocker.connected() + ", connecting="
                + skyblocker.connecting() + ", subscribed=" + skyblocker.subscribed()));
        rows.add(new Row.KVStatus("Skyblocker auth", skyblocker.denied() ? "Denied" : skyblocker.authentication(),
                skyblocker.denied() ? ERROR_TONE : skyblocker.authentication().equals("ready") ? SUCCESS_TONE : WARN_TONE));
        rows.add(new Row.KV("Skyblocker retry", skyblocker.backoffRemainingMillis() + " ms / " + skyblocker.failures() + " failures"));
        rows.add(new Row.KV("Skyblocker counters", "published=" + skyblocker.publishedCount() + ", received="
                + skyblocker.receivedCount() + ", generation=" + skyblocker.generation()));
        rows.add(new Row.KV("Skyblocker queue", queueCount(skyblocker.inboundQueueCount())));
        rows.add(new Row.KVStatus("Skyblocker last failure", skyblocker.lastFailureCause()
                + " / " + skyblocker.lastFailureStage() + " / status " + skyblocker.lastFailureStatus(),
                skyblocker.lastFailureCause() == SkyblockerAuthentication.FailureCause.NONE
                        ? TEXT_DIM : ERROR_TONE));
    }

    private static String queueCount(int count) {
        return count < 0 ? "Unavailable" : String.valueOf(count);
    }

    static int socketStatusColor(String status) {
        return switch (status) {
            case "connected", "subscribed" -> SUCCESS_TONE;
            case "disabled", "idle", "not_installed", "deferred_to_skyblocker" -> TEXT_DIM;
            case "connecting", "subscribing", "authenticating", "backoff" -> WARN_TONE;
            default -> ERROR_TONE;
        };
    }

    private void buildLivePerformanceReport() {
        var player = minecraft.player;
        this.performanceStats = player == null
                ? PerformanceStats.capture(manager, config)
                : PerformanceStats.capture(manager, config,
                player.getX(), player.getY(), player.getZ());
        buildPerformanceReport(this.performanceStats, config, rows, sections);
    }

    private void buildPublishingIdentityReport() {
        addSection(rows, sections, "Publishing Identity", "local inspection",
                DebugReportExport.Category.SERVER_CONTEXT);
        rows.add(new Row.KV("Minecraft account", oneLine(minecraft.getUser().getName())));
        String catalogFailure = DebugSignals.catalogFailureLine();
        rows.add(new Row.KVStatus("Last catalog failure", catalogFailure,
                catalogFailure.equals("None") ? SUCCESS_TONE : ERROR_TONE));
        var diagnostics = PublisherIdentityStore.defaultLocation().inspect();
        addPublisherIdentity("Active", diagnostics.profile());
        addPublisherIdentity("Shared", diagnostics.shared());
        String comparison = switch (diagnostics.comparison()) {
            case "different signing identities" -> "Identity mismatch";
            case "same signing identity; saved names differ" -> "Same key; different names";
            case "same signing identity and name" -> "Match";
            default -> "Unavailable";
        };
        rows.add(new Row.KVStatus("Profile / shared", comparison,
                comparison.equals("Match") ? SUCCESS_TONE : comparison.equals("Identity mismatch") ? ERROR_TONE : WARN_TONE));
    }

    private void addPublisherIdentity(String label,
            PublisherIdentityStore.IdentityStatus identity) {
        boolean valid = identity.publisherId() != null;
        rows.add(new Row.KVStatus(label + " signing key", valid ? "Valid" : identity.status(),
                valid ? SUCCESS_TONE : identity.status().equals("unreadable or invalid") ? ERROR_TONE : WARN_TONE));
        rows.add(new Row.KV(label + " publisher ID", shortPublisherId(identity.publisherId())));
        rows.add(new Row.KV(label + " publisher name", identity.publisherName() == null ? "(none)" : oneLine(identity.publisherName())));
    }

    static String shortPublisherId(String id) {
        return id == null ? "(none)" : id.substring(0, Math.min(14, id.length())) + "...";
    }

    private void buildServerTimingReport() {
        var timing = ServerTimingDiagnostics.estimator().snapshot(System.nanoTime());
        addSection(rows, sections, "Server Timing", null, DebugReportExport.Category.SERVER_CONTEXT);
        rows.add(new Row.KVStatus("Quality", timing.quality(), timingQualityColor(timing.quality())));
        rows.add(new Row.KVDim("Measurement", "Server-clock estimate"));
        rows.add(new Row.KV("Tick target", timingNumber(timing.targetTps(), " TPS")
                + (timing.frozen() ? " / frozen" : " / running")));
        addTimingWindow("Observed TPS 10s", timing.shortWindow());
        addTimingWindow("Observed TPS 60s", timing.mediumWindow());
        addTimingWindow("Observed TPS 180s", timing.longWindow());
        rows.add(new Row.KV("Robust trend 60s", timingNumber(timing.mediumWindow().trendTps(), " TPS")));
        rows.add(new Row.KV("Packet age", timingNumber(timing.packetAgeSeconds(), " s")));
        rows.add(new Row.KV("Max packet gap 60s", timingNumber(timing.longestPacketGapMillis(), " ms")));
        rows.add(new Row.KV("Delivery jitter p95", timingNumber(timing.mediumWindow().deliveryJitterMillis(), " ms")));
        rows.add(new Row.KV("Tab latency latest", timing.latestPing() < 0 ? "Unavailable" : timing.latestPing() + " ms"));
        rows.add(new Row.KV("Tab latency 60s", "median " + timingNumber(timing.medianPing(), " ms")
                + " / p95 " + timingNumber(timing.p95Ping(), " ms")));
        rows.add(new Row.KV("Ping spread p95-p5", timingNumber(timing.pingJitter(), " ms")));
        rows.add(new Row.KV("Tab latency age", timingNumber(timing.pingAgeSeconds(), " s")));
        rows.add(new Row.KVStatus("Client stalls 60s", timing.clientStalls() + " / max "
                + timingNumber(timing.longestClientStallMillis(), " ms"), timing.clientStalls() > 0 ? WARN_TONE : SUCCESS_TONE));
        rows.add(new Row.KV("Clock resets", timing.discontinuities() + " / " + timing.resetReason()));
    }

    private void addTimingWindow(String label, ServerTickEstimator.Window window) {
        rows.add(new Row.KV(label, timingNumber(window.observedTps(), " TPS") + " / "
                + window.samples() + " samples / " + timingNumber(window.seconds(), " s")));
    }

    static String timingNumber(double value, String unit) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.2f%s", value, unit) : "Unavailable";
    }

    static int timingQualityColor(String quality) {
        return switch (quality) {
            case "Stable" -> SUCCESS_TONE;
            case "Unavailable", "Stale" -> ERROR_TONE;
            default -> WARN_TONE;
        };
    }

    private void buildStorageHealthReport() {
        addSection(rows, sections, "Storage Health", null);
        Path configDirectory = FabricLoader.getInstance().getConfigDir().resolve(Waypointer.MOD_ID);
        addFileHealth("Main config", configDirectory.resolve("config.json"));
        addFileHealth("Dungeon config", configDirectory.resolve("dungeon.json"));
        addFileHealth("Crystal Hollows", configDirectory.resolve("crystal_hollows.json"));
        addFileHealth("Publications", CatalogPublicationRegistry.defaultLocation().file());
        Storage storage = WaypointerClient.storage();
        if (storage == null) {
            rows.add(new Row.KVWarn("Storage", "Unavailable"));
            return;
        }
        Storage.DebugSnapshot snapshot = storage.debugSnapshot();
        rows.add(new Row.KV("Route file", snapshot.fileName()));
        rows.add(new Row.KV("Exists", String.valueOf(snapshot.exists())));
        rows.add(new Row.KV("Size", snapshot.sizeBytes() < 0L
                ? "unavailable" : formatBytes(snapshot.sizeBytes())));
        rows.add(new Row.KVDim("Modified", snapshot.modifiedAtMillis() < 0L
                ? "unavailable" : Instant.ofEpochMilli(snapshot.modifiedAtMillis()).toString()));
        rows.add(new Row.KV("Saver attached", String.valueOf(snapshot.attached())));
        rows.add(new Row.KV("Writes blocked", String.valueOf(snapshot.writesBlocked())));
        rows.add(new Row.KV("Snapshot ready", String.valueOf(snapshot.snapshotReady())));
        rows.add(new Row.KVDim("Session I/O", snapshot.snapshotsCaptured()
                + " snapshots, " + snapshot.writesCompleted() + " writes"));
        try (var files = Files.list(configDirectory)) {
            long quarantined = files
                    .filter(path -> path.getFileName().toString().startsWith("waypoints.json.invalid"))
                    .count();
            rows.add(new Row.KV("Invalid quarantines", String.valueOf(quarantined)));
        } catch (Exception ignored) {
            rows.add(new Row.KVWarn("Invalid quarantines", "Unavailable"));
        }
    }

    private void addFileHealth(String label, Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                rows.add(new Row.KV(label, "Missing"));
                return;
            }
            rows.add(new Row.KV(label, file.getFileName() + ", " + formatBytes(Files.size(file))
                    + ", modified " + formatAge(Files.getLastModifiedTime(file).toMillis())));
        } catch (Exception ignored) {
            rows.add(new Row.KVWarn(label, "Metadata unavailable"));
        }
    }

    private void buildClientRuntimeReport() {
        addSection(rows, sections, "Client Runtime", "current client state");
        rows.add(new Row.KV("FPS", String.valueOf(minecraft.getFps())));
        rows.add(new Row.KV("Waypointer frame cost", String.format(Locale.ROOT, "%.2f ms (recent average)",
                RenderCost.averageFrameMillis())));
        OverlayRenderer overlay = OverlayRenderer.activeOrNull();
        rows.add(new Row.KV("Overlay", overlay == null ? "not installed"
                : overlay.effectiveCompositing() + ", " + overlay.lastDrawCalls() + " draw calls last frame"));
        rows.add(new Row.KV("Paused", String.valueOf(minecraft.isPaused())));
        rows.add(new Row.KV("Screen class", MinecraftCompat.screen(minecraft) == null ? "(none)"
                : MinecraftCompat.screen(minecraft).getClass().getName()));
        rows.add(new Row.KV("Edit mode", String.valueOf(
                WaypointRepositionMode.isEditModeEnabled())));
        rows.add(new Row.KV("Temporary focus", String.valueOf(manager.tempWaypointFocusActive())));
        rows.add(new Row.KV("JVM uptime", ManagementFactory.getRuntimeMXBean()
                .getUptime() + " ms"));
        var threads = ManagementFactory.getThreadMXBean();
        rows.add(new Row.KV("JVM threads", threads.getThreadCount() + " current / "
                + threads.getPeakThreadCount() + " peak"));
        for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            rows.add(new Row.KVDim("GC " + collector.getName(), collector.getCollectionCount()
                    + " collections / " + collector.getCollectionTime() + " ms (session)"));
        }
    }

    private void buildHudCachingReport() {
        addSection(rows, sections, "HUD Caching", null);
        for (String line : HudCaching.debugLines()) {
            int split = line.indexOf(": ");
            rows.add(new Row.KV(line.substring(0, split), oneLine(line.substring(split + 2))));
        }
        rows.add(new Row.KVDim("Automatic switch", String.valueOf(config.detectHudCaching())));
        rows.add(new Row.KVDim("Labels / tracers in world", config.inWorldLabels() + " / " + config.inWorldTracers()));
    }

    private void buildLanguageReport() {
        addSection(rows, sections, "Language Loading", null,
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        String selected = minecraft.getLanguageManager().getSelected();
        var locale = RemoteLocales.debugSnapshot(selected);
        rows.add(new Row.KV("Selected language", selected));
        rows.add(new Row.KV("Trust manifest", locale.manifestValid() ? "valid" : "unavailable or invalid"));
        rows.add(new Row.KV("Remote enabled", String.valueOf(locale.enabled())));
        rows.add(new Row.KV("Translation commit", locale.commit().isBlank() ? "(none)" : locale.commit()));
        rows.add(new Row.KV("Trusted languages", String.valueOf(locale.trustedLocales())));
        rows.add(new Row.KV("Selected supported", String.valueOf(locale.selectedSupported())));
        rows.add(new Row.KV("Overlay loaded", String.valueOf(locale.overlayLoaded())));
        rows.add(new Row.KV("Reload applied", String.valueOf(locale.reloadApplied())));
        rows.add(new Row.KV("Download pending", String.valueOf(locale.downloading())));
        rows.add(new Row.KV("Retry delay", locale.retryInMillis() + " ms"));
        rows.add(new Row.KVDim("Fallback", "Bundled English"));
    }

    private void buildRouteActivationReport() {
        addSection(rows, sections, "Route Activation", null,
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        for (String line : routeActivationLines(manager)) rows.add(new Row.BitNote(line));
    }

    private void buildRouteIdReport() {
        RouteIdDiagnostics.Report report = RouteIdDiagnostics.report(manager);
        addSection(rows, sections, "Route IDs",
                report.problems().isEmpty() ? "no problems" : report.problems().size() + " problem(s)",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        for (String line : report.summary()) rows.add(new Row.BitNote(line));
        rows.add(new Row.KV("Shown in menus", String.valueOf(config.showRouteIdsInMenus())));
        for (String line : report.zones()) {
            int split = line.indexOf(": ");
            rows.add(new Row.KVDim(line.substring(0, split), line.substring(split + 2)));
        }
        for (String problem : report.problems()) {
            int split = problem.indexOf(": ");
            rows.add(new Row.KVWarn(problem.substring(0, split), problem.substring(split + 2)));
        }
    }

    private void buildImportFailureReport() {
        List<ImportFailures.Recent> failures = ImportFailures.recent();
        addSection(rows, sections, "Recent Import Failures", failures.size() + " this session",
                DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY);
        if (failures.isEmpty()) rows.add(new Row.KVDim("Imports", "No failed imports this session."));
        for (ImportFailures.Recent failure : failures) {
            rows.add(new Row.KVWarn(Instant.ofEpochMilli(failure.atMillis()).toString(),
                    failure.origin() + ", " + failure.kind().name().toLowerCase(Locale.ROOT)
                            + ", " + failure.length() + " chars, starts " + failure.prefix()));
            rows.add(new Row.KVDim("Decoder detail", oneLine(failure.detail())));
        }
    }

    private void buildCatalogFailureReport() {
        List<CatalogFailures.Recent> failures = CatalogFailures.recent();
        addSection(rows, sections, "Community Route Failures", failures.size() + " this session",
                DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY);
        if (failures.isEmpty()) rows.add(new Row.KVDim("Community routes", "No failures this session."));
        for (CatalogFailures.Recent failure : failures) {
            rows.add(new Row.KVWarn(Instant.ofEpochMilli(failure.atMillis()).toString(),
                    failure.action() + " " + oneLine(failure.subject())
                            + (failure.count() > 1 ? ", " + failure.count() + " times" : "")));
            rows.add(new Row.KVDim("Cause", oneLine(failure.detail())));
        }
    }

    private static final int MAX_INACTIVE_ROUTES = 200;

    private void buildInactiveRoutesReport() {
        List<WaypointGroup> inactive = new ArrayList<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (!manager.inactiveReasons(group).isEmpty()) inactive.add(group);
        }
        addSection(rows, sections, "Inactive Routes", inactive.size() + " inactive",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        if (inactive.isEmpty()) rows.add(new Row.KVDim("Routes", "Every route is active."));
        for (WaypointGroup group : inactive.subList(0, Math.min(inactive.size(), MAX_INACTIVE_ROUTES))) {
            for (InactiveLine line : inactiveRouteLines(manager, group)) {
                rows.add(line.warn() ? new Row.KVWarn(line.key(), line.value())
                        : new Row.KVDim(line.key(), line.value()));
            }
        }
        if (inactive.size() > MAX_INACTIVE_ROUTES) {
            rows.add(new Row.BitNote((inactive.size() - MAX_INACTIVE_ROUTES)
                    + " more inactive routes; Saved Route Inventory lists them all."));
        }
    }

    record InactiveLine(String key, String value, boolean warn) {}

    /** One inactive route by ID, without names: why it is not showing and the state it is in. */
    static List<InactiveLine> inactiveRouteLines(ActiveGroupManager manager, WaypointGroup group) {
        List<InactiveLine> out = new ArrayList<>();
        String id = RouteIds.routeId(group);
        out.add(new InactiveLine(id != null ? id : group.temp() ? "(temp)" : group.runtimeOnly() ? "(runtime)" : "(no ID)",
                String.join("; ", manager.inactiveReasons(group)), true));
        out.add(new InactiveLine("Zone", oneLine(group.zoneId()), false));
        out.add(new InactiveLine("Kind", routeSource(group) + ", "
                + group.routeKind().name().toLowerCase(Locale.ROOT)
                + ' ' + group.loadMode().name().toLowerCase(Locale.ROOT)
                + ", enabled=" + group.enabled() + ", showAll=" + group.showAllWaypoints()
                + ", skipAhead=" + group.skipAheadEnabled(), false));
        out.add(new InactiveLine("Progress", "currentIndex=" + group.currentIndex() + " of " + group.size()
                + ", complete=" + group.isComplete()
                + ", suppressed=" + group.proximitySuppressedIndex()
                + ", activeSubParent=" + group.activeSubwaypointParentIndex(), false));
        out.add(new InactiveLine("Setup", "radius=" + formatRadius(group.defaultRadius())
                + ", routeStyle=" + (group.styleOverride() != null && !group.styleOverride().isEmpty())
                + ", pointStyles=" + group.hasWaypointStyleOverrides()
                + ", " + routeCoordinateSpace(group), false));
        if (!group.isEmpty()) out.add(new InactiveLine("Extent", extent(group), false));
        if (group.catalogProvenance() != null) {
            out.add(new InactiveLine("Catalog", "route " + oneLine(group.catalogProvenance().routeId())
                    + " v" + group.catalogProvenance().routeVersion(), false));
        }
        return out;
    }

    private static String extent(WaypointGroup group) {
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        int flags = 0;
        for (Waypoint waypoint : group.waypoints()) {
            int[] at = {waypoint.x(), waypoint.y(), waypoint.z()};
            for (int axis = 0; axis < 3; axis++) {
                min[axis] = Math.min(min[axis], at[axis]);
                max[axis] = Math.max(max[axis], at[axis]);
            }
            flags |= waypoint.flags();
        }
        return "(" + min[0] + ',' + min[1] + ',' + min[2] + ") to (" + max[0] + ',' + max[1] + ',' + max[2]
                + String.format(Locale.ROOT, "), flags used=0x%X", flags);
    }

    private void buildSavedRouteInventoryReport() {
        List<String> lines = savedRouteInventoryLines(manager);
        addSection(rows, sections, "Saved Route Inventory", lines.size() + " saved",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        if (lines.isEmpty()) rows.add(new Row.KVDim("Routes", "No saved routes."));
        for (String line : lines) {
            int split = line.indexOf("  ");
            rows.add(new Row.KVDim(line.substring(0, split), line.substring(split + 2)));
        }
    }

    /** Every saved route in every zone, by ID and without names: what it is and how it is set up. */
    static List<String> savedRouteInventoryLines(ActiveGroupManager manager) {
        List<String> out = new ArrayList<>();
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
            RouteFolder folder = manager.folderForGroup(group.id());
            StringBuilder line = new StringBuilder(id == null ? "(no ID) " + group.zoneId() : id).append("  ")
                    .append(group.routeKind().name().toLowerCase(Locale.ROOT))
                    .append(' ').append(group.loadMode().name().toLowerCase(Locale.ROOT))
                    .append(group.enabled() ? ", shown" : ", hidden")
                    .append(", waypoints=").append(group.size() - subs)
                    .append(" sub=").append(subs)
                    .append(" disabled=").append(disabled)
                    .append(" named=").append(named)
                    .append(" styled=").append(styled)
                    .append(", radius=").append(formatRadius(group.defaultRadius()))
                    .append('/').append(group.radiusSource().name().toLowerCase(Locale.ROOT));
            if (folder != null) line.append(", in a folder");
            if (group.catalogProvenance() != null) {
                line.append(", catalog v").append(group.catalogProvenance().routeVersion());
            }
            if (CrystalHollowsStructureRoutes.isStructureRoute(group)) line.append(", structure-relative");
            out.add(line.toString());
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
                "Folders: " + manager.folders().size(),
                "Temporary focus: " + manager.tempWaypointFocusActive());
    }

    private void buildSettingsReport() {
        DungeonConfig dungeonConfig = WaypointerClient.dungeonConfig();
        addSection(rows, sections, "All Settings", SettingsCatalog.allSettings().size() + " catalog entries",
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        for (SettingsCatalog.Category category : SettingsCatalog.categories()) {
            rows.add(new Row.BitNote("[" + category.label() + "]"));
            for (SettingsCatalog.Group group : category.groups()) {
                for (Setting setting : group.settings()) {
                    if (setting.store() == Setting.Store.NONE) continue;
                    if (setting.store() == Setting.Store.DUNGEON && dungeonConfig == null) {
                        rows.add(new Row.KVWarn(setting.id(), "Unavailable"));
                        continue;
                    }
                    Object value = setting.id().equals("boxStyle")
                            ? config.effectiveBoxStyle() : setting.get(config, dungeonConfig);
                    rows.add(new Row.KV(setting.id(), oneLine(setting.formatValue(value))));
                }
            }
        }
        rows.add(new Row.BitNote("[Internal troubleshooting state]"));
        rows.add(new Row.KV("configSchemaVersion", String.valueOf(config.configSchemaVersion())));
        rows.add(new Row.KV("painterPalette", formatPalette(config.waypointPainterPalette())));
        rows.add(new Row.KV("painterDefault", config.waypointPainterDefaultPaint() == null
                ? "(none)" : "configured (hash " + config.waypointPainterDefaultPaint().hashCode() + ")"));
        if (dungeonConfig != null) {
            rows.add(new Row.KV("debugLogRoomChanges", String.valueOf(dungeonConfig.debugLogRoomChanges())));
            rows.add(new Row.KV("defaultDirection", dungeonConfig.defaultDirection()));
        }
    }

    private void buildActiveRoutesReport() {
        List<WaypointGroup> activeGroups = manager.activeGroups();
        addSection(rows, sections, "Active Routes and Waypoints", activeGroups.size() + " active",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        if (activeGroups.isEmpty()) {
            rows.add(new Row.KVDim("Routes", "No routes are active in the current zone."));
            return;
        }

        var player = minecraft.player;
        for (int groupIndex = 0; groupIndex < activeGroups.size(); groupIndex++) {
            WaypointGroup group = activeGroups.get(groupIndex);
            rows.add(new Row.BitNote("Route " + (groupIndex + 1) + " of " + activeGroups.size()));
            rows.add(new Row.KV("Name", oneLine(group.name().isBlank() ? "(unnamed)" : group.name())));
            WaypointGroup stored = DungeonRoomRouteLibrary.durableEditTarget(manager, group);
            String routeId = RouteIds.routeId(stored);
            rows.add(new Row.KV("Route ID", routeId == null ? "(none)"
                    : stored == group ? routeId : routeId + " (of the saved route this one mirrors)"));
            rows.add(new Row.KVDim("Internal ID", oneLine(group.id())));
            rows.add(new Row.KV("Zone", oneLine(group.zoneId()) + " (" + group.routeKind() + ")"));
            RouteFolder folder = stored == null ? null : manager.folderForGroup(stored.id());
            rows.add(new Row.KVDim("Folder", folder == null ? "(none)" : "yes"));
            if (group.catalogProvenance() != null) {
                rows.add(new Row.KVDim("Catalog", "route " + oneLine(group.catalogProvenance().routeId())
                        + " v" + group.catalogProvenance().routeVersion()));
            }
            rows.add(new Row.KV("Source", routeSource(group)));
            rows.add(new Row.KVDim("Coordinates", routeCoordinateSpace(group)));
            rows.add(new Row.KV("State", "enabled=" + group.enabled()
                    + ", mode=" + group.loadMode()
                    + ", temp=" + group.temp()
                    + ", runtimeOnly=" + group.runtimeOnly()));
            rows.add(new Row.KV("Progress", "currentIndex=" + group.currentIndex()
                    + ", currentMain=" + group.currentMainIndex()
                    + ", mainOrdinal=" + group.currentMainOrdinal() + "/" + group.mainWaypointCount()
                    + ", complete=" + group.isComplete()));
            rows.add(new Row.KV("Route behavior", "skipAhead=" + group.skipAheadEnabled()
                    + ", defaultRadius=" + formatRadius(group.defaultRadius())
                    + ", activeSubParent=" + group.activeSubwaypointParentIndex()));
            rows.add(new Row.KV("Navigation state", "focusedVisibleIndex=" + group.focusedVisibleIndex()
                    + ", proximitySuppressedIndex=" + group.proximitySuppressedIndex()
                    + ", standSkipHoldIndex=" + group.standSkipHoldIndex()));
            int current = group.currentIndex();
            if (current >= 0 && current < group.size()) {
                rows.add(new Row.KVDim("Current " + group.displayIndexLabel(current),
                        waypointLine(group, current, player)));
            }
            rows.add(routeCode(group));
        }
    }

    private static Row routeCode(WaypointGroup group) {
        try {
            return new Row.Code("Route code", WaypointCodec.encode(List.of(group)));
        } catch (RuntimeException failure) {
            return new Row.KVWarn("Route code", "unavailable: " + oneLine(String.valueOf(failure.getMessage())));
        }
    }

    private static String waypointLine(WaypointGroup group, int i, Player player) {
        Waypoint waypoint = group.get(i);
        StringBuilder value = new StringBuilder();
        value.append("block=(").append(waypoint.x()).append(',').append(waypoint.y())
                .append(',').append(waypoint.z()).append(')');
        value.append(String.format(Locale.ROOT, " world=(%.3f,%.3f,%.3f)",
                waypoint.centerX(), waypoint.centerY(), waypoint.centerZ()));
        if (waypoint.hasName()) value.append(" name=\"").append(oneLine(waypoint.name())).append('"');
        value.append(String.format(Locale.ROOT, " color=#%06X flags=0x%X",
                waypoint.color() & 0xFFFFFF, waypoint.flags()));
        value.append(" disabled=").append(waypoint.isDisabled())
                .append(" staticReached=").append(group.isStaticWaypointReached(i));
        double radius = waypoint.customRadius() > 0.0
                ? waypoint.customRadius() : group.defaultRadius();
        value.append(" radius=").append(formatRadius(radius));
        if (waypoint.isTemp()) {
            value.append(" temp=").append(Waypoint.tempModeName(waypoint.tempMode()))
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

    private void buildTracerAndPathSettingsReport() {
        addSection(rows, sections, "Tracer and Dungeon Path Settings", null,
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        rows.add(new Row.KV("Tracer", config.showTracer() ? "on" : "off"));
        rows.add(new Row.KV("Tracer opacity", formatRadius(config.tracerOpacity())));
        rows.add(new Row.KV("Tracer thickness", formatRadius(config.tracerThickness()) + " px"));
        rows.add(new Row.KV("Inherits color", String.valueOf(config.matchTracerToWaypointColor())));
        rows.add(new Row.KV("Hide static tracer", String.valueOf(config.hideTracerOnStaticRoutes())));
        rows.add(new Row.KV("Hide near player", String.valueOf(config.hideWaypointsNearPlayer())));
        rows.add(new Row.KV("Near-player radius", formatRadius(config.hideWaypointsNearRadius()) + " blocks"));
        rows.add(new Row.KV("Iris HUD fallback", String.valueOf(config.irisShaderHudFallback())));
        rows.add(new Row.KV("Dungeon entry path to first waypoint", String.valueOf(
                config.showDungeonEntryPathToFirstWaypoint())));
        rows.add(new Row.KV("Continue dungeon path after first", String.valueOf(
                config.showDungeonEntryPathToFollowingWaypoints())));
    }

    private void buildKeybindReport() {
        WaypointerKeybinds keybinds = WaypointerClient.keybinds();
        addSection(rows, sections, "Keybinds", keybinds == null ? "unavailable" : "live bindings",
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        if (keybinds == null) {
            rows.add(new Row.KVWarn("Bindings", "Unavailable"));
            return;
        }
        for (WaypointerKeybinds.DebugBinding binding : keybinds.debugSnapshot()) {
            String value = binding.boundKey();
            if (!binding.conflicts().isEmpty()) {
                value += ", conflicts with " + String.join(", ", binding.conflicts());
            }
            rows.add(binding.conflicts().isEmpty()
                    ? new Row.KVDim(binding.translationKey(), oneLine(value))
                    : new Row.KVWarn(binding.translationKey(), oneLine(value)));
        }
    }

    private void buildRenderDiagnosticsReport() {
        RenderDiagnostics.Snapshot snapshot = RenderDiagnostics.snapshot();
        RenderDiagnostics.TracerSettings tracer = snapshot.tracer();
        RenderDiagnostics.DungeonPathSettings pathSettings = snapshot.dungeonPath();

        addSection(rows, sections, "Live Tracer Renderer State",
                snapshot.updatedAtEpochMillis() <= 0L
                        ? "not captured" : formatAge(snapshot.updatedAtEpochMillis()),
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        rows.add(new Row.KV("Tracer enabled", String.valueOf(tracer.enabled())));
        rows.add(new Row.KV("Opacity / thickness", formatRadius(tracer.opacity())
                + " / " + formatRadius(tracer.thickness()) + " px"));
        rows.add(new Row.KV("Inherits color", String.valueOf(tracer.inheritsWaypointColor())));
        rows.add(new Row.KV("Hide near player", tracer.hideNearPlayer()
                + " (radius " + formatRadius(tracer.hideNearPlayerRadius()) + ")"));
        rows.add(new Row.KV("Hide static tracer", String.valueOf(tracer.hideOnStaticRoutes())));
        rows.add(new Row.KV("Iris HUD configured", String.valueOf(tracer.irisHudFallbackConfigured())));
        rows.add(new Row.KV("Iris HUD active", String.valueOf(tracer.irisHudFallbackActive())));
        rows.add(new Row.KV("Entry path to first", String.valueOf(pathSettings.entryPathToFirstWaypoint())));
        rows.add(new Row.KV("Continue after first", String.valueOf(pathSettings.continueAfterFirstWaypoint())));

        addSection(rows, sections, "Dungeon Entry Path Outcomes", snapshot.groups().size() + " groups",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        if (snapshot.groups().isEmpty()) {
            rows.add(new Row.KVDim("Groups", "No active DungeonRoomData route groups were rendered."));
            return;
        }
        for (int i = 0; i < snapshot.groups().size(); i++) {
            RenderDiagnostics.GroupSnapshot group = snapshot.groups().get(i);
            rows.add(new Row.BitNote("Dungeon group " + (i + 1) + " of " + snapshot.groups().size()));
            rows.add(new Row.KV("Group", oneLine(group.groupName().isBlank()
                    ? "(unnamed)" : group.groupName())));
            rows.add(new Row.KVDim("Group ID / zone", oneLine(group.groupId())
                    + " / " + oneLine(group.zoneId())));
            rows.add(new Row.KV("Load / index", group.loadMode() + " / " + group.currentIndex()));
            RenderDiagnostics.TargetSnapshot target = group.currentTarget();
            if (target == null) {
                rows.add(new Row.KVWarn("Current target", "(none)"));
            } else {
                rows.add(new Row.KV("Target block", target.blockX() + ", "
                        + target.blockY() + ", " + target.blockZ()));
                rows.add(new Row.KV("Target world", String.format(Locale.ROOT, "%.3f, %.3f, %.3f",
                        target.worldX(), target.worldY(), target.worldZ())));
                rows.add(new Row.KVDim("Target name", oneLine(target.name().isBlank()
                        ? "(unnamed)" : target.name())));
            }
            rows.add(new Row.KV("Entry-path eligible", String.valueOf(group.entryPathEligible())));
            rows.add(new Row.KV("Straight suppressed", String.valueOf(group.straightTracerSuppressed())));
            rows.add(new Row.KV("Straight submitted", String.valueOf(group.straightTracerSubmitted())));
            rows.add(new Row.KV("Path submitted", String.valueOf(group.dungeonPathSubmitted())));

            RenderDiagnostics.PathSnapshot path = group.path();
            rows.add(new Row.KV("Path cache", path.cacheStatus() + ", age "
                    + String.format(Locale.ROOT, "%.2f ms", path.cacheAgeMillis())));
            rows.add(new Row.KV("Path result", path.result() + ", " + path.pointCount() + " points"));
            rows.add(new Row.KV("Compute time", String.format(Locale.ROOT, "%.3f ms",
                    path.computeTimeMillis())));
            rows.add(new Row.KVDim("Raw start / goal", formatBlockPosition(path.rawStart())
                    + " -> " + formatBlockPosition(path.rawGoal())));
            rows.add(new Row.KVDim("Resolved start / goal", formatBlockPosition(path.resolvedStart())
                    + " -> " + formatBlockPosition(path.resolvedGoal())));
            rows.add(new Row.KV("Expansions", path.expansions() + " / " + path.expansionLimit()));
            rows.add(new Row.KVDim("Path reason", oneLine(path.reason())));
            rows.add(new Row.KVWarn("Final outcome", oneLine(group.finalOutcome())));
        }
    }

    private static String formatBlockPosition(RenderDiagnostics.BlockPosition position) {
        return position == null ? "(none)" : position.x() + "," + position.y() + "," + position.z();
    }

    private void buildRecentSettingsChangesReport() {
        List<ConfigChangeHistory.Entry> changes = ConfigChangeHistory.snapshot();
        addSection(rows, sections, "Recent Settings Changes", changes.size() + " this session",
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        rows.add(new Row.KVDim("Scope", "Settings UI changes in this game session only."));
        if (changes.isEmpty()) {
            rows.add(new Row.KVDim("History", "No settings changes recorded this session."));
            return;
        }
        for (ConfigChangeHistory.Entry change : changes) {
            String value = change.kind().equals("bulk")
                    ? change.subject()
                    : change.subject() + ": " + change.before() + " -> " + change.after();
            rows.add(new Row.KVDim(formatAge(change.capturedAtMillis()), oneLine(value)));
        }
    }

    private void buildRecentLogsAndActivityReport() {
        List<DebugEventLog.Entry> events = DebugEventLog.snapshot();
        addSection(rows, sections, "Recent UI and Input Activity", events.size() + " events",
                DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY);
        if (events.isEmpty()) {
            rows.add(new Row.KVDim("Activity", "No recent Waypointer UI/input events recorded."));
        } else {
            for (DebugEventLog.Entry event : events) {
                rows.add(new Row.KVDim("Event", oneLine(event.plainText())));
            }
        }

        List<String> logs = DebugLogTail.capture(60);
        addSection(rows, sections, "Recent Relevant Log Lines", logs.size() + " lines",
                DebugReportExport.Category.RECENT_LOGS_AND_ACTIVITY);
        if (logs.isEmpty()) {
            rows.add(new Row.KVDim("latest.log", "No recent relevant lines found or log unavailable."));
        } else {
            for (String line : logs) rows.add(new Row.KVDim("Log", oneLine(line)));
        }
    }

    private static String loadedModVersion(String id) {
        return FabricLoader.getInstance().getModContainer(id)
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("unknown");
    }

    private static String routeSource(WaypointGroup group) {
        if (group.temp()) return "temporary session route";
        if (group.runtimeOnly() && group.id().startsWith("dungeon:auto:")) {
            return "generated dungeon runtime mirror";
        }
        if (group.runtimeOnly()) return "runtime/API overlay";
        return "persisted user route";
    }

    private static String routeCoordinateSpace(WaypointGroup group) {
        if (group.runtimeOnly() && group.id().startsWith("dungeon:auto:")) {
            return "transformed world coordinates";
        }
        if (group.routeKind() == WaypointGroup.RouteKind.DUNGEON) {
            return "stored dungeon room-local coordinates";
        }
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

    private static String oneLine(String value) {
        if (value == null) return "(none)";
        StringBuilder sanitized = new StringBuilder(Math.min(value.length(), 1_000));
        for (int i = 0; i < value.length() && sanitized.length() < 1_000; i++) {
            char c = value.charAt(i);
            sanitized.append(Character.isISOControl(c) ? ' ' : c);
        }
        if (value.length() > 1_000) sanitized.append("...");
        return sanitized.toString().trim();
    }

    private void openCopyConfirmation() {
        if (rows.isEmpty()) return;
        MinecraftCompat.setScreen(minecraft,
                new DebugReportConsentScreen(this, this::copyReportToClipboard));
    }

    private void copyReportToClipboard(DebugReportExport.Options options) {
        if (rows.isEmpty()) return;
        DebugReportClipboard.Result result;
        try {
            String report = DebugReportExport.format(exportSections(), options);
            result = DebugReportClipboard.copy(report, SafeClipboard::write);
        } catch (Throwable t) {
            result = new DebugReportClipboard.Result(DebugReportClipboard.Status.FAILED, null, null, t);
        }
        if (result.failure() != null) {
            Waypointer.LOGGER.warn("Copying the troubleshooting report failed", result.failure());
        }
        if (result.saved()) {
            Waypointer.LOGGER.info("Saved the full troubleshooting report to {}", result.savedFile());
        }
        showCopyResult(result);
    }

    private void showCopyResult(DebugReportClipboard.Result result) {
        copyFeedbackKey = copyFeedbackKey(result.status());
        copyFeedbackUntil = System.currentTimeMillis()
                + (result.status() == DebugReportClipboard.Status.COPIED ? FEEDBACK_MS : FEEDBACK_MS * 4);
        if (copyButton != null) copyButton.setMessage(Component.translatable(copyFeedbackKey));
        Component[] toast = copyResultToast(result);
        if (toast == null) return;
        try {
            ToastManager toasts = MinecraftCompat.toastManager(minecraft);
            if (toasts != null) {
                SystemToast.addOrUpdate(toasts, SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                        toast[0], toast[1]);
            }
        } catch (RuntimeException e) {
            Waypointer.LOGGER.warn("Could not show the report copy notice", e);
        }
    }

    static String copyFeedbackKey(DebugReportClipboard.Status status) {
        return switch (status) {
            case COPIED -> "waypointer.screen.debug.copied";
            case COPIED_SHORTENED -> "waypointer.screen.debug.copied_shortened";
            case FAILED -> "waypointer.screen.debug.copy_failed";
        };
    }

    /** Returns {title, body}, or {@code null} when the button label alone is enough. */
    static Component[] copyResultToast(DebugReportClipboard.Result result) {
        return switch (result.status()) {
            case COPIED -> null;
            case COPIED_SHORTENED -> new Component[] {
                    Component.translatable("waypointer.screen.debug.copy_toast.shortened.title"),
                    result.saved()
                            ? Component.translatable("waypointer.screen.debug.copy_toast.shortened.saved",
                                    result.displayPath())
                            : Component.translatable("waypointer.screen.debug.copy_toast.shortened.unsaved")};
            case FAILED -> new Component[] {
                    Component.translatable("waypointer.screen.debug.copy_toast.failed.title"),
                    result.saved()
                            ? Component.translatable("waypointer.screen.debug.copy_toast.failed.saved",
                                    result.displayPath())
                            : Component.translatable("waypointer.screen.debug.copy_toast.failed.unsaved")};
        };
    }

    private List<DebugReportExport.Section> exportSections() {
        List<DebugReportExport.Section> exported = new ArrayList<>();
        String heading = null;
        DebugReportExport.Category category = DebugReportExport.Category.CORE;
        List<String> lines = new ArrayList<>();
        for (Row row : rows) {
            if (row instanceof Row.Section section) {
                if (heading != null) {
                    trimTrailingBlankLines(lines);
                    exported.add(new DebugReportExport.Section(heading, category, lines));
                }
                heading = section.title();
                category = section.category();
                lines = new ArrayList<>();
            } else if (heading != null) {
                lines.add(rowAsPlainText(row));
            }
        }
        if (heading != null) {
            trimTrailingBlankLines(lines);
            exported.add(new DebugReportExport.Section(heading, category, lines));
        }
        return List.copyOf(exported);
    }

    private static void trimTrailingBlankLines(List<String> lines) {
        while (!lines.isEmpty() && lines.getLast().isBlank()) lines.removeLast();
    }


    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horiz, double vert) {
        if (mouseX >= sidebarX1 && mouseX <= sidebarX2
                && mouseY >= sidebarContentTop && mouseY <= mainBottom
                && !sections.isEmpty()) {
            int maxSidebarScroll = Math.max(0, sections.size() - sidebarVisibleRows);
            sidebarScrollRows = Mth.clamp(
                    sidebarScrollRows - (int) (vert * SCROLL_ROWS_PER_NOTCH),
                    0, maxSidebarScroll);
            return true;
        }
        if (mouseX >= mainX1 && mouseX <= mainX2 && mouseY >= mainTop && mouseY <= mainBottom
                && !rows.isEmpty()) {
            int maxScroll = Math.max(0, rows.size() - visibleRowCount);
            scrollRows = Mth.clamp(scrollRows - (int) (vert * SCROLL_ROWS_PER_NOTCH), 0, maxScroll);
            syncSelectedSectionWithScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horiz, vert);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || sections.isEmpty()) return false;

        double mx = event.x();
        double my = event.y();
        if (mx < sidebarX1 || mx > sidebarX2 || my < sidebarContentTop) return false;

        int rowIdx = sidebarScrollRows + (int) ((my - sidebarContentTop) / ROW_H);
        if (rowIdx < 0 || rowIdx >= sections.size()) return false;
        jumpToSection(rowIdx);
        return true;
    }

    private void jumpToSection(int idx) {
        selectedSection = idx;
        int maxScroll = Math.max(0, rows.size() - visibleRowCount);
        scrollRows = Mth.clamp(sections.get(idx).rowIndex(), 0, maxScroll);
        ensureSelectedSidebarVisible();
    }

    private void syncSelectedSectionWithScroll() {
        int best = 0;
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).rowIndex() <= scrollRows) best = i;
            else break;
        }
        selectedSection = best;
        ensureSelectedSidebarVisible();
    }

    private void ensureSelectedSidebarVisible() {
        if (sidebarVisibleRows <= 0) return;
        if (selectedSection < sidebarScrollRows) {
            sidebarScrollRows = selectedSection;
        } else if (selectedSection >= sidebarScrollRows + sidebarVisibleRows) {
            sidebarScrollRows = selectedSection - sidebarVisibleRows + 1;
        }
        sidebarScrollRows = Mth.clamp(sidebarScrollRows, 0,
                Math.max(0, sections.size() - sidebarVisibleRows));
    }


    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);

        if (copyFeedbackUntil != 0 && System.currentTimeMillis() > copyFeedbackUntil) {
            copyFeedbackUntil = 0;
            if (copyButton != null) {
                copyButton.setMessage(Component.translatable(
                        "waypointer.screen.debug.copy_report"));
            }
        }

        g.text(font, getTitle(), PAD_OUTER, PAD_OUTER, TEXT, false);

        int top = PAD_OUTER + 10 + GAP_SECTION;
        int bottom = height - FOOTER_H - GAP_SECTION;

        this.sidebarX1 = PAD_OUTER;
        this.sidebarX2 = sidebarX1 + debugSidebarWidth(width);
        this.mainX1 = sidebarX2 + GAP_SECTION;
        this.mainX2 = width - PAD_OUTER;
        this.mainTop = top;
        this.mainBottom = bottom;

        renderSidebar(g, sidebarX1, top, sidebarX2, bottom, mouseX, mouseY);
        renderMain(g, mainX1, top, mainX2, bottom);
    }

    static int debugSidebarWidth(int screenWidth) {
        int available = Math.max(0, screenWidth - PAD_OUTER * 2 - GAP_SECTION);
        return Math.min(available, Math.max(80,
                Math.min(DEBUG_SIDEBAR_W, available - DEBUG_MAIN_MIN_W)));
    }


    private void renderSidebar(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2,
                                int mouseX, int mouseY) {
        g.fill(x1, y1, x2, y2, SURFACE);
        g.fill(x2, y1, x2 + 1, y2, BORDER);

        int labelY = y1 + 10;
        g.text(font, Component.translatable("waypointer.screen.debug.report"),
                x1 + GAP, labelY, TEXT_DIM, false);
        this.sidebarContentTop = labelY + 14;

        if (sections.isEmpty()) {
            g.text(font, Component.translatable(debug == null
                            ? "waypointer.screen.debug.no_data"
                            : "waypointer.screen.debug.empty"),
                    x1 + GAP, sidebarContentTop + 4, TEXT_MUTED, false);
            return;
        }

        sidebarVisibleRows = Math.max(1, (y2 - sidebarContentTop) / ROW_H);
        sidebarScrollRows = Mth.clamp(sidebarScrollRows, 0,
                Math.max(0, sections.size() - sidebarVisibleRows));
        int rowY = sidebarContentTop;
        int end = Math.min(sections.size(), sidebarScrollRows + sidebarVisibleRows);
        for (int i = sidebarScrollRows; i < end; i++, rowY += ROW_H) {

            SectionAnchor s = sections.get(i);
            boolean selected = i == selectedSection;
            boolean hovered = mouseX >= x1 && mouseX <= x2
                    && mouseY >= rowY && mouseY <= rowY + ROW_H;
            drawSidebarRow(g, x1, rowY, x2, s, selected, hovered);
        }
        if (sections.size() > sidebarVisibleRows) {
            drawScrollbar(g, x2 - 4, sidebarContentTop + 2, y2 - 2,
                    sidebarScrollRows, sidebarVisibleRows, sections.size());
        }
    }

    private void drawSidebarRow(GuiGraphicsExtractor g, int x1, int y, int x2,
                                 SectionAnchor s, boolean selected, boolean hovered) {
        int bg = selected ? SELECTED : hovered ? HOVER : 0;
        if (bg != 0) g.fill(x1, y, x2, y + ROW_H, bg);
        if (selected) g.fill(x1, y, x1 + 2, y + ROW_H, ACCENT);

        int textColor = selected ? TEXT : TEXT_DIM;
        String shown = font.plainSubstrByWidth(s.label(),
                Math.max(0, x2 - x1 - GAP * 2 - 4));
        g.text(font, shown, x1 + GAP + 2, y + 6, textColor, false);
    }


    private void renderMain(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, SURFACE_SUBTLE);

        if (lastError != null) {
            renderError(g, x1, y1, x2, y2);
            this.visibleRowCount = 0;
            return;
        }
        if (rows.isEmpty()) {
            renderEmpty(g, x1, y1, x2, y2);
            this.visibleRowCount = 0;
            return;
        }

        int lineH = font.lineHeight + 1;
        int innerX = x1 + GAP + GAP_TIGHT;
        int innerTop = y1 + 6;
        int innerH = y2 - y1 - 12;
        this.visibleRowCount = Math.max(1, innerH / lineH);

        int maxScroll = Math.max(0, rows.size() - visibleRowCount);
        scrollRows = Mth.clamp(scrollRows, 0, maxScroll);
        int start = scrollRows;
        int end = Math.min(rows.size(), start + visibleRowCount);

        g.enableScissor(x1 + 1, y1 + 1, x2 - 1, y2 - 1);
        int y = innerTop;
        for (int i = start; i < end; i++, y += lineH) {
            drawRow(g, rows.get(i), innerX, y, x2 - GAP);
        }
        g.disableScissor();

        if (rows.size() > visibleRowCount) {
            drawScrollbar(g, x2 - 4, y1 + 4, y2 - 4, start, visibleRowCount, rows.size());
        }
    }

    private void drawRow(GuiGraphicsExtractor g, Row row, int x, int y, int xEnd) {
        switch (row) {
            case Row.Section s -> {
                g.text(font, s.title(), x, y, ACCENT, false);
                int lineX = x + font.width(s.title()) + GAP;
                if (lineX < xEnd) g.fill(lineX, y + 5, xEnd, y + 6, BORDER);
            }
            case Row.KV kv -> {
                drawKey(g, kv.key(), x, y);
                g.text(font, kv.value(), x + KEY_COL_W, y,
                        valueColor(kv.key(), kv.value()), false);
            }
            case Row.KVDim kv -> {
                drawKey(g, kv.key(), x, y);
                g.text(font, kv.value(), x + KEY_COL_W, y, TEXT_DIM, false);
            }
            case Row.KVWarn kv -> {
                drawKey(g, kv.key(), x, y);
                g.text(font, kv.value(), x + KEY_COL_W, y, WARN_TONE, false);
            }
            case Row.KVStatus kv -> {
                drawKey(g, kv.key(), x, y);
                g.text(font, kv.value(), x + KEY_COL_W, y, kv.color(), false);
            }
            case Row.Bit b -> {
                g.text(font, "bit " + b.bit(), x, y, TEXT_DIM, false);
                g.text(font, b.label(), x + BIT_LABEL_OFFSET, y, KEYWORD_TONE, false);
                g.text(font, b.set() ? "true" : "false", x + KEY_COL_W, y,
                        b.set() ? SUCCESS_TONE : TEXT_MUTED, false);
            }
            case Row.BitNote n -> g.text(font, n.text(), x, y, TEXT_MUTED, false);
            case Row.PoolEntry p -> {
                g.text(font, "[" + p.index() + "]", x, y, NUMBER_TONE, false);
                String content = p.text().isEmpty() ? "(empty)" : p.text();
                g.text(font, content, x + POOL_CONTENT_OFFSET, y,
                        p.text().isEmpty() ? TEXT_MUTED : STRING_TONE, false);
            }
            case Row.WP wp -> drawWaypointRow(g, wp.wp(), x, y, xEnd);
            case Row.Code c -> {
                drawKey(g, c.key(), x, y);
                String suffix = "  (" + c.code().length() + " characters)";
                int room = Math.max(20, xEnd - x - KEY_COL_W - font.width(suffix));
                g.text(font, GuiTokens.ellipsize(font, c.code(), room) + suffix, x + KEY_COL_W, y, STRING_TONE, false);
            }
            case Row.Blank ignored -> { }
        }
    }

    private void drawKey(GuiGraphicsExtractor g, String key, int x, int y) {
        String shown = key;
        while (font.width(shown) > KEY_COL_W - GAP && shown.length() > 3) {
            shown = shown.substring(0, shown.length() - 4) + "...";
        }
        g.text(font, shown, x, y, TEXT_DIM, false);
    }

    private static int valueColor(String key, String value) {
        String lowerKey = key.toLowerCase(Locale.ROOT);
        String lowerValue = value.toLowerCase(Locale.ROOT);

        if (lowerValue.equals("on") || lowerValue.equals("enabled")
                || lowerValue.equals("true") || lowerValue.equals("unlimited")) {
            return SUCCESS_TONE;
        }
        if (lowerValue.equals("off") || lowerValue.equals("disabled")
                || lowerValue.equals("false") || lowerValue.equals("(none)")) {
            return TEXT_MUTED;
        }
        if (lowerValue.startsWith("0x") || lowerValue.contains("  0b")
                || lowerKey.contains("byte") || lowerKey.contains("flags")) {
            return HEX_TONE;
        }
        if (lowerValue.startsWith("\"") || lowerValue.startsWith("(")) {
            return STRING_TONE;
        }
        if (!value.isEmpty() && Character.isDigit(value.charAt(0))) {
            return NUMBER_TONE;
        }
        if (lowerKey.contains("mode") || lowerKey.contains("zone")) {
            return KEYWORD_TONE;
        }
        return TEXT;
    }

    private void drawWaypointRow(GuiGraphicsExtractor g, DecodeDebug.WaypointDebug wp,
                                  int x, int y, int xEnd) {
        int xIdx    = x;
        int xCoords = x + 20;
        int xFlags  = x + 20 + 120;
        int xSwatch = x + 20 + 120 + 56;
        int xHex    = xSwatch + 10;
        int xExtras = xHex + 58;

        g.text(font, "#" + wp.index(), xIdx, y, NUMBER_TONE, false);

        String coords = String.format(Locale.ROOT, "%d, %d, %d", wp.x(), wp.y(), wp.z());
        g.text(font, coords, xCoords, y, NUMBER_TONE, false);

        g.text(font, shortByte(wp.wpFlagsByte()), xFlags, y, HEX_TONE, false);

        if (wp.hasColor()) {
            int swatchColor = 0xFF000000 | (wp.color() & 0xFFFFFF);
            g.fill(xSwatch, y + 1, xSwatch + 7, y + 8, swatchColor);
            g.text(font, String.format(Locale.ROOT, "#%06X", wp.color() & 0xFFFFFF),
                    xHex, y, HEX_TONE, false);
        }

        int cx = xExtras;
        if (wp.hasName()) {
            String name = "\"" + wp.name() + "\"";
            g.text(font, name, cx, y, STRING_TONE, false);
            cx += font.width(name) + GAP;
        }
        if (wp.hasRadius() && cx < xEnd) {
            String r = "r=" + formatRadius(wp.customRadius());
            g.text(font, r, cx, y, NUMBER_TONE, false);
            cx += font.width(r) + GAP;
        }
        if (wp.extended() && cx < xEnd) {
            g.text(font, "ext=" + formatIntHex(wp.extendedFlags()), cx, y, HEX_TONE, false);
        }
    }

    private void renderEmpty(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        String a = Component.translatable(
                "waypointer.screen.debug.payload.empty").getString();
        String b = Component.translatable(
                "waypointer.screen.debug.payload.empty_hint",
                WaypointCodec.MAGIC).getString();
        int cy = y1 + (y2 - y1) / 2 - 8;
        int ax = x1 + ((x2 - x1) - font.width(a)) / 2;
        int bx = x1 + ((x2 - x1) - font.width(b)) / 2;
        g.text(font, a, ax, cy, TEXT, false);
        g.text(font, b, bx, cy + 14, TEXT_DIM, false);
    }

    private void renderError(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        String[] lines = lastError.split("\n");
        int lineH = font.lineHeight + 2;
        int totalH = lines.length * lineH;
        int cy = y1 + (y2 - y1 - totalH) / 2;
        for (int i = 0; i < lines.length; i++) {
            int tw = font.width(lines[i]);
            int tx = x1 + ((x2 - x1) - tw) / 2;
            g.text(font, lines[i], tx, cy + i * lineH, i == 0 ? ERROR_TONE : TEXT_DIM, false);
        }
    }

    private static void drawScrollbar(GuiGraphicsExtractor g, int x, int y1, int y2,
                                       int start, int visible, int total) {
        int trackH = y2 - y1;
        int thumbH = Math.max(8, (int) ((double) visible / total * trackH));
        int thumbY = y1 + (int) ((double) start / Math.max(1, total - visible) * (trackH - thumbH));
        g.fill(x, y1, x + 2, y2, 0x30FFFFFF);
        g.fill(x, thumbY, x + 2, thumbY + thumbH, 0xC0FFFFFF);
    }


    private static void buildReport(DecodeDebug d, List<Row> rows, List<SectionAnchor> sections) {
        addSection(rows, sections, "Codec Pipeline", null,
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        rows.add(new Row.KV("Input",       d.inputChars() + " chars"));
        rows.add(new Row.KVDim("Prefix",   d.magic()));
        rows.add(new Row.KV("Payload",     d.payloadChars() + " chars"));
        rows.add(new Row.KVDim("Encoding", d.textEncoding()));
        rows.add(new Row.KV("Compressed",  d.compressedBytes() + " bytes"));
        rows.add(new Row.KV("Raw body",    d.rawBodyBytes() + " bytes"));
        rows.add(new Row.KV("Density",     String.format(Locale.ROOT, "%.2f chars / raw byte", d.charsPerRawByte())));
        rows.add(new Row.KV("Decode time", formatNanos(d.decodeNanos())));

        addSection(rows, sections, "Codec Header", shortByte(d.headerByte()),
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        rows.add(new Row.KV("Byte",    formatByteFull(d.headerByte())));
        rows.add(new Row.KV("Version", "v" + d.version() + " (bits 0..3)"));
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
            rows.add(new Row.BitNote("bits 4-6  content kind = " + contentKind
                    + " (" + contentKindName + ")"));
            rows.add(new Row.Bit(4, "contentKind bit 0", (contentKind & 0b001) != 0));
            rows.add(new Row.Bit(5, "contentKind bit 1", (contentKind & 0b010) != 0));
            rows.add(new Row.Bit(6, "contentKind bit 2", (contentKind & 0b100) != 0));
            rows.add(new Row.Bit(7, "hasLabel", d.hasLabel()));
        } else {
            rows.add(new Row.Bit(4, "includesNames", d.includesNames()));
            rows.add(new Row.Bit(5, "hasLabel",      d.hasLabel()));
            rows.add(new Row.Bit(6, "anonymous",     d.reservedBit6()));
            rows.add(new Row.Bit(7, "reserved",      d.reservedBit7()));
        }
        if (d.hasLabel()) {
            String shown = d.label().isEmpty() ? "(empty after sanitize)" : "\"" + d.label() + "\"";
            rows.add(new Row.KV("Label", shown));
        }

        String poolSub = d.stringPool().size() + (d.stringPool().size() == 1 ? " entry" : " entries");
        addSection(rows, sections, "Codec String Pool", poolSub,
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        for (int i = 0; i < d.stringPool().size(); i++) {
            rows.add(new Row.PoolEntry(i, d.stringPool().get(i)));
        }

        for (DecodeDebug.GroupDebug gd : d.groups()) {
            String subtitle = gd.name().isEmpty() ? "(unnamed)" : gd.name();
            addSection(rows, sections, "Codec Group " + gd.index(), subtitle,
                    DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
            WaypointGroup decodedGroup = d.decodedGroups().get(gd.index());

            rows.add(new Row.KV("Zone",          gd.zoneId().isEmpty() ? "(none)" : gd.zoneId()));
            if (gd.groupFlagsByte() < 0) {
                rows.add(new Row.KV("Group flags", "n/a (compact layout)"));
                rows.add(new Row.KV("Coordinate model", gd.coordMode()));
            } else {
                rows.add(new Row.KV("Group flags", formatByteFull(gd.groupFlagsByte())));
                rows.add(new Row.Bit(0, d.version() == 2 ? "enabled" : "bodyless",
                        d.version() == 2 ? gd.enabled() : (gd.groupFlagsByte() & 1) != 0));
                rows.add(new Row.Bit(1, "gradientAuto", gd.gradientAuto()));
                rows.add(new Row.Bit(2, "loadSequence", gd.loadSequence()));
                rows.add(new Row.Bit(3, "customRadius", gd.customRadius()));
                rows.add(new Row.BitNote("bits 4-5  coord mode = " + gd.coordMode()
                        + " (ord " + gd.coordModeOrdinal() + ")"));
                if (d.version() >= 5) {
                    rows.add(new Row.Bit(6, "coordMode bit 2", (gd.groupFlagsByte() & 0x40) != 0));
                }
                if (d.version() == 9) {
                    rows.add(new Row.Bit(7, "persistentMeta", (gd.groupFlagsByte() & 0x80) != 0));
                }
            }
            rows.add(new Row.KV("Gradient mode", decodedGroup.gradientMode().name()));
            rows.add(new Row.KV("Skip ahead", String.valueOf(decodedGroup.skipAheadEnabled())));
            rows.add(new Row.KV("Static color", String.format(Locale.ROOT, "#%06X",
                    decodedGroup.staticColor() & 0xFFFFFF)));
            rows.add(new Row.KV("Gradient colors", String.format(Locale.ROOT, "#%06X -> #%06X",
                    decodedGroup.gradientStartColor() & 0xFFFFFF,
                    decodedGroup.gradientEndColor() & 0xFFFFFF)));
            rows.add(new Row.KV("Default radius", formatRadius(gd.defaultRadius())));
            rows.add(new Row.KV("Current index",  String.valueOf(gd.currentIndex())));
            rows.add(new Row.KV("Point count",    String.valueOf(gd.pointCount())));
            if (gd.coordBlockBytes() < 0) {
                rows.add(new Row.KV("Compact payload", gd.bodyBlockBytes() + " bytes"));
            } else {
                rows.add(new Row.KV("Coord bytes", gd.coordBlockBytes() + " (" + gd.coordMode() + ")"));
                rows.add(new Row.KV("Body bytes", String.valueOf(gd.bodyBlockBytes())));
            }

            if (!gd.waypoints().isEmpty()) {
                rows.add(new Row.Blank());
                for (DecodeDebug.WaypointDebug wp : gd.waypoints()) {
                    rows.add(new Row.WP(wp));
                }
            }
        }
    }

    private static void buildCodecClipboardReport(List<Row> rows,
                                                  List<SectionAnchor> sections,
                                                  String message) {
        addSection(rows, sections, "Codec Clipboard", "not loaded",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        rows.add(new Row.KVWarn("Status", message));
        rows.add(new Row.KVDim("Hint", "Copy a Waypointer export and hit Refresh."));
    }

    private static void buildDungeonDiagnosticsReport(DebugSignals.DungeonDebugSnapshot snapshot,
                                                     List<Row> rows,
                                                     List<SectionAnchor> sections) {
        DungeonStateTracker.DebugSnapshot tracker = snapshot == null ? null : snapshot.tracker;
        addSection(rows, sections, "Dungeon Overview",
                tracker == null ? "not installed" : tracker.roomName,
                DebugReportExport.Category.SERVER_CONTEXT);
        rows.add(new Row.KVDim("Config", DebugSignals.dungeonConfigLine()));
        rows.add(new Row.KVDim("Zone source", "Scoreboard sidebar"));
        if (tracker == null) {
            rows.add(new Row.KVWarn("Tracker", "Dungeon tracker is not installed."));
        } else {
            rows.add(new Row.KV("In dungeon", String.valueOf(tracker.inDungeon)));
            rows.add(new Row.KV("Room", tracker.roomPresent ? tracker.roomName : "(none)"));
            rows.add(new Row.KV("Room id", tracker.roomId));
            rows.add(new Row.KV("Confidence", DebugSignals.detectionConfidenceLabel(tracker.confidence)));
            rows.add(new Row.KV("Type/shape", tracker.roomType + " / " + tracker.roomShape));
            rows.add(new Row.KV("Direction", tracker.roomDirection
                    + " effective=" + tracker.effectiveDirection
                    + " override=" + tracker.directionOverride));
            rows.add(new Row.KV("Corner", tracker.physicalCornerX + ", " + tracker.physicalCornerZ));
            rows.add(new Row.KV("Segments", formatSegments(tracker.roomSegments)));
        }

        addSection(rows, sections, "Room Detection", tracker == null ? "unavailable" : tracker.lastScanStage,
                DebugReportExport.Category.SERVER_CONTEXT);
        if (tracker == null) {
            rows.add(new Row.KVWarn("Unavailable", "No tracker snapshot is available."));
        } else {
            rows.add(new Row.KV("Last scan", tracker.lastScanStage + " -> " + tracker.lastScanResult));
            rows.add(new Row.KVDim("Scan age", formatAge(tracker.lastScanAtMillis)));
            rows.add(new Row.KV("Scan time", formatNanos(tracker.lastScanDurationNanos)));
            rows.add(new Row.KV("Player segment", formatSegment(tracker.lastPlayerSegment)));
            rows.add(new Row.KV("Core signature", formatCoreSignature(tracker.lastPlayerSegmentSignature)));
            rows.add(new Row.KV("Matched room", tracker.lastMatchedRoomName + " (" + tracker.lastMatchedRoomId + ")"));
            rows.add(new Row.KV("Matched pieces", String.valueOf(tracker.lastMatchedComponentCount)));
            rows.add(new Row.KV("Room cache", tracker.knownRoomCacheSize + " segment entries"));
            rows.add(new Row.KV("Core cache", tracker.coreSignatureCacheSize + " segment signatures"));
            rows.add(new Row.KVDim("Scoreboard text", DebugSignals.scoreboardLine()));
            rows.add(new Row.KVDim("Tab text", DebugSignals.tabListLine()));
        }

        DungeonRoomZoneBridge.DebugSnapshot bridge = snapshot == null ? null : snapshot.bridge;
        addSection(rows, sections, "Zone Bridge", bridge == null ? "unavailable" : bridge.lastAction,
                DebugReportExport.Category.SERVER_CONTEXT);
        if (bridge == null) {
            rows.add(new Row.KVWarn("Unavailable", "No bridge snapshot is available."));
        } else {
            rows.add(new Row.KV("Installed", String.valueOf(bridge.installed)));
            rows.add(new Row.KV("Current zone", bridge.currentZone));
            rows.add(new Row.KV("Last broad", bridge.lastBroadZone));
            rows.add(new Row.KV("Applying room", String.valueOf(bridge.applyingRoomZone)));
            rows.add(new Row.KV("Action", bridge.lastAction));
            rows.add(new Row.KVDim("Reason", bridge.lastReason));
            rows.add(new Row.KVDim("Line", bridge.line));
        }

    }

    private static void buildPerformanceReport(PerformanceStats stats,
                                                WaypointerConfig config,
                                                List<Row> rows,
                                                List<SectionAnchor> sections) {
        addSection(rows, sections, "Performance Snapshot", null);
        rows.add(new Row.KV("Captured", stats.capturedAt().toString()));
        rows.add(new Row.KVDim("Meaning", "counts before camera/distance culling unless noted"));

        addSection(rows, sections, "Route Library", stats.totalWaypoints() + " pts",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        rows.add(new Row.KV("Groups", stats.totalGroups() + " total, "
                + stats.enabledGroups() + " enabled, " + stats.tempGroups() + " temp"));
        rows.add(new Row.KV("Zones", stats.knownZoneCount() + " known"));
        rows.add(new Row.KV("Waypoints", stats.totalWaypoints() + " total, "
                + stats.tempWaypoints() + " temp"));
        rows.add(new Row.KV("Load modes", stats.staticGroups() + " static groups, "
                + stats.sequenceGroups() + " sequence groups"));
        rows.add(new Row.KV("Largest group", groupSummary(stats.largestGroup())));

        addSection(rows, sections, "Active Zone", stats.activeGroups() + " groups",
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        rows.add(new Row.KV("Active points", stats.activeWaypoints() + " total"));
        rows.add(new Row.KV("Static points", String.valueOf(stats.activeStaticWaypoints())));
        rows.add(new Row.KV("Sequence points", String.valueOf(stats.activeSequenceWaypoints())));
        rows.add(new Row.KV("Renderable", stats.activeVisibleWaypoints() + " waypoint slots"));
        rows.add(new Row.KV("Label candidates", stats.activeLabelCandidates() + " before budget"));
        rows.add(new Row.KV("Largest active", groupSummary(stats.largestActiveGroup())));

        addSection(rows, sections, "Render Estimate", null,
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        rows.add(new Row.KV("Box style", config.boxStyle().name()));
        rows.add(new Row.KV("Beacon mode", config.beaconBeamMode().name()));
        rows.add(new Row.KV("Line vertices", String.valueOf(stats.estimatedLineBoxVertices())));
        rows.add(new Row.KV("Fill vertices", String.valueOf(stats.estimatedFillBoxVertices())));
        rows.add(new Row.KV("Beam vertices", String.valueOf(stats.estimatedBeamVertices())));
        rows.add(new Row.KV("Label budget", config.maxWaypointLabels() == 0
                ? "unlimited" : String.valueOf(config.maxWaypointLabels())));
        rows.add(new Row.KV("Static distance", config.maxStaticWaypointRenderDistance() <= 0.0
                ? "unlimited" : String.format(Locale.ROOT, "%.1f blocks",
                config.maxStaticWaypointRenderDistance())));

        addSection(rows, sections, "Tick Estimate", null,
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        rows.add(new Row.KV("Proximity visits", stats.estimatedProximityIndexVisitsPerTick()
                + " nearby candidates/tick"));
        rows.add(new Row.KVDim("Skip-ahead", config.skipAheadMechanicEnabled() ? "enabled" : "disabled"));
        rows.add(new Row.KVDim("Static reached hide",
                config.hideReachedStaticWaypointsUntilCycleComplete() ? "enabled" : "disabled"));

        addSection(rows, sections, "Config Toggles", null,
                DebugReportExport.Category.SETTINGS_AND_CHANGES);
        rows.add(new Row.KV("Names", config.showWaypointNames() ? "on" : "off"));
        rows.add(new Row.KV("Distances", config.showWaypointDistances() ? "on" : "off"));
        rows.add(new Row.KV("Backdrop", config.showLabelBackdrop() ? "on" : "off"));
        rows.add(new Row.KV("Tracer", config.showTracer() ? "on" : "off"));
        rows.add(new Row.KV("Hide static tracer", config.hideTracerOnStaticRoutes() ? "on" : "off"));

        addSection(rows, sections, "Active Groups", String.valueOf(stats.activeGroupStats().size()),
                DebugReportExport.Category.ROUTES_AND_WAYPOINTS);
        if (stats.activeGroupStats().isEmpty()) {
            rows.add(new Row.KVDim("None", "No active groups in the current zone."));
            return;
        }
        for (PerformanceStats.GroupStats group : stats.activeGroupStats()) {
            rows.add(new Row.KV(shortGroupName(group),
                    group.waypoints() + " pts, "
                            + group.renderableWaypoints() + " renderable, "
                            + group.labelCandidates() + " labels, "
                            + group.proximityIndexVisitsPerTick() + " tick candidates, "
                            + group.loadMode().toLowerCase(Locale.ROOT)));
        }
    }

    private static void addSection(List<Row> rows, List<SectionAnchor> sections,
                                    String label, String subtitle) {
        addSection(rows, sections, label, subtitle, DebugReportExport.Category.CORE);
    }

    private static void addSection(List<Row> rows, List<SectionAnchor> sections,
                                   String label, String subtitle,
                                   DebugReportExport.Category category) {
        if (!rows.isEmpty()) rows.add(new Row.Blank());
        sections.add(new SectionAnchor(sidebarSectionLabel(label), rows.size()));
        rows.add(new Row.Section(label, category));
    }

    static String sidebarSectionLabel(String label) {
        if (label == null) return "";
        String unavailableSuffix = " (Unavailable)";
        boolean unavailable = label.endsWith(unavailableSuffix);
        String base = unavailable
                ? label.substring(0, label.length() - unavailableSuffix.length())
                : label;
        String concise = switch (base) {
            case "Troubleshooting Report" -> "Summary";
            case "Active Mods and Versions" -> "Mods";
            case "Server, Player, and Location" -> "Server & location";
            case "Storage Health" -> "Storage";
            case "Performance Snapshot" -> "Performance";
            case "All Settings" -> "Settings";
            case "Tracer and Dungeon Path Settings" -> "Tracers & paths";
            case "Dungeon Entry Path Outcomes" -> "Dungeon paths";
            case "Active Routes and Waypoints" -> "Active routes";
            case "Saved Route Inventory" -> "Saved routes";
            case "Recent Import Failures" -> "Import failures";
            case "Community Route Failures" -> "Community failures";
            case "Compression and Zlib" -> "Zlib";
            case "Dungeon Overview" -> "Dungeon";
            case "Built-in Dungeon Secret Progress" -> "Secret progress";
            case "Recent Settings Changes" -> "Recent changes";
            case "Recent Logs and Activity" -> "Recent activity";
            case "Codec Clipboard" -> "Codec";
            default -> base;
        };
        return unavailable ? concise + " unavailable" : concise;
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
        return "hash=" + signature.hash()
                + ", topY=" + signature.topY()
                + ", samples=" + signature.sampleCount();
    }

    private static String formatAge(long timestampMillis) {
        if (timestampMillis <= 0L) return "(never)";
        long ageMillis = Math.max(0L, System.currentTimeMillis() - timestampMillis);
        if (ageMillis < 1_000L) return ageMillis + " ms ago";
        return String.format(Locale.ROOT, "%.1f s ago", ageMillis / 1_000.0);
    }

    private static String rowAsPlainText(Row row) {
        return switch (row) {
            case Row.Section s -> "== " + s.title() + " ==";
            case Row.KV kv -> String.format(Locale.ROOT, "  %-16s %s",
                    oneLine(kv.key()) + ":", oneLine(kv.value()));
            case Row.KVDim kv -> String.format(Locale.ROOT, "  %-16s %s",
                    oneLine(kv.key()) + ":", oneLine(kv.value()));
            case Row.KVWarn kv -> String.format(Locale.ROOT, "  %-16s %s",
                    oneLine(kv.key()) + ":", oneLine(kv.value()));
            case Row.KVStatus kv -> String.format(Locale.ROOT, "  %-16s %s",
                    oneLine(kv.key()) + ":", oneLine(kv.value()));
            case Row.Bit b -> String.format(Locale.ROOT, "    bit %d  %-17s = %s",
                    b.bit(), oneLine(b.label()), b.set() ? "true" : "false");
            case Row.BitNote n -> "    " + oneLine(n.text());
            case Row.PoolEntry p -> String.format(Locale.ROOT, "  [%d] %s",
                    p.index(), p.text().isEmpty() ? "\"\"" : "\"" + oneLine(p.text()) + "\"");
            case Row.WP wp -> formatWaypointPlain(wp.wp());
            case Row.Code c -> String.format(Locale.ROOT, "  %-16s %s", oneLine(c.key()) + ":", c.code());
            case Row.Blank ignored -> "";
        };
    }

    private static String groupSummary(PerformanceStats.GroupStats group) {
        if (group == null) return "(none)";
        return oneLine(shortGroupName(group)) + ": " + group.waypoints()
                + " pts, " + group.loadMode().toLowerCase(Locale.ROOT);
    }

    private static String shortGroupName(PerformanceStats.GroupStats group) {
        String name = group.name() == null || group.name().isBlank()
                ? "(unnamed)"
                : group.name();
        if (name.length() <= 28) return name;
        return name.substring(0, 25) + "...";
    }

    private static String formatWaypointPlain(DecodeDebug.WaypointDebug wp) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "  #%-2d (%6d,%4d,%6d)  flags=%s",
                wp.index(), wp.x(), wp.y(), wp.z(), formatByteFull(wp.wpFlagsByte())));
        if (wp.hasName())   sb.append("  name=\"").append(oneLine(wp.name())).append('"');
        if (wp.hasColor())  sb.append(String.format(Locale.ROOT, "  color=#%06X", wp.color() & 0xFFFFFF));
        if (wp.hasRadius()) sb.append("  r=").append(formatRadius(wp.customRadius()));
        if (wp.extended())  sb.append("  ext=").append(formatIntHex(wp.extendedFlags()));
        return sb.toString();
    }

    private static String shortByte(int byteValue) {
        return String.format(Locale.ROOT, "0x%02X", byteValue & 0xFF);
    }

    private static String formatByteFull(int byteValue) {
        int b = byteValue & 0xFF;
        String bin = String.format(Locale.ROOT, "%8s", Integer.toBinaryString(b)).replace(' ', '0');
        return String.format(Locale.ROOT, "0x%02X  0b%s", b, bin);
    }

    private static String formatRadius(double radius) {
        return Double.toString(radius);
    }

    private static String formatIntHex(int value) {
        return String.format(Locale.ROOT, "0x%08X", value);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        double kib = bytes / 1024.0;
        if (kib < 1024.0) return String.format(Locale.ROOT, "%.1f KiB", kib);
        double mib = kib / 1024.0;
        if (mib < 1024.0) return String.format(Locale.ROOT, "%.1f MiB", mib);
        return String.format(Locale.ROOT, "%.2f GiB", mib / 1024.0);
    }

    private static String formatNanos(long nanos) {
        if (nanos < 1_000)              return nanos + " ns";
        if (nanos < 1_000_000)          return String.format(Locale.ROOT, "%.1f us", nanos / 1_000.0);
        if (nanos < 1_000_000_000L)     return String.format(Locale.ROOT, "%.2f ms", nanos / 1_000_000.0);
        return String.format(Locale.ROOT, "%.2f s", nanos / 1_000_000_000.0);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() { MinecraftCompat.setScreen(minecraft, parent); }

    @Override
    public void removed() {
        RenderDiagnostics.setDetailedCaptureEnabled(false);
        super.removed();
    }
}
