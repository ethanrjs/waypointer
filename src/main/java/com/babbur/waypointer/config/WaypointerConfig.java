package com.babbur.waypointer.config;


import com.babbur.waypointer.util.AsyncSaver;
import com.babbur.waypointer.util.FileMoves;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import com.google.gson.annotations.SerializedName;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointStyle;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.core.SequenceVisibility;
import com.babbur.waypointer.crystal.CrystalHollowsStructure;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import java.util.regex.Pattern;

import static com.babbur.waypointer.util.MathUtil.clamp;

public final class WaypointerConfig implements ResolvedStyle {

    public enum BoxStyle { OUTLINED, FILLED, FILLED_OUTLINED, PAINT }

    public enum BeaconBeamMode { OFF, CURRENT, ALL_VISIBLE }

    public enum EtherwarpAlignmentSound {
        OFF(""), EXPERIENCE("entity.experience_orb.pickup"), PLING("block.note_block.pling"), BELL("block.bell.use");

        private final String id;
        EtherwarpAlignmentSound(String id) { this.id = id; }
        public String id() { return id; }
    }

    private static final String FILE_NAME = "config.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final double DEFAULT_EDIT_MODE_PLACEMENT_REACH = 5.0;
    public static final double MIN_EDIT_MODE_PLACEMENT_REACH = 1.0;
    public static final double MAX_EDIT_MODE_PLACEMENT_REACH = 64.0;
    public static final String CUSTOM_ICON_PREFIX = "CUSTOM:";
    public static final int CUSTOM_ICON_SIZE = 9;
    private static final Set<String> BUILT_IN_ICONS = Set.of("NONE", "DIAMOND", "CIRCLE", "SQUARE", "STAR");
    private static final Pattern CUSTOM_ICON = Pattern.compile(
            "CUSTOM:[01]{" + (CUSTOM_ICON_SIZE * CUSTOM_ICON_SIZE) + "}");
    private static final int CONFIG_SCHEMA_VERSION = 9;
    private static final int TEMP_DURATION_MIN_SECONDS = 1;
    private static final int TEMP_DURATION_MAX_SECONDS = 24 * 60 * 60;
    private static final int SECONDS_PER_MINUTE = 60;
    private static final int MAX_STYLE_KEY_LENGTH = 80;
    private static final int MAX_RESOLVED_STYLES = 1024;
    private static final long SAVE_DEBOUNCE_MS = 500L;
    private static final int READ_ATTEMPTS = 3;
    private static final long READ_RETRY_MILLIS = 100L;

    /**
     * The range a numeric setting keeps to: setters clamp into it, and getters show a value
     * loaded from a hand-edited file clamped too, or {@code fallback} when it is not a number.
     */
    private record Range(double min, double max, double fallback) {
        double read(double stored) {
            return Double.isFinite(stored) ? clamp(stored, min, max) : fallback;
        }

        double clampValue(double value) {
            return clamp(value, min, max);
        }

        int read(int stored) {
            return clamp(stored, (int) min, (int) max);
        }
    }

    private static final Range ROUTE_RENDER_DISTANCE = new Range(0.0, 100_000.0, 0.0);
    private static final Range ROUTE_LINE_WIDTH = new Range(0.0, 12.0, 0.0);
    private static final Range ROUTE_LINE_OPACITY = new Range(0.0, 1.0, 1.0);
    private static final Range BEACON_WIDTH_SCALE = new Range(0.1, 8.0, 1.0);
    private static final Range BEACON_MOTION_SPEED = new Range(0.0, 5.0, 1.0);
    private static final Range TRACER_CENTER_GAP = new Range(0.0, 200.0, 0.0);
    private static final Range LABEL_BACKDROP_OPACITY = new Range(0.0, 1.0, 1.0);
    private static final Range LABEL_DETAIL_DISTANCE = new Range(0.0, 10_000.0, 16.0);
    private static final Range COMPLETED_WAYPOINT_OPACITY = new Range(0.0, 1.0, 0.25);
    private static final Range CURRENT_WAYPOINT_OPACITY = new Range(0.0, 1.0, 1.0);
    private static final Range UPCOMING_WAYPOINT_OPACITY = new Range(0.0, 1.0, 0.65);
    private static final Range SEQUENCE_CONTEXT_OPACITY = new Range(0.0, 1.0, 0.35);
    private static final Range SEQUENCE_PREVIOUS_OPACITY = new Range(0.0, 1.0, 0.35);
    private static final Range EDIT_MODE_PLACEMENT_REACH = new Range(
            MIN_EDIT_MODE_PLACEMENT_REACH, MAX_EDIT_MODE_PLACEMENT_REACH, DEFAULT_EDIT_MODE_PLACEMENT_REACH);
    private static final Range TRACER_OPACITY = new Range(0.0, 1.0, 0.95);
    private static final Range LINE_THICKNESS = new Range(1.0, 12.0, 3.0);
    private static final Range OUTLINE_THICKNESS = new Range(1.0, 12.0, 5.0);
    private static final Range MARKER_SCALE = new Range(0.25, 3.0, 1.0);
    private static final Range OUTLINE_OPACITY = new Range(0.0, 1.0, 1.0);
    private static final Range BEACON_OPACITY = new Range(0.0, 1.0, 0.33);
    private static final Range LABEL_OPACITY = new Range(0.0, 1.0, 1.0);
    private static final Range LABEL_SCALE = new Range(0.25, 4.0, 1.0);
    private static final Range NEAR_HIDE_RADIUS = new Range(0.5, 100.0, 5.0);
    private static final Range LABEL_MAX_DISTANCE = new Range(0.0, 100_000.0, 0.0);
    private static final Range STATIC_RENDER_DISTANCE = new Range(0.0, Double.MAX_VALUE, 0.0);
    private static final Range MENU_OPACITY = new Range(0.2, 1.0, 1.0);
    private static final Range MINIMAP_SCALE = new Range(0.5, 2.0, 1.0);
    private static final Range MINIMAP_POSITION = new Range(0.0, 1.0, 0.0);
    private static final Range SKIP_FADE_MS = new Range(0, 5000, 0);
    private static final Range MINIMAP_SIZE = new Range(96, 224, 144);
    private static final Range MINIMAP_CORNER = new Range(0, 3, 0);
    private static final Range WAYPOINT_LABEL_COUNT = new Range(0, Integer.MAX_VALUE, 32);

    private Map<String, WaypointStyle> namedStyles = new LinkedHashMap<>();
    private Map<String, WaypointStyle> zoneStyles = new LinkedHashMap<>();
    private String preferredStyleId = "";
    private Map<String, WaypointStyle> crystalHollowsStyles = new LinkedHashMap<>();
    transient boolean resolvedStyleSnapshot;
    /**
     * Recently resolved style stacks; the least recently used one goes once there are too many.
     * Synchronized because a read reorders the map, and readers are not all on one thread.
     */
    final transient Map<List<WaypointStyle>, WaypointerConfig> resolvedStyles = Collections.synchronizedMap(
            new LinkedHashMap<List<WaypointStyle>, WaypointerConfig>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<List<WaypointStyle>, WaypointerConfig> eldest) {
                    return size() > MAX_RESOLVED_STYLES;
                }
            });
    /** Weak keys: a route that is gone (a dungeon room's, a preview's) must not be kept alive by its styles. */
    final transient Map<WaypointGroup, WaypointStyles.GroupStyles> groupStyles =
            Collections.synchronizedMap(new WeakHashMap<>());
    transient volatile int styleGeneration;
    private double routeMinRenderDistance = 0.0;
    private double routeMaxRenderDistance = 0.0;
    private double routeLineWidth = 0.0;
    private double routeLineOpacity = 1.0;
    private double beaconWidthScale = 1.0;
    private double beaconMotionSpeed = 1.0;
    private double tracerCenterGap = 0.0;
    private double labelBackdropOpacity = 1.0;
    private double labelDetailDistance = 16.0;
    private double completedWaypointOpacity = 0.25;
    private double currentWaypointOpacity = 1.0;
    private double upcomingWaypointOpacity = 0.65;
    private double sequenceContextOpacity = 0.35;
    private double sequencePreviousOpacity = 0.35;
    private boolean routeLineDashed;
    private boolean tracerEdgeArrow;
    private boolean labelShowRouteName;
    private boolean labelShowCoordinates;
    private boolean labelDetailOnDemand;
    private boolean preventLabelOverlap;
    private boolean showWaypointRoleBadge;
    private String waypointIcon = "NONE";
    /** The last {@link #waypointIcon} value that passed validation, so getters skip the pattern. */
    private transient String validatedIcon = "NONE";

    private int configSchemaVersion = CONFIG_SCHEMA_VERSION;
    private double defaultReachRadius = Waypoint.DEFAULT_REACH_RADIUS;
    private boolean routesFollowDefaultReachRadius = true;
    private boolean shareCodesWithoutAngleBrackets = false;
    private boolean inWorldLabels = false;
    private boolean inWorldTracers = false;
    private boolean detectHudCaching = true;
    /** Look for a newer Waypointer release when joining a server. Stays on this machine. */
    private boolean updateChecks = true;
    private transient DefaultReachRadiusListener defaultReachRadiusListener;

    private double editModePlacementReach = DEFAULT_EDIT_MODE_PLACEMENT_REACH;
    private boolean resetProgressOnWorldJoin = true;
    private boolean restartRouteWhenComplete = true;
    private boolean showRouteIndicesInGui = false;
    private boolean showRouteIdsInMenus = false;
    private boolean keepSubwaypointsVisibleUntilNextWaypoint = true;
    private boolean allowBackwardProgress = false;

    private int defaultWaypointColor = Waypoint.DEFAULT_COLOR;
    private int[] waypointPainterPalette;
    private int[] waypointPainterDefaultPalette;
    private String waypointPainterDefaultPixels;
    private transient WaypointPaint waypointPainterDefaultPaintCache;
    private int tracerColor = 0x4FE05A;
    private boolean matchTracerToWaypointColor = true;
    private double tracerOpacity = 0.95;
    private double tracerThickness = 3.0;
    private double waypointOutlineThickness = 5.0;
    private boolean renderAntialiasing = true;
    private double waypointMarkerScale = 1.0;
    private double waypointOutlineOpacity = 1.0;
    private boolean matchWaypointOutlineToWaypointColor = true;
    private int waypointOutlineColor = Waypoint.DEFAULT_COLOR;
    private double beaconOpacity = 0.33;
    private boolean showWaypointNames = true;
    private boolean numberUnnamedWaypoints = true;
    private boolean showWaypointDistances = true;
    private boolean showRouteProgress = false;
    private double labelScale = 1.0;
    private boolean labelFollowCameraEffects = true;
    private double labelOpacity = 1.0;
    private int waypointSkipFadeMs;
    private boolean scaleWaypointTextWithDistance = false;
    private boolean matchWaypointTextToWaypointColor = true;
    private int labelTextColor = 0xFFFFFF;
    private boolean labelColorForAllText;
    private int sequencePreviousWaypointCount = SequenceVisibility.DEFAULT.previous();
    private boolean showCurrentSequenceWaypoint = SequenceVisibility.DEFAULT.current();
    private int sequenceNextWaypointCount = SequenceVisibility.DEFAULT.next();
    private boolean colorSequenceWaypointsByRole = false;
    private int sequencePreviousWaypointColor = 0x808080;
    private int sequenceCurrentWaypointColor = Waypoint.DEFAULT_COLOR;
    private int sequenceNextWaypointColor = 0x00BFFF;
    private boolean showTracer = true;
    private boolean dimSequenceContextWaypoints = true;
    private boolean hideTracerOnStaticRoutes = true;
    private boolean hideWaypointsNearPlayer = false;
    private double hideWaypointsNearRadius = 5.0;
    private boolean hideWaypointLabelsNearPlayer = false;
    private double hideWaypointLabelsNearRadius = 5.0;
    private boolean showLabels = true;
    private double labelMaxDistance = 0.0;
    private boolean hideReachedStaticWaypointsUntilCycleComplete = false;
    private boolean skipAheadOnlyVisibleWaypoints = true;
    private boolean showRouteLines = false;
    private boolean useEtherwarpHeight = false;
    private boolean lineOfSightOnly = false;
    private boolean showDungeonEntryPathToFirstWaypoint = false;
    private boolean showDungeonEntryPathToFollowingWaypoints = false;
    private int dungeonEntryPathColor = 0x00FF00;
    @SerializedName("etherwarpAlignmentSoundId")
    private String etherwarpAlignmentSound = "";
    private int routeLineColor = 0x00FF00;
    private boolean showLabelBackdrop = true;
    private boolean showLabelTextShadow = true;
    private int maxWaypointLabels = 32;
    private double maxStaticWaypointRenderDistance = 0.0;
    private double labelHeightOffset = 0.0;
    private BoxStyle boxStyle = BoxStyle.FILLED_OUTLINED;
    private BeaconBeamMode beaconBeamMode = BeaconBeamMode.OFF;
    private boolean beaconBeamExtendsBelowWaypoint = false;
    private boolean useBeaconBeamTextures = true;
    private boolean editSounds = true;
    private boolean showEditModeSubtitle = true;
    private double menuOpacity = 1.0;

    private boolean chatCoordDetection = true;
    private boolean showChatCoordBlockButton = false;
    private List<String> chatCoordSenderBlacklist = new ArrayList<>();
    private boolean autoAddChatTempWaypoints = false;
    private boolean placeNewWaypointsBelowPlayer = true;
    private boolean focusTempWaypoints = false;
    private boolean showWaypointChatShareButtons = true;
    private boolean chatCodecDetection = true;
    private boolean showContributorBadges = true;
    private WaypointGroup.GradientMode importedRouteColorMode = WaypointGroup.GradientMode.STATIC;
    private int importedRouteDefaultColor = 0x00FF00;
    private boolean exportIncludeNames = true;
    private boolean exportIncludeColors = true;
    private boolean exportIncludeRadii = true;
    private boolean exportIncludeWaypointFlags = true;
    private boolean exportIncludeGroupMeta = true;
    private boolean exportIncludeZone = true;
    private boolean dungeonWaypointsFeatureEnabled = false;
    private boolean skipAheadMechanicEnabled = true;

    private boolean crystalHollowsMinimap = false;
    private int crystalHollowsMinimapSize = 144;
    private int crystalHollowsMinimapCorner = 0;
    private boolean crystalHollowsMinimapLabels = true;
    private double minimapScale = 1.0;
    private boolean minimapCustomPosition = false;
    private double minimapPositionX = 0.0;
    private double minimapPositionY = 0.0;
    private Map<String, Boolean> crystalHollowsDetections = new LinkedHashMap<>();
    private boolean crystalHollowsEnabled = true;
    private boolean crystalHollowsStructureWaypoints = false;
    private boolean crystalHollowsHideStructuresFolder = false;
    private boolean crystalHollowsShowRoughMarkers = true;
    private boolean crystalHollowsEntityDetection = true;
    private boolean crystalHollowsChatDetection = true;
    private boolean coordinateShareHelper = true;
    private boolean crystalHollowsMetalDetector = true;
    private boolean mineshaftCorpseWaypoints = true;
    private boolean crystalHollowsRemoteSharing = true;

    private boolean crystalHollowsSkyblockerSharing = true;
    private boolean crystalHollowsWishingCompassSolver = true;
    private boolean crystalHollowsCompassRays = true;
    private boolean crystalHollowsAnnounceDetections = true;
    private boolean crystalHollowsNucleusWaypoints = false;
    private boolean crystalHollowsCompassAutoFocus = true;
    private boolean crystalHollowsCompassTracers = true;
    private boolean crystalHollowsTracers = true;

    private boolean irisShaderHudFallback = true;
    private int tempDefaultMode = TempMode.TIME.code();
    private int tempDefaultDurationSec = SECONDS_PER_MINUTE;

    private transient Path file;
    private transient AsyncSaver saver;
    private transient boolean migratedDuringLoad;
    /** A copy taken on the client thread at the last change; the saver thread serialises it. */
    private transient volatile WaypointerConfig pendingSnapshot;
    private transient IOException writeBlockCause;
    private transient volatile boolean writesBlockedForFutureSchema;
    private transient volatile boolean writesBlockedForUnreadFile;

    /**
     * Every persisted field, once. Copies, Reset to defaults, Disable all, config codes and
     * appearance styles all read this list, and a test checks it names every field.
     */
    static final List<ConfigSetting<?>> SETTINGS = List.of(
            // Coded settings, in the order config codes write them: the order is part of every code.
            number("defaultReachRadius", c -> c.defaultReachRadius, WaypointerConfig::changeDefaultReachRadius)
                    .api(WaypointerConfig::defaultReachRadius, WaypointerConfig::setDefaultReachRadius).code(1),
            bool("resetProgressOnWorldJoin", c -> c.resetProgressOnWorldJoin, (c, v) -> c.resetProgressOnWorldJoin = v)
                    .api(WaypointerConfig::resetProgressOnWorldJoin, WaypointerConfig::setResetProgressOnWorldJoin).code(2),
            bool("restartRouteWhenComplete", c -> c.restartRouteWhenComplete, (c, v) -> c.restartRouteWhenComplete = v)
                    .api(WaypointerConfig::restartRouteWhenComplete, WaypointerConfig::setRestartRouteWhenComplete).code(3),
            bool("showRouteIndicesInGui", c -> c.showRouteIndicesInGui, (c, v) -> c.showRouteIndicesInGui = v)
                    .api(WaypointerConfig::showRouteIndicesInGui, WaypointerConfig::setShowRouteIndicesInGui).code(67),
            bool("keepSubwaypointsVisibleUntilNextWaypoint", c -> c.keepSubwaypointsVisibleUntilNextWaypoint, (c, v) -> c.keepSubwaypointsVisibleUntilNextWaypoint = v)
                    .api(WaypointerConfig::keepSubwaypointsVisibleUntilNextWaypoint, WaypointerConfig::setKeepSubwaypointsVisibleUntilNextWaypoint)
                    .code(68),
            rgb("defaultWaypointColor", c -> c.defaultWaypointColor, (c, v) -> c.defaultWaypointColor = v)
                    .api(WaypointerConfig::defaultWaypointColor, WaypointerConfig::setDefaultWaypointColor).code(4).style(),
            rgb("tracerColor", c -> c.tracerColor, (c, v) -> c.tracerColor = v)
                    .api(WaypointerConfig::tracerColor, WaypointerConfig::setTracerColor).code(5).style(),
            bool("matchTracerToWaypointColor", c -> c.matchTracerToWaypointColor, (c, v) -> c.matchTracerToWaypointColor = v)
                    .api(WaypointerConfig::matchTracerToWaypointColor, WaypointerConfig::setMatchTracerToWaypointColor).code(6)
                    .style(),
            number("tracerOpacity", c -> c.tracerOpacity, (c, v) -> c.tracerOpacity = v)
                    .api(WaypointerConfig::tracerOpacity, WaypointerConfig::setTracerOpacity).code(7).style(),
            number("tracerThickness", c -> c.tracerThickness, (c, v) -> c.tracerThickness = v)
                    .api(WaypointerConfig::tracerThickness, WaypointerConfig::setTracerThickness).code(8).style(),
            number("waypointOutlineThickness", c -> c.waypointOutlineThickness, (c, v) -> c.waypointOutlineThickness = v)
                    .api(WaypointerConfig::waypointOutlineThickness, WaypointerConfig::setWaypointOutlineThickness).code(9)
                    .style(),
            bool("renderAntialiasing", c -> c.renderAntialiasing, (c, v) -> c.renderAntialiasing = v)
                    .api(WaypointerConfig::renderAntialiasing, WaypointerConfig::setRenderAntialiasing).code(98),
            number("waypointMarkerScale", c -> c.waypointMarkerScale, (c, v) -> c.waypointMarkerScale = v)
                    .api(WaypointerConfig::waypointMarkerScale, WaypointerConfig::setWaypointMarkerScale).code(72).style(),
            number("waypointOutlineOpacity", c -> c.waypointOutlineOpacity, (c, v) -> c.waypointOutlineOpacity = v)
                    .api(WaypointerConfig::waypointOutlineOpacity, WaypointerConfig::setWaypointOutlineOpacity).code(73).style()
                    .disableTo(0.0),
            bool("matchWaypointOutlineToWaypointColor", c -> c.matchWaypointOutlineToWaypointColor, (c, v) -> c.matchWaypointOutlineToWaypointColor = v)
                    .api(WaypointerConfig::matchWaypointOutlineToWaypointColor, WaypointerConfig::setMatchWaypointOutlineToWaypointColor)
                    .code(74).style(),
            rgb("waypointOutlineColor", c -> c.waypointOutlineColor, (c, v) -> c.waypointOutlineColor = v)
                    .api(WaypointerConfig::waypointOutlineColor, WaypointerConfig::setWaypointOutlineColor).code(75).style(),
            number("beaconOpacity", c -> c.beaconOpacity, (c, v) -> c.beaconOpacity = v)
                    .api(WaypointerConfig::beaconOpacity, WaypointerConfig::setBeaconOpacity).code(10).style().disableTo(0.0),
            bool("showWaypointNames", c -> c.showWaypointNames, (c, v) -> c.showWaypointNames = v)
                    .api(WaypointerConfig::showWaypointNames, WaypointerConfig::setShowWaypointNames).code(11).style(),
            bool("showWaypointDistances", c -> c.showWaypointDistances, (c, v) -> c.showWaypointDistances = v)
                    .api(WaypointerConfig::showWaypointDistances, WaypointerConfig::setShowWaypointDistances).code(12).style(),
            bool("showRouteProgress", c -> c.showRouteProgress, (c, v) -> c.showRouteProgress = v)
                    .api(WaypointerConfig::showRouteProgress, WaypointerConfig::setShowRouteProgress).code(13).style(),
            count("waypointSkipFadeMs", c -> c.waypointSkipFadeMs, (c, v) -> c.waypointSkipFadeMs = v)
                    .api(WaypointerConfig::waypointSkipFadeMs, WaypointerConfig::setWaypointSkipFadeMs).code(97).style()
                    .disableTo(0),
            number("labelScale", c -> c.labelScale, (c, v) -> c.labelScale = v)
                    .api(WaypointerConfig::labelScale, WaypointerConfig::setLabelScale).code(14).style(),
            bool("labelFollowCameraEffects", c -> c.labelFollowCameraEffects, (c, v) -> c.labelFollowCameraEffects = v)
                    .api(WaypointerConfig::labelFollowCameraEffects, WaypointerConfig::setLabelFollowCameraEffects).code(100),
            number("labelOpacity", c -> c.labelOpacity, (c, v) -> c.labelOpacity = v)
                    .api(WaypointerConfig::labelOpacity, WaypointerConfig::setLabelOpacity).code(101).style(),
            bool("scaleWaypointTextWithDistance", c -> c.scaleWaypointTextWithDistance, (c, v) -> c.scaleWaypointTextWithDistance = v)
                    .api(WaypointerConfig::scaleWaypointTextWithDistance, WaypointerConfig::setScaleWaypointTextWithDistance)
                    .code(15).style(),
            bool("matchWaypointTextToWaypointColor", c -> c.matchWaypointTextToWaypointColor, (c, v) -> c.matchWaypointTextToWaypointColor = v)
                    .api(WaypointerConfig::matchWaypointTextToWaypointColor, WaypointerConfig::setMatchWaypointTextToWaypointColor)
                    .code(16).style(),
            count("sequencePreviousWaypointCount", c -> c.sequencePreviousWaypointCount, (c, v) -> c.sequencePreviousWaypointCount = v)
                    .api(WaypointerConfig::sequencePreviousWaypointCount, WaypointerConfig::setSequencePreviousWaypointCount)
                    .code(76).disableTo(0),
            bool("showCurrentSequenceWaypoint", c -> c.showCurrentSequenceWaypoint, (c, v) -> c.showCurrentSequenceWaypoint = v)
                    .api(WaypointerConfig::showCurrentSequenceWaypoint, WaypointerConfig::setShowCurrentSequenceWaypoint)
                    .code(77),
            count("sequenceNextWaypointCount", c -> c.sequenceNextWaypointCount, (c, v) -> c.sequenceNextWaypointCount = v)
                    .api(WaypointerConfig::sequenceNextWaypointCount, WaypointerConfig::setSequenceNextWaypointCount).code(78)
                    .disableTo(0),
            bool("showTracer", c -> c.showTracer, (c, v) -> c.showTracer = v)
                    .api(WaypointerConfig::showTracer, WaypointerConfig::setShowTracer).code(18).style(),
            bool("dimSequenceContextWaypoints", c -> c.dimSequenceContextWaypoints, (c, v) -> c.dimSequenceContextWaypoints = v)
                    .api(WaypointerConfig::dimSequenceContextWaypoints, WaypointerConfig::setDimSequenceContextWaypoints).code(19)
                    .style(),
            bool("hideTracerOnStaticRoutes", c -> c.hideTracerOnStaticRoutes, (c, v) -> c.hideTracerOnStaticRoutes = v)
                    .api(WaypointerConfig::hideTracerOnStaticRoutes, WaypointerConfig::setHideTracerOnStaticRoutes).code(20)
                    .style(),
            bool("hideWaypointsNearPlayer", c -> c.hideWaypointsNearPlayer, (c, v) -> c.hideWaypointsNearPlayer = v)
                    .api(WaypointerConfig::hideWaypointsNearPlayer, WaypointerConfig::setHideWaypointsNearPlayer).code(21)
                    .style(),
            number("hideWaypointsNearRadius", c -> c.hideWaypointsNearRadius, (c, v) -> c.hideWaypointsNearRadius = v)
                    .api(WaypointerConfig::hideWaypointsNearRadius, WaypointerConfig::setHideWaypointsNearRadius).code(22)
                    .style(),
            bool("hideWaypointLabelsNearPlayer", c -> c.hideWaypointLabelsNearPlayer, (c, v) -> c.hideWaypointLabelsNearPlayer = v)
                    .api(WaypointerConfig::hideWaypointLabelsNearPlayer, WaypointerConfig::setHideWaypointLabelsNearPlayer)
                    .code(23).style(),
            number("hideWaypointLabelsNearRadius", c -> c.hideWaypointLabelsNearRadius, (c, v) -> c.hideWaypointLabelsNearRadius = v)
                    .api(WaypointerConfig::hideWaypointLabelsNearRadius, WaypointerConfig::setHideWaypointLabelsNearRadius)
                    .code(24).style(),
            bool("hideReachedStaticWaypointsUntilCycleComplete", c -> c.hideReachedStaticWaypointsUntilCycleComplete, (c, v) -> c.hideReachedStaticWaypointsUntilCycleComplete = v)
                    .api(WaypointerConfig::hideReachedStaticWaypointsUntilCycleComplete, WaypointerConfig::setHideReachedStaticWaypointsUntilCycleComplete)
                    .code(25),
            bool("skipAheadOnlyVisibleWaypoints", c -> c.skipAheadOnlyVisibleWaypoints, (c, v) -> c.skipAheadOnlyVisibleWaypoints = v)
                    .api(WaypointerConfig::skipAheadOnlyVisibleWaypoints, WaypointerConfig::setSkipAheadOnlyVisibleWaypoints)
                    .code(26),
            bool("showRouteLines", c -> c.showRouteLines, (c, v) -> c.showRouteLines = v)
                    .api(WaypointerConfig::showRouteLines, WaypointerConfig::setShowRouteLines).code(27).style(),
            bool("useEtherwarpHeight", c -> c.useEtherwarpHeight, (c, v) -> c.useEtherwarpHeight = v)
                    .api(WaypointerConfig::useEtherwarpHeight, WaypointerConfig::setUseEtherwarpHeight).code(70).style(),
            bool("showDungeonEntryPathToFirstWaypoint", c -> c.showDungeonEntryPathToFirstWaypoint, (c, v) -> c.showDungeonEntryPathToFirstWaypoint = v)
                    .api(WaypointerConfig::showDungeonEntryPathToFirstWaypoint, WaypointerConfig::setShowDungeonEntryPathToFirstWaypoint)
                    .code(60),
            bool("showDungeonEntryPathToFollowingWaypoints", c -> c.showDungeonEntryPathToFollowingWaypoints, (c, v) -> c.showDungeonEntryPathToFollowingWaypoints = v)
                    .api(WaypointerConfig::showDungeonEntryPathToFollowingWaypoints, WaypointerConfig::setShowDungeonEntryPathToFollowingWaypoints)
                    .code(62),
            rgb("dungeonEntryPathColor", c -> c.dungeonEntryPathColor, (c, v) -> c.dungeonEntryPathColor = v)
                    .api(WaypointerConfig::dungeonEntryPathColor, WaypointerConfig::setDungeonEntryPathColor).code(61),
            rgb("routeLineColor", c -> c.routeLineColor, (c, v) -> c.routeLineColor = v)
                    .api(WaypointerConfig::routeLineColor, WaypointerConfig::setRouteLineColor).code(28).style(),
            bool("showLabelBackdrop", c -> c.showLabelBackdrop, (c, v) -> c.showLabelBackdrop = v)
                    .api(WaypointerConfig::showLabelBackdrop, WaypointerConfig::setShowLabelBackdrop).code(29).style(),
            bool("showLabelTextShadow", c -> c.showLabelTextShadow, (c, v) -> c.showLabelTextShadow = v)
                    .api(WaypointerConfig::showLabelTextShadow, WaypointerConfig::setShowLabelTextShadow).code(64).style(),
            count("maxWaypointLabels", c -> c.maxWaypointLabels, (c, v) -> c.maxWaypointLabels = v)
                    .api(WaypointerConfig::maxWaypointLabels, WaypointerConfig::setMaxWaypointLabels).code(30),
            number("maxStaticWaypointRenderDistance", c -> c.maxStaticWaypointRenderDistance, (c, v) -> c.maxStaticWaypointRenderDistance = v)
                    .api(WaypointerConfig::maxStaticWaypointRenderDistance, WaypointerConfig::setMaxStaticWaypointRenderDistance)
                    .code(31).style(),
            number("labelHeightOffset", c -> c.labelHeightOffset, (c, v) -> c.labelHeightOffset = v)
                    .api(WaypointerConfig::labelHeightOffset, WaypointerConfig::setLabelHeightOffset).code(32).style(),
            choice("boxStyle", BoxStyle.class, c -> c.boxStyle, (c, v) -> c.boxStyle = v)
                    .api(WaypointerConfig::boxStyle, WaypointerConfig::setBoxStyle).code(33).style()
                    .enumFallback(BoxStyle.FILLED_OUTLINED),
            choice("beaconBeamMode", BeaconBeamMode.class, c -> c.beaconBeamMode, (c, v) -> c.beaconBeamMode = v)
                    .api(WaypointerConfig::beaconBeamMode, WaypointerConfig::setBeaconBeamMode).code(34).style()
                    .enumFallback(BeaconBeamMode.OFF).disableTo(BeaconBeamMode.OFF),
            bool("beaconBeamExtendsBelowWaypoint", c -> c.beaconBeamExtendsBelowWaypoint, (c, v) -> c.beaconBeamExtendsBelowWaypoint = v)
                    .api(WaypointerConfig::beaconBeamExtendsBelowWaypoint, WaypointerConfig::setBeaconBeamExtendsBelowWaypoint)
                    .code(35).style(),
            bool("useBeaconBeamTextures", c -> c.useBeaconBeamTextures, (c, v) -> c.useBeaconBeamTextures = v)
                    .api(WaypointerConfig::useBeaconBeamTextures, WaypointerConfig::setUseBeaconBeamTextures).code(58).style(),
            bool("editSounds", c -> c.editSounds, (c, v) -> c.editSounds = v)
                    .api(WaypointerConfig::editSounds, WaypointerConfig::setEditSounds).code(56),
            bool("showEditModeSubtitle", c -> c.showEditModeSubtitle, (c, v) -> c.showEditModeSubtitle = v)
                    .api(WaypointerConfig::showEditModeSubtitle, WaypointerConfig::setShowEditModeSubtitle).code(57),
            bool("showChatCoordBlockButton", c -> c.showChatCoordBlockButton, (c, v) -> c.showChatCoordBlockButton = v)
                    .api(WaypointerConfig::showChatCoordBlockButton, WaypointerConfig::setShowChatCoordBlockButton).code(113),
            bool("chatCoordDetection", c -> c.chatCoordDetection, (c, v) -> c.chatCoordDetection = v)
                    .api(WaypointerConfig::chatCoordDetection, WaypointerConfig::setChatCoordDetection).code(36),
            bool("autoAddChatTempWaypoints", c -> c.autoAddChatTempWaypoints, (c, v) -> c.autoAddChatTempWaypoints = v)
                    .api(WaypointerConfig::autoAddChatTempWaypoints, WaypointerConfig::setAutoAddChatTempWaypoints).code(38),
            bool("placeNewWaypointsBelowPlayer", c -> c.placeNewWaypointsBelowPlayer, (c, v) -> c.placeNewWaypointsBelowPlayer = v)
                    .api(WaypointerConfig::placeNewWaypointsBelowPlayer, WaypointerConfig::setPlaceNewWaypointsBelowPlayer)
                    .code(39),
            bool("focusTempWaypoints", c -> c.focusTempWaypoints, (c, v) -> c.focusTempWaypoints = v)
                    .api(WaypointerConfig::focusTempWaypoints, WaypointerConfig::setFocusTempWaypoints).code(40),
            bool("showWaypointChatShareButtons", c -> c.showWaypointChatShareButtons, (c, v) -> c.showWaypointChatShareButtons = v)
                    .api(WaypointerConfig::showWaypointChatShareButtons, WaypointerConfig::setShowWaypointChatShareButtons)
                    .code(65),
            bool("chatCodecDetection", c -> c.chatCodecDetection, (c, v) -> c.chatCodecDetection = v)
                    .api(WaypointerConfig::chatCodecDetection, WaypointerConfig::setChatCodecDetection).code(41),
            bool("showContributorBadges", c -> c.showContributorBadges, (c, v) -> c.showContributorBadges = v)
                    .api(WaypointerConfig::showContributorBadges, WaypointerConfig::setShowContributorBadges).code(63),
            choice("importedRouteColorMode", WaypointGroup.GradientMode.class, c -> c.importedRouteColorMode, (c, v) -> c.importedRouteColorMode = v)
                    .api(WaypointerConfig::importedRouteColorMode, WaypointerConfig::setImportedRouteColorMode).code(42)
                    .enumFallback(WaypointGroup.GradientMode.STATIC).disableTo(WaypointGroup.GradientMode.MANUAL),
            rgb("importedRouteDefaultColor", c -> c.importedRouteDefaultColor, (c, v) -> c.importedRouteDefaultColor = v)
                    .api(WaypointerConfig::importedRouteDefaultColor, WaypointerConfig::setImportedRouteDefaultColor).code(43),
            bool("exportIncludeNames", c -> c.exportIncludeNames, (c, v) -> c.exportIncludeNames = v)
                    .api(WaypointerConfig::exportIncludeNames, WaypointerConfig::setExportIncludeNames).code(44),
            bool("exportIncludeColors", c -> c.exportIncludeColors, (c, v) -> c.exportIncludeColors = v)
                    .api(WaypointerConfig::exportIncludeColors, WaypointerConfig::setExportIncludeColors).code(45),
            bool("exportIncludeRadii", c -> c.exportIncludeRadii, (c, v) -> c.exportIncludeRadii = v)
                    .api(WaypointerConfig::exportIncludeRadii, WaypointerConfig::setExportIncludeRadii).code(46),
            bool("exportIncludeWaypointFlags", c -> c.exportIncludeWaypointFlags, (c, v) -> c.exportIncludeWaypointFlags = v)
                    .api(WaypointerConfig::exportIncludeWaypointFlags, WaypointerConfig::setExportIncludeWaypointFlags).code(47),
            bool("exportIncludeGroupMeta", c -> c.exportIncludeGroupMeta, (c, v) -> c.exportIncludeGroupMeta = v)
                    .api(WaypointerConfig::exportIncludeGroupMeta, WaypointerConfig::setExportIncludeGroupMeta).code(48),
            bool("exportIncludeZone", c -> c.exportIncludeZone, (c, v) -> c.exportIncludeZone = v)
                    .api(WaypointerConfig::exportIncludeZone, WaypointerConfig::setExportIncludeZone).code(69),
            bool("dungeonWaypointsFeatureEnabled", c -> c.dungeonWaypointsFeatureEnabled, (c, v) -> c.dungeonWaypointsFeatureEnabled = v)
                    .api(WaypointerConfig::dungeonWaypointsFeatureEnabled, WaypointerConfig::setDungeonWaypointsFeatureEnabled)
                    .code(49),
            bool("skipAheadMechanicEnabled", c -> c.skipAheadMechanicEnabled, (c, v) -> c.skipAheadMechanicEnabled = v)
                    .api(WaypointerConfig::skipAheadMechanicEnabled, WaypointerConfig::setSkipAheadMechanicEnabled).code(50),
            bool("irisShaderHudFallback", c -> c.irisShaderHudFallback, (c, v) -> c.irisShaderHudFallback = v)
                    .api(WaypointerConfig::irisShaderHudFallback, WaypointerConfig::setIrisShaderHudFallback).code(52),
            count("tempDefaultMode", c -> c.tempDefaultMode, (c, v) -> c.tempDefaultMode = v)
                    .api(WaypointerConfig::tempDefaultMode, WaypointerConfig::setTempDefaultMode).code(53)
                    .disableTo(TempMode.UNTIL_LEAVE.code()),
            count("tempDefaultDurationSec", c -> c.tempDefaultDurationSec, (c, v) -> c.tempDefaultDurationSec = v)
                    .api(WaypointerConfig::tempDefaultDurationSec, WaypointerConfig::setTempDefaultDurationSec).code(59),
            text("etherwarpAlignmentSound", c -> c.etherwarpAlignmentSound, (c, v) -> c.etherwarpAlignmentSound = v)
                    .api(WaypointerConfig::etherwarpAlignmentSound, WaypointerConfig::setEtherwarpAlignmentSound).code(96)
                    .disableTo(""),
            bool("crystalHollowsMinimap", c -> c.crystalHollowsMinimap, (c, v) -> c.crystalHollowsMinimap = v)
                    .api(WaypointerConfig::crystalHollowsMinimap, WaypointerConfig::setCrystalHollowsMinimap).code(104),
            count("crystalHollowsMinimapSize", c -> c.crystalHollowsMinimapSize, (c, v) -> c.crystalHollowsMinimapSize = v)
                    .api(WaypointerConfig::crystalHollowsMinimapSize, WaypointerConfig::setCrystalHollowsMinimapSize).code(105),
            count("crystalHollowsMinimapCorner", c -> c.crystalHollowsMinimapCorner, (c, v) -> c.crystalHollowsMinimapCorner = v)
                    .api(WaypointerConfig::crystalHollowsMinimapCorner, WaypointerConfig::setCrystalHollowsMinimapCorner)
                    .code(106),
            bool("crystalHollowsMinimapLabels", c -> c.crystalHollowsMinimapLabels, (c, v) -> c.crystalHollowsMinimapLabels = v)
                    .api(WaypointerConfig::crystalHollowsMinimapLabels, WaypointerConfig::setCrystalHollowsMinimapLabels)
                    .code(107),
            bool("crystalHollowsCompassAutoFocus", c -> c.crystalHollowsCompassAutoFocus, (c, v) -> c.crystalHollowsCompassAutoFocus = v)
                    .api(WaypointerConfig::crystalHollowsCompassAutoFocus, WaypointerConfig::setCrystalHollowsCompassAutoFocus)
                    .code(110),
            bool("crystalHollowsCompassTracers", c -> c.crystalHollowsCompassTracers, (c, v) -> c.crystalHollowsCompassTracers = v)
                    .api(WaypointerConfig::crystalHollowsCompassTracers, WaypointerConfig::setCrystalHollowsCompassTracers)
                    .code(111),
            bool("crystalHollowsTracers", c -> c.crystalHollowsTracers, (c, v) -> c.crystalHollowsTracers = v)
                    .api(WaypointerConfig::crystalHollowsTracers, WaypointerConfig::setCrystalHollowsTracers).code(109),
            number("editModePlacementReach", c -> c.editModePlacementReach, (c, v) -> c.editModePlacementReach = v)
                    .api(WaypointerConfig::editModePlacementReach, WaypointerConfig::setEditModePlacementReach).code(112),
            bool("crystalHollowsEnabled", c -> c.crystalHollowsEnabled, (c, v) -> c.crystalHollowsEnabled = v)
                    .api(WaypointerConfig::crystalHollowsEnabled, WaypointerConfig::setCrystalHollowsEnabled).code(81),
            bool("crystalHollowsStructureWaypoints", c -> c.crystalHollowsStructureWaypoints, (c, v) -> c.crystalHollowsStructureWaypoints = v)
                    .api(WaypointerConfig::crystalHollowsStructureWaypoints, WaypointerConfig::setCrystalHollowsStructureWaypoints)
                    .code(82),
            bool("crystalHollowsShowRoughMarkers", c -> c.crystalHollowsShowRoughMarkers, (c, v) -> c.crystalHollowsShowRoughMarkers = v)
                    .api(WaypointerConfig::crystalHollowsShowRoughMarkers, WaypointerConfig::setCrystalHollowsShowRoughMarkers)
                    .code(83),
            bool("crystalHollowsEntityDetection", c -> c.crystalHollowsEntityDetection, (c, v) -> c.crystalHollowsEntityDetection = v)
                    .api(WaypointerConfig::crystalHollowsEntityDetection, WaypointerConfig::setCrystalHollowsEntityDetection)
                    .code(84),
            bool("coordinateShareHelper", c -> c.coordinateShareHelper, (c, v) -> c.coordinateShareHelper = v)
                    .api(WaypointerConfig::coordinateShareHelper, WaypointerConfig::setCoordinateShareHelper).code(114),
            bool("lineOfSightOnly", c -> c.lineOfSightOnly, (c, v) -> c.lineOfSightOnly = v)
                    .api(WaypointerConfig::lineOfSightOnly, WaypointerConfig::setLineOfSightOnly).code(115).style(),
            bool("showLabels", c -> c.showLabels, (c, v) -> c.showLabels = v)
                    .api(WaypointerConfig::showLabels, WaypointerConfig::setShowLabels).code(116).style(),
            number("labelMaxDistance", c -> c.labelMaxDistance, (c, v) -> c.labelMaxDistance = v)
                    .api(WaypointerConfig::labelMaxDistance, WaypointerConfig::setLabelMaxDistance).code(117).style(),
            rgb("labelTextColor", c -> c.labelTextColor, (c, v) -> c.labelTextColor = v)
                    .api(WaypointerConfig::labelTextColor, WaypointerConfig::setLabelTextColor).code(118).style(),
            bool("labelColorForAllText", c -> c.labelColorForAllText, (c, v) -> c.labelColorForAllText = v)
                    .api(WaypointerConfig::labelColorForAllText, WaypointerConfig::setLabelColorForAllText).code(119).style(),
            bool("numberUnnamedWaypoints", c -> c.numberUnnamedWaypoints, (c, v) -> c.numberUnnamedWaypoints = v)
                    .api(WaypointerConfig::numberUnnamedWaypoints, WaypointerConfig::setNumberUnnamedWaypoints).code(120).style(),
            bool("crystalHollowsChatDetection", c -> c.crystalHollowsChatDetection, (c, v) -> c.crystalHollowsChatDetection = v)
                    .api(WaypointerConfig::crystalHollowsChatDetection, WaypointerConfig::setCrystalHollowsChatDetection)
                    .code(85),
            bool("crystalHollowsMetalDetector", c -> c.crystalHollowsMetalDetector, (c, v) -> c.crystalHollowsMetalDetector = v)
                    .api(WaypointerConfig::crystalHollowsMetalDetector, WaypointerConfig::setCrystalHollowsMetalDetector)
                    .code(102),
            bool("crystalHollowsRemoteSharing", c -> c.crystalHollowsRemoteSharing, (c, v) -> c.crystalHollowsRemoteSharing = v)
                    .api(WaypointerConfig::crystalHollowsRemoteSharing, WaypointerConfig::setCrystalHollowsRemoteSharing)
                    .code(103),
            bool("crystalHollowsWishingCompassSolver", c -> c.crystalHollowsWishingCompassSolver, (c, v) -> c.crystalHollowsWishingCompassSolver = v)
                    .api(WaypointerConfig::crystalHollowsWishingCompassSolver, WaypointerConfig::setCrystalHollowsWishingCompassSolver)
                    .code(86),
            bool("crystalHollowsCompassRays", c -> c.crystalHollowsCompassRays, (c, v) -> c.crystalHollowsCompassRays = v)
                    .api(WaypointerConfig::crystalHollowsCompassRays, WaypointerConfig::setCrystalHollowsCompassRays).code(87),
            bool("crystalHollowsAnnounceDetections", c -> c.crystalHollowsAnnounceDetections, (c, v) -> c.crystalHollowsAnnounceDetections = v)
                    .api(WaypointerConfig::crystalHollowsAnnounceDetections, WaypointerConfig::setCrystalHollowsAnnounceDetections)
                    .code(88),
            bool("crystalHollowsNucleusWaypoints", c -> c.crystalHollowsNucleusWaypoints, (c, v) -> c.crystalHollowsNucleusWaypoints = v)
                    .api(WaypointerConfig::crystalHollowsNucleusWaypoints, WaypointerConfig::setCrystalHollowsNucleusWaypoints)
                    .code(89),
            bool("allowBackwardProgress", c -> c.allowBackwardProgress, (c, v) -> c.allowBackwardProgress = v)
                    .api(WaypointerConfig::allowBackwardProgress, WaypointerConfig::setAllowBackwardProgress).code(90),
            bool("colorSequenceWaypointsByRole", c -> c.colorSequenceWaypointsByRole, (c, v) -> c.colorSequenceWaypointsByRole = v)
                    .api(WaypointerConfig::colorSequenceWaypointsByRole, WaypointerConfig::setColorSequenceWaypointsByRole)
                    .code(91).style(),
            rgb("sequencePreviousWaypointColor", c -> c.sequencePreviousWaypointColor, (c, v) -> c.sequencePreviousWaypointColor = v)
                    .api(WaypointerConfig::sequencePreviousWaypointColor, WaypointerConfig::setSequencePreviousWaypointColor)
                    .code(92).style(),
            rgb("sequenceCurrentWaypointColor", c -> c.sequenceCurrentWaypointColor, (c, v) -> c.sequenceCurrentWaypointColor = v)
                    .api(WaypointerConfig::sequenceCurrentWaypointColor, WaypointerConfig::setSequenceCurrentWaypointColor)
                    .code(93).style(),
            rgb("sequenceNextWaypointColor", c -> c.sequenceNextWaypointColor, (c, v) -> c.sequenceNextWaypointColor = v)
                    .api(WaypointerConfig::sequenceNextWaypointColor, WaypointerConfig::setSequenceNextWaypointColor).code(94)
                    .style(),
            bool("crystalHollowsHideStructuresFolder", c -> c.crystalHollowsHideStructuresFolder, (c, v) -> c.crystalHollowsHideStructuresFolder = v)
                    .api(WaypointerConfig::crystalHollowsHideStructuresFolder, WaypointerConfig::setCrystalHollowsHideStructuresFolder)
                    .code(95),
            // Settings that stay on this machine.
            text("preferredStyleId", c -> c.preferredStyleId, (c, v) -> c.preferredStyleId = v)
                    .api(WaypointerConfig::preferredStyleId, WaypointerConfig::setPreferredStyleId).disableTo(""),
            number("routeMinRenderDistance", c -> c.routeMinRenderDistance, (c, v) -> c.routeMinRenderDistance = v)
                    .api(WaypointerConfig::routeMinRenderDistance, WaypointerConfig::setRouteMinRenderDistance).style(),
            number("routeMaxRenderDistance", c -> c.routeMaxRenderDistance, (c, v) -> c.routeMaxRenderDistance = v)
                    .api(WaypointerConfig::routeMaxRenderDistance, WaypointerConfig::setRouteMaxRenderDistance).style(),
            number("routeLineWidth", c -> c.routeLineWidth, (c, v) -> c.routeLineWidth = v)
                    .api(WaypointerConfig::routeLineWidth, WaypointerConfig::setRouteLineWidth).style(),
            number("routeLineOpacity", c -> c.routeLineOpacity, (c, v) -> c.routeLineOpacity = v)
                    .api(WaypointerConfig::routeLineOpacity, WaypointerConfig::setRouteLineOpacity).style(),
            number("beaconWidthScale", c -> c.beaconWidthScale, (c, v) -> c.beaconWidthScale = v)
                    .api(WaypointerConfig::beaconWidthScale, WaypointerConfig::setBeaconWidthScale).style(),
            number("beaconMotionSpeed", c -> c.beaconMotionSpeed, (c, v) -> c.beaconMotionSpeed = v)
                    .api(WaypointerConfig::beaconMotionSpeed, WaypointerConfig::setBeaconMotionSpeed).style(),
            number("tracerCenterGap", c -> c.tracerCenterGap, (c, v) -> c.tracerCenterGap = v)
                    .api(WaypointerConfig::tracerCenterGap, WaypointerConfig::setTracerCenterGap).style(),
            number("labelBackdropOpacity", c -> c.labelBackdropOpacity, (c, v) -> c.labelBackdropOpacity = v)
                    .api(WaypointerConfig::labelBackdropOpacity, WaypointerConfig::setLabelBackdropOpacity).style(),
            number("labelDetailDistance", c -> c.labelDetailDistance, (c, v) -> c.labelDetailDistance = v)
                    .api(WaypointerConfig::labelDetailDistance, WaypointerConfig::setLabelDetailDistance).style(),
            number("completedWaypointOpacity", c -> c.completedWaypointOpacity, (c, v) -> c.completedWaypointOpacity = v)
                    .api(WaypointerConfig::completedWaypointOpacity, WaypointerConfig::setCompletedWaypointOpacity).style(),
            number("currentWaypointOpacity", c -> c.currentWaypointOpacity, (c, v) -> c.currentWaypointOpacity = v)
                    .api(WaypointerConfig::currentWaypointOpacity, WaypointerConfig::setCurrentWaypointOpacity).style(),
            number("upcomingWaypointOpacity", c -> c.upcomingWaypointOpacity, (c, v) -> c.upcomingWaypointOpacity = v)
                    .api(WaypointerConfig::upcomingWaypointOpacity, WaypointerConfig::setUpcomingWaypointOpacity).style(),
            number("sequenceContextOpacity", c -> c.sequenceContextOpacity, (c, v) -> c.sequenceContextOpacity = v)
                    .api(WaypointerConfig::sequenceContextOpacity, WaypointerConfig::setSequenceContextOpacity)
                    .code(121).style(),
            number("sequencePreviousOpacity", c -> c.sequencePreviousOpacity, (c, v) -> c.sequencePreviousOpacity = v)
                    .api(WaypointerConfig::sequencePreviousOpacity, WaypointerConfig::setSequencePreviousOpacity)
                    .code(122).style(),
            bool("routeLineDashed", c -> c.routeLineDashed, (c, v) -> c.routeLineDashed = v)
                    .api(WaypointerConfig::routeLineDashed, WaypointerConfig::setRouteLineDashed).style(),
            bool("tracerEdgeArrow", c -> c.tracerEdgeArrow, (c, v) -> c.tracerEdgeArrow = v)
                    .api(WaypointerConfig::tracerEdgeArrow, WaypointerConfig::setTracerEdgeArrow).style(),
            bool("labelShowRouteName", c -> c.labelShowRouteName, (c, v) -> c.labelShowRouteName = v)
                    .api(WaypointerConfig::labelShowRouteName, WaypointerConfig::setLabelShowRouteName).style(),
            bool("labelShowCoordinates", c -> c.labelShowCoordinates, (c, v) -> c.labelShowCoordinates = v)
                    .api(WaypointerConfig::labelShowCoordinates, WaypointerConfig::setLabelShowCoordinates).style(),
            bool("labelDetailOnDemand", c -> c.labelDetailOnDemand, (c, v) -> c.labelDetailOnDemand = v)
                    .api(WaypointerConfig::labelDetailOnDemand, WaypointerConfig::setLabelDetailOnDemand).style(),
            bool("preventLabelOverlap", c -> c.preventLabelOverlap, (c, v) -> c.preventLabelOverlap = v)
                    .api(WaypointerConfig::preventLabelOverlap, WaypointerConfig::setPreventLabelOverlap).style(),
            bool("showWaypointRoleBadge", c -> c.showWaypointRoleBadge, (c, v) -> c.showWaypointRoleBadge = v)
                    .api(WaypointerConfig::showWaypointRoleBadge, WaypointerConfig::setShowWaypointRoleBadge).style(),
            text("waypointIcon", c -> c.waypointIcon, (c, v) -> c.waypointIcon = v)
                    .api(WaypointerConfig::waypointIcon, WaypointerConfig::setWaypointIcon).style().disableTo("NONE"),
            bool("routesFollowDefaultReachRadius", c -> c.routesFollowDefaultReachRadius, (c, v) -> c.routesFollowDefaultReachRadius = v)
                    .api(WaypointerConfig::routesFollowDefaultReachRadius, WaypointerConfig::setRoutesFollowDefaultReachRadius),
            bool("shareCodesWithoutAngleBrackets", c -> c.shareCodesWithoutAngleBrackets, (c, v) -> c.shareCodesWithoutAngleBrackets = v)
                    .api(WaypointerConfig::shareCodesWithoutAngleBrackets, WaypointerConfig::setShareCodesWithoutAngleBrackets),
            bool("inWorldLabels", c -> c.inWorldLabels, (c, v) -> c.inWorldLabels = v)
                    .api(WaypointerConfig::inWorldLabels, WaypointerConfig::setInWorldLabels),
            bool("inWorldTracers", c -> c.inWorldTracers, (c, v) -> c.inWorldTracers = v)
                    .api(WaypointerConfig::inWorldTracers, WaypointerConfig::setInWorldTracers),
            bool("detectHudCaching", c -> c.detectHudCaching, (c, v) -> c.detectHudCaching = v)
                    .api(WaypointerConfig::detectHudCaching, WaypointerConfig::setDetectHudCaching),
            bool("updateChecks", c -> c.updateChecks, (c, v) -> c.updateChecks = v)
                    .api(WaypointerConfig::updateChecks, WaypointerConfig::setUpdateChecks),
            bool("showRouteIdsInMenus", c -> c.showRouteIdsInMenus, (c, v) -> c.showRouteIdsInMenus = v)
                    .api(WaypointerConfig::showRouteIdsInMenus, WaypointerConfig::setShowRouteIdsInMenus),
            number("menuOpacity", c -> c.menuOpacity, (c, v) -> c.menuOpacity = v)
                    .api(WaypointerConfig::menuOpacity, WaypointerConfig::setMenuOpacity),
            bool("mineshaftCorpseWaypoints", c -> c.mineshaftCorpseWaypoints, (c, v) -> c.mineshaftCorpseWaypoints = v)
                    .api(WaypointerConfig::mineshaftCorpseWaypoints, WaypointerConfig::setMineshaftCorpseWaypoints),
            bool("crystalHollowsSkyblockerSharing", c -> c.crystalHollowsSkyblockerSharing, (c, v) -> c.crystalHollowsSkyblockerSharing = v)
                    .api(WaypointerConfig::crystalHollowsSkyblockerSharing, WaypointerConfig::setCrystalHollowsSkyblockerSharing),
            number("minimapScale", c -> c.minimapScale, (c, v) -> c.minimapScale = v)
                    .api(WaypointerConfig::minimapScale, WaypointerConfig::setMinimapScale),
            bool("minimapCustomPosition", c -> c.minimapCustomPosition, (c, v) -> c.minimapCustomPosition = v)
                    .api(WaypointerConfig::minimapCustomPosition, WaypointerConfig::setMinimapCustomPosition).keptOnDisableAll(),
            number("minimapPositionX", c -> c.minimapPositionX, (c, v) -> c.minimapPositionX = v)
                    .api(WaypointerConfig::minimapPositionX, WaypointerConfig::setMinimapPositionX),
            number("minimapPositionY", c -> c.minimapPositionY, (c, v) -> c.minimapPositionY = v)
                    .api(WaypointerConfig::minimapPositionY, WaypointerConfig::setMinimapPositionY),
            // Collections and the default paint, copied deeply.
            ConfigSetting.other("namedStyles", c -> c.namedStyles, (c, v) -> c.namedStyles = cast(v),
                    (to, from) -> to.namedStyles = mapCopy(from.namedStyles)).keptOnReset(),
            ConfigSetting.other("zoneStyles", c -> c.zoneStyles, (c, v) -> c.zoneStyles = cast(v),
                    (to, from) -> to.zoneStyles = mapCopy(from.zoneStyles)),
            ConfigSetting.other("crystalHollowsStyles", c -> c.crystalHollowsStyles,
                    (c, v) -> c.crystalHollowsStyles = cast(v),
                    (to, from) -> to.crystalHollowsStyles = mapCopy(from.crystalHollowsStyles)),
            ConfigSetting.other("crystalHollowsDetections", c -> c.crystalHollowsDetections,
                    (c, v) -> c.crystalHollowsDetections = cast(v),
                    (to, from) -> to.crystalHollowsDetections = mapCopy(from.crystalHollowsDetections))
                    .disableWith(c -> {
                        for (CrystalHollowsStructure structure : CrystalHollowsStructure.values()) {
                            c.crystalHollowsDetections.put(structure.id(), false);
                        }
                    }),
            ConfigSetting.other("chatCoordSenderBlacklist", c -> c.chatCoordSenderBlacklist,
                    (c, v) -> c.chatCoordSenderBlacklist = cast(v), (to, from) -> to.chatCoordSenderBlacklist =
                    from.chatCoordSenderBlacklist == null ? new ArrayList<>() : new ArrayList<>(from.chatCoordSenderBlacklist)),
            ConfigSetting.other("waypointPainterPalette", c -> c.waypointPainterPalette,
                    (c, v) -> c.waypointPainterPalette = (int[]) v,
                    (to, from) -> to.waypointPainterPalette = arrayCopy(from.waypointPainterPalette)),
            ConfigSetting.other("waypointPainterDefaultPalette", c -> c.waypointPainterDefaultPalette,
                    (c, v) -> c.waypointPainterDefaultPalette = (int[]) v,
                    (to, from) -> to.waypointPainterDefaultPalette = arrayCopy(from.waypointPainterDefaultPalette)),
            ConfigSetting.other("waypointPainterDefaultPixels", c -> c.waypointPainterDefaultPixels,
                    (c, v) -> c.waypointPainterDefaultPixels = (String) v, (to, from) -> {
                to.waypointPainterDefaultPixels = from.waypointPainterDefaultPixels;
                to.waypointPainterDefaultPaintCache = from.waypointPainterDefaultPaintCache;
            }),
            // The default paint as a style property: it spans the two fields above.
            ConfigSetting.derived("waypointPaint", ConfigSetting.Kind.STRING, String.class)
                    .api(WaypointerConfig::waypointPaint, WaypointerConfig::setWaypointPaint)
                    .styleValues(code -> code.isEmpty() || WaypointPaint.fromCode(code) != null)
                    .style());

    static WaypointerConfig configCodeBaseline() {
        WaypointerConfig config = new WaypointerConfig();
        config.exportIncludeNames = false;
        config.exportIncludeColors = false;
        config.exportIncludeRadii = false;
        config.exportIncludeWaypointFlags = false;
        config.exportIncludeGroupMeta = false;
        config.exportIncludeZone = false;
        config.crystalHollowsStructureWaypoints = true;
        return config;
    }

    static WaypointerConfig legacyConfigCodeDefaults() {
        WaypointerConfig config = new WaypointerConfig();
        config.crystalHollowsStructureWaypoints = true;
        config.exportIncludeNames = true;
        config.exportIncludeColors = true;
        config.exportIncludeRadii = true;
        config.exportIncludeWaypointFlags = true;
        config.exportIncludeGroupMeta = true;
        config.exportIncludeZone = true;
        return config;
    }

    public static WaypointerConfig load() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve(Waypointer.MOD_ID);
        return load(dir.resolve(FILE_NAME));
    }

    static WaypointerConfig load(Path file) {
        WaypointerConfig config;
        IOException writeBlockCause = null;
        try {
            if (Files.exists(file)) {
                String raw = readWithRetries(file);
                config = fromJson(raw);
            } else {
                config = new WaypointerConfig();
            }
        } catch (CharacterCodingException undecodable) {
            Waypointer.LOGGER.error("Config is not valid text, using defaults", undecodable);
            config = new WaypointerConfig();
            writeBlockCause = quarantineInvalidFile(file, undecodable);
        } catch (IOException unreadable) {
            // The file may be fine and only locked or briefly unavailable: never move or overwrite it.
            Waypointer.LOGGER.error(
                    "Config at {} could not be read; using defaults for this session and blocking writes to preserve the original file",
                    file, unreadable);
            config = new WaypointerConfig();
            config.writesBlockedForUnreadFile = true;
        } catch (UnsupportedFutureSchemaException future) {
            Waypointer.LOGGER.error(
                    "Config at {} uses newer schema version {} (current {}); using defaults for this session and blocking writes to preserve the original file",
                    file, future.schemaVersion, CONFIG_SCHEMA_VERSION);
            config = new WaypointerConfig();
            config.writesBlockedForFutureSchema = true;
        } catch (Exception e) {
            Waypointer.LOGGER.error("Failed to read config, using defaults", e);
            config = new WaypointerConfig();
            writeBlockCause = quarantineInvalidFile(file, e);
        }
        config.file = file;
        config.writeBlockCause = writeBlockCause;
        config.saver = new AsyncSaver("config", config::writeToDisk, SAVE_DEBOUNCE_MS);
        if (config.migratedDuringLoad) config.save();
        return config;
    }
    private static String readWithRetries(Path file) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < READ_ATTEMPTS; attempt++) {
            try {
                return Files.readString(file);
            } catch (CharacterCodingException undecodable) {
                throw undecodable;
            } catch (IOException busy) {
                last = busy;
                try {
                    Thread.sleep(READ_RETRY_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw last;
    }

    /** One mistyped value must not cost every other setting: fields Gson cannot read fall back to defaults. */
    private static WaypointerConfig readFields(JsonObject root) {
        try {
            return GSON.fromJson(root, WaypointerConfig.class);
        } catch (RuntimeException mistyped) {
            List<String> dropped = new ArrayList<>();
            for (String key : List.copyOf(root.keySet())) {
                JsonObject single = new JsonObject();
                single.add(key, root.get(key));
                try {
                    GSON.fromJson(single, WaypointerConfig.class);
                } catch (RuntimeException unreadable) {
                    root.remove(key);
                    dropped.add(key);
                }
            }
            if (dropped.isEmpty()) throw mistyped;
            Waypointer.LOGGER.warn("Config values for {} are unreadable; using their defaults", dropped);
            WaypointerConfig config = GSON.fromJson(root, WaypointerConfig.class);
            if (config != null) config.migratedDuringLoad = true;
            return config;
        }
    }

    static WaypointerConfig fromJson(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("config JSON is empty");
        }
        int loadedSchemaVersion = schemaVersion(raw);
        if (loadedSchemaVersion > CONFIG_SCHEMA_VERSION) {
            throw new UnsupportedFutureSchemaException(loadedSchemaVersion);
        }
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
        JsonElement savedNamedStyles = root.remove("namedStyles");
        JsonElement savedZoneStyles = root.remove("zoneStyles");
        JsonElement savedStructureStyles = root.remove("crystalHollowsStyles");
        JsonElement savedPreferredStyle = root.remove("preferredStyleId");
        JsonElement savedDetections = root.remove("crystalHollowsDetections");
        WaypointerConfig config = readFields(root);
        if (config == null) {
            throw new IllegalArgumentException("config JSON is null");
        }
        config.migrateLegacyTempDurationMinutes(raw, loadedSchemaVersion);
        config.migrateSequenceVisibility(raw, loadedSchemaVersion);
        config.migrateEtherwarpAlignmentSound(raw, loadedSchemaVersion);
        config.applyMigrations(loadedSchemaVersion);
        if (config.replaceNonFiniteNumbers()) config.migratedDuringLoad = true;
        if (config.keepStepBackExclusiveOfSkipAhead()) config.migratedDuringLoad = true;

        if (!root.has("labelBackdropOpacity")) config.labelBackdropOpacity = config.labelOpacity();
        // One opacity used to cover previous and next waypoints alike.
        if (!root.has("sequencePreviousOpacity")) config.sequencePreviousOpacity = config.sequenceContextOpacity();
        config.namedStyles = readStyles(savedNamedStyles);
        config.zoneStyles = readStyles(savedZoneStyles);
        config.crystalHollowsStyles = readStyles(savedStructureStyles);
        config.preferredStyleId = savedPreferredStyle != null && savedPreferredStyle.isJsonPrimitive()
                ? savedPreferredStyle.getAsString() : "";
        if (savedDetections != null && savedDetections.isJsonObject()) {
            savedDetections.getAsJsonObject().entrySet().forEach(entry -> {
                if (!entry.getKey().isBlank() && entry.getKey().length() <= 80
                        && entry.getValue().isJsonPrimitive()
                        && entry.getValue().getAsJsonPrimitive().isBoolean()
                        && !entry.getValue().getAsBoolean())
                    config.crystalHollowsDetections.put(entry.getKey(), false);
            });
        }
        config.minimapScale = config.minimapScale();
        config.minimapPositionX = config.minimapPositionX();
        config.minimapPositionY = config.minimapPositionY();
        config.normalizeStylePreferences();
        return config;
    }

    private static final class UnsupportedFutureSchemaException extends IllegalArgumentException {
        private final int schemaVersion;

        private UnsupportedFutureSchemaException(int schemaVersion) {
            super("config schema version " + schemaVersion
                    + " is newer than supported version " + CONFIG_SCHEMA_VERSION);
            this.schemaVersion = schemaVersion;
        }
    }

    private static int schemaVersion(String raw) {
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            if (parsed == null || !parsed.isJsonObject()) return CONFIG_SCHEMA_VERSION;
            JsonObject root = parsed.getAsJsonObject();
            return root.has("configSchemaVersion")
                    ? root.get("configSchemaVersion").getAsInt()
                    : 1;
        } catch (Exception ignored) {
            return CONFIG_SCHEMA_VERSION;
        }
    }
    private void applyMigrations(int schemaVersion) {
        if (schemaVersion < 2) {
            migrateIssue31TempDefaults();
        }
        if (schemaVersion < 5) {
            irisShaderHudFallback = true;
            migratedDuringLoad = true;
        }
        if (schemaVersion < 9 && !exportIncludeNames && !exportIncludeColors && !exportIncludeRadii
                && !exportIncludeWaypointFlags && !exportIncludeGroupMeta && !exportIncludeZone) {
            exportIncludeNames = true;
            exportIncludeColors = true;
            exportIncludeRadii = true;
            exportIncludeWaypointFlags = true;
            exportIncludeGroupMeta = true;
            exportIncludeZone = true;
            migratedDuringLoad = true;
        }
        configSchemaVersion = CONFIG_SCHEMA_VERSION;
    }
    private void migrateSequenceVisibility(String raw, int schemaVersion) {
        if (schemaVersion >= 6) {
            sequencePreviousWaypointCount = sequenceVisibility().previous();
            sequenceNextWaypointCount = sequenceVisibility().next();
            return;
        }
        boolean legacyShowCompleted = true;
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            if (parsed != null && parsed.isJsonObject()) {
                JsonObject root = parsed.getAsJsonObject();
                if (root.has("showCompleted")) {
                    legacyShowCompleted = root.get("showCompleted").getAsBoolean();
                }
            }
        } catch (Exception ignored) {
            legacyShowCompleted = true;
        }
        sequencePreviousWaypointCount = legacyShowCompleted
                ? SequenceVisibility.DEFAULT.previous() : 0;
        showCurrentSequenceWaypoint = true;
        sequenceNextWaypointCount = SequenceVisibility.DEFAULT.next();
        migratedDuringLoad = true;
    }

    private void migrateEtherwarpAlignmentSound(String raw, int schemaVersion) {
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
        if (!root.has("etherwarpAlignmentSoundId") && schemaVersion < 8) {
            // A value of the wrong kind (null, a list) turns the cue off; it must not cost the whole file.
            if (schemaVersion >= 7 && root.has("etherwarpAlignmentSoundType")) {
                JsonElement type = root.get("etherwarpAlignmentSoundType");
                try {
                    etherwarpAlignmentSound = type.isJsonPrimitive()
                            ? EtherwarpAlignmentSound.valueOf(type.getAsString()).id() : "";
                } catch (IllegalArgumentException ignored) {
                    etherwarpAlignmentSound = "";
                }
            } else if (root.has("etherwarpAlignmentSound")) {
                JsonElement legacy = root.get("etherwarpAlignmentSound");
                if (legacy.isJsonPrimitive() && legacy.getAsBoolean()) {
                    etherwarpAlignmentSound = EtherwarpAlignmentSound.EXPERIENCE.id();
                } else if (!legacy.isJsonPrimitive()) {
                    etherwarpAlignmentSound = "";
                }
            }
            migratedDuringLoad = true;
        }
        try {
            etherwarpAlignmentSound = normalizeSoundId(etherwarpAlignmentSound);
        } catch (IllegalArgumentException invalid) {
            Waypointer.LOGGER.warn("Config has an invalid etherwarp alignment sound; turning the cue off");
            etherwarpAlignmentSound = "";
            migratedDuringLoad = true;
        }
    }
    private void migrateLegacyTempDurationMinutes(String raw, int schemaVersion) {
        int originalDurationSec = tempDefaultDurationSec;
        Integer legacyDurationMin = null;
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            if (parsed != null && parsed.isJsonObject()) {
                JsonObject root = parsed.getAsJsonObject();
                if (!root.has("tempDefaultDurationSec") && root.has("tempDefaultDurationMin")) {
                    legacyDurationMin = root.get("tempDefaultDurationMin").getAsInt();
                }
            }
        } catch (Exception ignored) {
            legacyDurationMin = null;
        }

        if (legacyDurationMin != null) {
            int migratedMinutes = schemaVersion < 2 && legacyDurationMin == 10
                    ? 1
                    : legacyDurationMin;
            tempDefaultDurationSec = clampTempDefaultDurationSec((long) migratedMinutes * SECONDS_PER_MINUTE);
        } else {
            tempDefaultDurationSec = clampTempDefaultDurationSec(tempDefaultDurationSec);
        }

        if (tempDefaultDurationSec != originalDurationSec) {
            migratedDuringLoad = true;
        }
    }
    private void migrateIssue31TempDefaults() {
        boolean changed = false;
        if (autoAddChatTempWaypoints) {
            autoAddChatTempWaypoints = false;
            changed = true;
        }
        if (tempDefaultMode == TempMode.UNTIL_REACHED.code()) {
            tempDefaultMode = TempMode.TIME.code();
            changed = true;
        }
        if (changed) {
            migratedDuringLoad = true;
        }
    }

    void invalidateResolvedStyles() {
        resolvedStyles.clear();
        groupStyles.clear();
        styleGeneration++;
    }

    public void save() {
        invalidateResolvedStyles();
        if (saver == null || writesBlockedForFutureSchema || writesBlockedForUnreadFile) return;
        pendingSnapshot = copy();
        saver.markDirty();
    }

    /** Every persisted value, copied field by field: cheap enough for each slider tick. */
    private WaypointerConfig copy() {
        WaypointerConfig copy = new WaypointerConfig();
        copy.configSchemaVersion = configSchemaVersion;
        for (ConfigSetting<?> setting : SETTINGS) setting.copy(copy, this);
        return copy;
    }

    private static Map<String, WaypointStyle> readStyles(JsonElement encoded) {
        Map<String, WaypointStyle> styles = new LinkedHashMap<>();
        if (encoded == null || !encoded.isJsonObject()) return styles;
        encoded.getAsJsonObject().entrySet().forEach(entry -> {
            if (entry.getKey().isBlank() || entry.getKey().length() > 80
                    || !entry.getValue().isJsonObject()) return;
            JsonElement values = entry.getValue().getAsJsonObject().get("values");
            if (values == null || !values.isJsonObject()) return;
            Map<String, String> properties = new LinkedHashMap<>();
            values.getAsJsonObject().entrySet().forEach(property -> {
                if (property.getValue().isJsonPrimitive())
                    properties.put(property.getKey(), property.getValue().getAsString());
            });
            styles.put(entry.getKey(), WaypointStyles.normalize(new WaypointStyle(properties)));
        });
        return styles;
    }

    private void normalizeStylePreferences() {
        if (namedStyles == null) namedStyles = new LinkedHashMap<>();
        if (zoneStyles == null) zoneStyles = new LinkedHashMap<>();
        zoneStyles.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null
                || entry.getValue().isEmpty());
        if (crystalHollowsStyles == null) crystalHollowsStyles = new LinkedHashMap<>();
        namedStyles.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null);
        crystalHollowsStyles.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null);
        preferredStyleId = preferredStyleId == null ? "" : preferredStyleId.strip();
        routeMinRenderDistance = routeMinRenderDistance();
        routeMaxRenderDistance = routeMaxRenderDistance();
        routeLineWidth = routeLineWidth();
        routeLineOpacity = routeLineOpacity();
        beaconWidthScale = beaconWidthScale();
        beaconMotionSpeed = beaconMotionSpeed();
        tracerCenterGap = tracerCenterGap();
        labelBackdropOpacity = labelBackdropOpacity();
        labelDetailDistance = labelDetailDistance();
        completedWaypointOpacity = completedWaypointOpacity();
        currentWaypointOpacity = currentWaypointOpacity();
        upcomingWaypointOpacity = upcomingWaypointOpacity();
        sequenceContextOpacity = sequenceContextOpacity();
        sequencePreviousOpacity = sequencePreviousOpacity();
        waypointIcon = waypointIcon();
    }
    public WaypointStyle namedStyle(String id) { return namedStyles.getOrDefault(id, WaypointStyle.EMPTY); }
    public Map<String, WaypointStyle> namedStyles() { return Collections.unmodifiableMap(new LinkedHashMap<>(namedStyles)); }
    public String preferredStyleId() { return preferredStyleId; }
    public void setPreferredStyleId(String id) { preferredStyleId = id == null ? "" : id.strip(); save(); }
    public void putNamedStyle(String id, WaypointStyle style) {
        if (id == null || id.isBlank() || id.length() > 80 || style == null) return;
        namedStyles.put(id.strip(), style); save();
    }
    public WaypointStyle zoneStyle(String zoneKey) {
        return zoneKey == null ? WaypointStyle.EMPTY : zoneStyles.getOrDefault(zoneKey, WaypointStyle.EMPTY);
    }
    public Map<String, WaypointStyle> zoneStyles() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(zoneStyles));
    }
    public void setZoneStyle(String zoneKey, WaypointStyle style) {
        if (zoneKey == null || zoneKey.isBlank() || zoneKey.length() > 80) return;
        if (style == null || style.isEmpty()) zoneStyles.remove(zoneKey);
        else zoneStyles.put(zoneKey, style);
        save();
    }
    /** Every Crystal Hollows structure's own look, by structure id (a copy). */
    public Map<String, WaypointStyle> crystalHollowsStyles() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(crystalHollowsStyles));
    }
    public WaypointStyle crystalHollowsStyle(String structureId) {
        return crystalHollowsStyles.getOrDefault(structureId, WaypointStyle.EMPTY);
    }
    public void setCrystalHollowsStyle(String structureId, WaypointStyle style) {
        if (structureId == null || structureId.isBlank() || structureId.length() > 80) return;
        if (style == null || style.isEmpty()) crystalHollowsStyles.remove(structureId);
        else crystalHollowsStyles.put(structureId, style);
        save();
    }
    WaypointerConfig unsavedStyleCopy() {
        WaypointerConfig copy = copy();
        copy.resolvedStyleSnapshot = true;
        return copy;
    }
    public WaypointerConfig exportSnapshot() {
        WaypointerConfig copy = unsavedStyleCopy();
        copy.resolvedStyleSnapshot = false;
        return copy;
    }
    static double normalizeEditModePlacementReach(double value) {
        return EDIT_MODE_PLACEMENT_REACH.read(value);
    }

    /** Clamps into {@code range} and saves; a value that is not a number changes nothing. */
    private void setInRange(double value, Range range, DoubleConsumer field) {
        if (!Double.isFinite(value)) return;
        field.accept(range.clampValue(value));
        save();
    }

    public double routeMinRenderDistance() { return ROUTE_RENDER_DISTANCE.read(routeMinRenderDistance); }
    public void setRouteMinRenderDistance(double value) { setInRange(value, ROUTE_RENDER_DISTANCE, v -> routeMinRenderDistance = v); }
    public double routeMaxRenderDistance() { return ROUTE_RENDER_DISTANCE.read(routeMaxRenderDistance); }
    public void setRouteMaxRenderDistance(double value) { setInRange(value, ROUTE_RENDER_DISTANCE, v -> routeMaxRenderDistance = v); }
    public double routeLineWidth() { return ROUTE_LINE_WIDTH.read(routeLineWidth); }
    public void setRouteLineWidth(double value) { setInRange(value, ROUTE_LINE_WIDTH, v -> routeLineWidth = v); }
    public double routeLineOpacity() { return ROUTE_LINE_OPACITY.read(routeLineOpacity); }
    public void setRouteLineOpacity(double value) { setInRange(value, ROUTE_LINE_OPACITY, v -> routeLineOpacity = v); }
    public double beaconWidthScale() { return BEACON_WIDTH_SCALE.read(beaconWidthScale); }
    public void setBeaconWidthScale(double value) { setInRange(value, BEACON_WIDTH_SCALE, v -> beaconWidthScale = v); }
    public double beaconMotionSpeed() { return BEACON_MOTION_SPEED.read(beaconMotionSpeed); }
    public void setBeaconMotionSpeed(double value) { setInRange(value, BEACON_MOTION_SPEED, v -> beaconMotionSpeed = v); }
    public double tracerCenterGap() { return TRACER_CENTER_GAP.read(tracerCenterGap); }
    public void setTracerCenterGap(double value) { setInRange(value, TRACER_CENTER_GAP, v -> tracerCenterGap = v); }
    public double labelBackdropOpacity() { return LABEL_BACKDROP_OPACITY.read(labelBackdropOpacity); }
    public void setLabelBackdropOpacity(double value) { setInRange(value, LABEL_BACKDROP_OPACITY, v -> labelBackdropOpacity = v); }
    public double labelDetailDistance() { return LABEL_DETAIL_DISTANCE.read(labelDetailDistance); }
    public void setLabelDetailDistance(double value) { setInRange(value, LABEL_DETAIL_DISTANCE, v -> labelDetailDistance = v); }
    public double completedWaypointOpacity() { return COMPLETED_WAYPOINT_OPACITY.read(completedWaypointOpacity); }
    public void setCompletedWaypointOpacity(double value) { setInRange(value, COMPLETED_WAYPOINT_OPACITY, v -> completedWaypointOpacity = v); }
    public double currentWaypointOpacity() { return CURRENT_WAYPOINT_OPACITY.read(currentWaypointOpacity); }
    public void setCurrentWaypointOpacity(double value) { setInRange(value, CURRENT_WAYPOINT_OPACITY, v -> currentWaypointOpacity = v); }
    public double upcomingWaypointOpacity() { return UPCOMING_WAYPOINT_OPACITY.read(upcomingWaypointOpacity); }
    public void setUpcomingWaypointOpacity(double value) { setInRange(value, UPCOMING_WAYPOINT_OPACITY, v -> upcomingWaypointOpacity = v); }
    public double sequenceContextOpacity() { return SEQUENCE_CONTEXT_OPACITY.read(sequenceContextOpacity); }
    public void setSequenceContextOpacity(double value) { setInRange(value, SEQUENCE_CONTEXT_OPACITY, v -> sequenceContextOpacity = v); }
    /** Opacity of the waypoints already passed in a sequence route, while prev/next dimming is on. */
    public double sequencePreviousOpacity() { return SEQUENCE_PREVIOUS_OPACITY.read(sequencePreviousOpacity); }
    public void setSequencePreviousOpacity(double value) { setInRange(value, SEQUENCE_PREVIOUS_OPACITY, v -> sequencePreviousOpacity = v); }
    public boolean routeLineDashed() { return routeLineDashed; }
    public void setRouteLineDashed(boolean value) { routeLineDashed = value; save(); }
    public boolean tracerEdgeArrow() { return tracerEdgeArrow; }
    public void setTracerEdgeArrow(boolean value) { tracerEdgeArrow = value; save(); }
    public boolean labelShowRouteName() { return labelShowRouteName; }
    public void setLabelShowRouteName(boolean value) { labelShowRouteName = value; save(); }
    public boolean labelShowCoordinates() { return labelShowCoordinates; }
    public void setLabelShowCoordinates(boolean value) { labelShowCoordinates = value; save(); }
    public boolean labelDetailOnDemand() { return labelDetailOnDemand; }
    public void setLabelDetailOnDemand(boolean value) { labelDetailOnDemand = value; save(); }
    public boolean preventLabelOverlap() { return preventLabelOverlap; }
    public void setPreventLabelOverlap(boolean value) { preventLabelOverlap = value; save(); }
    public boolean showWaypointRoleBadge() { return showWaypointRoleBadge; }
    public void setShowWaypointRoleBadge(boolean value) { showWaypointRoleBadge = value; save(); }

    public static boolean isValidWaypointIcon(String icon) {
        return icon != null && (BUILT_IN_ICONS.contains(icon)
                || icon.startsWith(CUSTOM_ICON_PREFIX) && CUSTOM_ICON.matcher(icon).matches());
    }

    /** Read for every label every frame, so a value checked once is not checked again. */
    public String waypointIcon() {
        String icon = waypointIcon;
        if (icon == validatedIcon) return icon;
        if (!isValidWaypointIcon(icon)) return "NONE";
        validatedIcon = icon;
        return icon;
    }
    public void setWaypointIcon(String value) {
        waypointIcon = value == null ? "NONE" : value.toUpperCase(Locale.ROOT);
        waypointIcon = waypointIcon();
        save();
    }

    public void flush() {
        if (saver != null) saver.flush();
    }

    private void writeToDisk() {
        if (file == null || writesBlockedForFutureSchema || writesBlockedForUnreadFile) return;
        if (writeBlockCause != null) {
            IOException retryFailure = quarantineInvalidFile(file, writeBlockCause);
            if (retryFailure != null) {
                writeBlockCause = retryFailure;
                throw new UncheckedIOException(
                        "Cannot save config until the invalid file is preserved: " + file,
                        retryFailure);
            }
            writeBlockCause = null;
        }
        WaypointerConfig snapshot = pendingSnapshot;
        if (snapshot == null) return;
        String json = GSON.toJson(snapshot);
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Storage.writeDurably(tmp, json);
            FileMoves.replace(tmp, file);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write config to " + file, e);
        }
    }

    private static IOException quarantineInvalidFile(Path file, Exception cause) {
        if (file == null || Files.notExists(file)) return null;
        Path quarantine = file.resolveSibling(file.getFileName() + ".invalid");
        int suffix = 1;
        while (Files.exists(quarantine)) {
            quarantine = file.resolveSibling(file.getFileName() + ".invalid." + suffix++);
        }
        try {
            Files.move(file, quarantine);
            Waypointer.LOGGER.error("Invalid config moved from {} to {}", file, quarantine, cause);
            return null;
        } catch (IOException quarantineFailure) {
            if (Files.notExists(file)) return null;
            Waypointer.LOGGER.error(
                    "Invalid config at {} could not be preserved; saves are blocked to prevent data loss",
                    file, quarantineFailure);
            return quarantineFailure;
        }
    }

    public int configSchemaVersion()               { return configSchemaVersion; }
    public double defaultReachRadius()        { return Waypoint.normalizeDefaultRadius(defaultReachRadius); }
    public boolean routesFollowDefaultReachRadius() { return routesFollowDefaultReachRadius; }
    public boolean shareCodesWithoutAngleBrackets() { return shareCodesWithoutAngleBrackets; }
    public boolean inWorldLabels() { return inWorldLabels; }
    public boolean inWorldTracers() { return inWorldTracers; }
    public boolean detectHudCaching() { return detectHudCaching; }
    public boolean updateChecks() { return updateChecks; }
    public double editModePlacementReach()    { return normalizeEditModePlacementReach(editModePlacementReach); }
    public boolean resetProgressOnWorldJoin() { return resetProgressOnWorldJoin; }
    public boolean restartRouteWhenComplete() { return restartRouteWhenComplete; }
    public boolean showRouteIndicesInGui()    { return showRouteIndicesInGui; }
    public boolean showRouteIdsInMenus()      { return showRouteIdsInMenus; }
    public boolean keepSubwaypointsVisibleUntilNextWaypoint() {
        return keepSubwaypointsVisibleUntilNextWaypoint;
    }
    public boolean allowBackwardProgress() { return allowBackwardProgress; }
    public int defaultWaypointColor()         { return defaultWaypointColor & 0xFFFFFF; }
    public int[] waypointPainterPalette() {
        int[] source = waypointPainterPalette;
        if (source == null || source.length != WaypointPaint.PALETTE_SIZE) {
            return WaypointPaint.defaultPalette(defaultWaypointColor());
        }
        int[] copy = source.clone();
        for (int i = 0; i < copy.length; i++) copy[i] &= 0xFFFFFF;
        return copy;
    }
    public boolean hasWaypointPainterPalette() {
        return waypointPainterPalette != null
                && waypointPainterPalette.length == WaypointPaint.PALETTE_SIZE;
    }
    public WaypointPaint waypointPainterDefaultPaint() {
        if (waypointPainterDefaultPaintCache != null) return waypointPainterDefaultPaintCache;
        if (waypointPainterDefaultPalette == null || waypointPainterDefaultPixels == null) return null;
        try {
            waypointPainterDefaultPaintCache = new WaypointPaint(waypointPainterDefaultPalette,
                    WaypointPaint.decodePixels(waypointPainterDefaultPixels));
            return waypointPainterDefaultPaintCache;
        } catch (RuntimeException invalidPaint) {
            waypointPainterDefaultPalette = null;
            waypointPainterDefaultPixels = null;
            return null;
        }
    }
    public int tracerColor()                  { return tracerColor & 0xFFFFFF; }
    public boolean matchTracerToWaypointColor() { return matchTracerToWaypointColor; }
    public double tracerOpacity()             { return TRACER_OPACITY.read(tracerOpacity); }
    public double tracerThickness()           { return LINE_THICKNESS.read(tracerThickness); }
    public double waypointOutlineThickness()  { return OUTLINE_THICKNESS.read(waypointOutlineThickness); }
    public boolean renderAntialiasing() { return renderAntialiasing; }
    public void setRenderAntialiasing(boolean value) {
        renderAntialiasing = value;
        save();
    }
    public double waypointMarkerScale()       { return MARKER_SCALE.read(waypointMarkerScale); }
    public double waypointOutlineOpacity()    { return OUTLINE_OPACITY.read(waypointOutlineOpacity); }
    public boolean matchWaypointOutlineToWaypointColor() { return matchWaypointOutlineToWaypointColor; }
    public int waypointOutlineColor()         { return waypointOutlineColor & 0xFFFFFF; }
    public double beaconOpacity()             { return BEACON_OPACITY.read(beaconOpacity); }
    public boolean showWaypointNames()        { return showWaypointNames; }
    public boolean numberUnnamedWaypoints()   { return numberUnnamedWaypoints; }
    public boolean showWaypointDistances()    { return showWaypointDistances; }
    public boolean showRouteProgress()        { return showRouteProgress; }
    public boolean labelFollowCameraEffects() { return labelFollowCameraEffects; }
    public double labelOpacity()              { return LABEL_OPACITY.read(labelOpacity); }
    public double labelScale()                { return LABEL_SCALE.read(labelScale); }
    public boolean scaleWaypointTextWithDistance() { return scaleWaypointTextWithDistance; }
    public boolean matchWaypointTextToWaypointColor() { return matchWaypointTextToWaypointColor; }
    public int labelTextColor() { return labelTextColor & 0xFFFFFF; }
    public boolean labelColorForAllText() { return labelColorForAllText; }

    public int waypointSkipFadeMs() { return SKIP_FADE_MS.read(waypointSkipFadeMs); }
    public void setWaypointSkipFadeMs(int value) {
        waypointSkipFadeMs = SKIP_FADE_MS.read(value);
        save();
    }

    public boolean showCompleted()            { return sequenceVisibility().previous() > 0; }
    public int sequencePreviousWaypointCount() { return sequenceVisibility().previous(); }
    public boolean showCurrentSequenceWaypoint() { return showCurrentSequenceWaypoint; }
    public int sequenceNextWaypointCount() { return sequenceVisibility().next(); }
    public boolean colorSequenceWaypointsByRole() { return colorSequenceWaypointsByRole; }
    public int sequencePreviousWaypointColor() { return sequencePreviousWaypointColor & 0xFFFFFF; }
    public int sequenceCurrentWaypointColor() { return sequenceCurrentWaypointColor & 0xFFFFFF; }
    public int sequenceNextWaypointColor() { return sequenceNextWaypointColor & 0xFFFFFF; }
    public SequenceVisibility sequenceVisibility() {
        return new SequenceVisibility(sequencePreviousWaypointCount,
                showCurrentSequenceWaypoint, sequenceNextWaypointCount);
    }
    public boolean showTracer()               { return showTracer; }
    public boolean dimSequenceContextWaypoints() { return dimSequenceContextWaypoints; }
    public boolean hideTracerOnStaticRoutes() { return hideTracerOnStaticRoutes; }
    public boolean hideWaypointsNearPlayer()  { return hideWaypointsNearPlayer; }
    public double hideWaypointsNearRadius()   { return NEAR_HIDE_RADIUS.read(hideWaypointsNearRadius); }
    public boolean hideWaypointLabelsNearPlayer() { return hideWaypointLabelsNearPlayer; }
    public double hideWaypointLabelsNearRadius() { return NEAR_HIDE_RADIUS.read(hideWaypointLabelsNearRadius); }
    public boolean showLabels() { return showLabels; }
    public double labelMaxDistance() { return LABEL_MAX_DISTANCE.read(labelMaxDistance); }
    public boolean hideReachedStaticWaypointsUntilCycleComplete() { return hideReachedStaticWaypointsUntilCycleComplete; }
    public boolean skipAheadOnlyVisibleWaypoints() { return skipAheadOnlyVisibleWaypoints; }
    public boolean showRouteLines()           { return showRouteLines; }
    public boolean useEtherwarpHeight()       { return useEtherwarpHeight; }
    public boolean lineOfSightOnly()          { return lineOfSightOnly; }
    public boolean showDungeonEntryPathToFirstWaypoint() {
        return showDungeonEntryPathToFirstWaypoint || showDungeonEntryPathToFollowingWaypoints;
    }
    public boolean showDungeonEntryPathToFollowingWaypoints() { return showDungeonEntryPathToFollowingWaypoints; }
    public int dungeonEntryPathColor()        { return dungeonEntryPathColor & 0xFFFFFF; }
    public String etherwarpAlignmentSound() {
        return etherwarpAlignmentSound == null ? "" : etherwarpAlignmentSound;
    }
    public int routeLineColor()               { return routeLineColor & 0xFFFFFF; }
    public boolean showLabelBackdrop()        { return showLabelBackdrop; }
    public boolean showLabelTextShadow()      { return showLabelTextShadow; }
    public int maxWaypointLabels()            { return WAYPOINT_LABEL_COUNT.read(maxWaypointLabels); }
    public double maxStaticWaypointRenderDistance() {
        return STATIC_RENDER_DISTANCE.read(maxStaticWaypointRenderDistance);
    }
    public double labelHeightOffset()         { return labelHeightOffset; }
    public BoxStyle boxStyle()                { return boxStyle == null ? BoxStyle.FILLED_OUTLINED : boxStyle; }
    public BeaconBeamMode beaconBeamMode()    {
        return beaconBeamMode == null ? BeaconBeamMode.OFF : beaconBeamMode;
    }
    public boolean beaconBeamExtendsBelowWaypoint() { return beaconBeamExtendsBelowWaypoint; }
    public boolean useBeaconBeamTextures() { return useBeaconBeamTextures; }
    public boolean editSounds() { return editSounds; }
    public boolean showEditModeSubtitle() { return showEditModeSubtitle; }
    public double menuOpacity() { return MENU_OPACITY.read(menuOpacity); }
    public void setMenuOpacity(double value) { setInRange(value, MENU_OPACITY, v -> menuOpacity = v); }
    public boolean showChatCoordBlockButton() { return showChatCoordBlockButton; }
    public boolean chatCoordDetection()       { return chatCoordDetection; }
    public boolean showWaypointChatShareButtons() { return showWaypointChatShareButtons; }
    public List<String> chatCoordSenderBlacklist() {
        ensureChatCoordSenderBlacklist();
        return List.copyOf(chatCoordSenderBlacklist);
    }
    public boolean isChatCoordSenderBlacklisted(String senderName) {
        String normalized = normalizeChatCoordSender(senderName);
        if (normalized.isEmpty()) return false;
        ensureChatCoordSenderBlacklist();
        for (String blocked : chatCoordSenderBlacklist) {
            if (blocked.equalsIgnoreCase(normalized)) return true;
        }
        return false;
    }
    public boolean autoAddChatTempWaypoints() { return autoAddChatTempWaypoints; }
    public boolean placeNewWaypointsBelowPlayer() { return placeNewWaypointsBelowPlayer; }
    public boolean focusTempWaypoints()       { return focusTempWaypoints; }
    public boolean chatCodecDetection()       { return chatCodecDetection; }
    public boolean showContributorBadges()    { return showContributorBadges; }
    public WaypointGroup.GradientMode importedRouteColorMode() {
        return importedRouteColorMode == null
                ? WaypointGroup.GradientMode.STATIC
                : importedRouteColorMode;
    }
    public int importedRouteDefaultColor()     { return importedRouteDefaultColor & 0xFFFFFF; }
    public boolean exportIncludeNames()        { return exportIncludeNames; }
    public boolean exportIncludeColors()       { return exportIncludeColors; }
    public boolean exportIncludeRadii()        { return exportIncludeRadii; }
    public boolean exportIncludeWaypointFlags(){ return exportIncludeWaypointFlags; }
    public boolean exportIncludeGroupMeta()    { return exportIncludeGroupMeta; }
    public boolean exportIncludeZone()         { return exportIncludeZone; }
    public boolean dungeonWaypointsFeatureEnabled() { return dungeonWaypointsFeatureEnabled; }
    public boolean skipAheadMechanicEnabled() { return skipAheadMechanicEnabled; }
    public boolean crystalHollowsMinimap() { return crystalHollowsMinimap; }
    public int crystalHollowsMinimapSize() { return MINIMAP_SIZE.read(crystalHollowsMinimapSize); }
    public int crystalHollowsMinimapCorner() { return MINIMAP_CORNER.read(crystalHollowsMinimapCorner); }
    public boolean crystalHollowsMinimapLabels() { return crystalHollowsMinimapLabels; }
    public double minimapScale() { return MINIMAP_SCALE.read(minimapScale); }
    public boolean minimapCustomPosition() { return minimapCustomPosition; }
    public double minimapPositionX() { return MINIMAP_POSITION.read(minimapPositionX); }
    public double minimapPositionY() { return MINIMAP_POSITION.read(minimapPositionY); }
    public boolean crystalHollowsDetectionEnabled(String structureId) {
        return !Boolean.FALSE.equals(crystalHollowsDetections.get(structureId));
    }
    public boolean crystalHollowsEnabled() { return crystalHollowsEnabled; }
    public boolean crystalHollowsStructureWaypoints() { return crystalHollowsStructureWaypoints; }
    public boolean crystalHollowsHideStructuresFolder() { return crystalHollowsHideStructuresFolder; }
    public boolean crystalHollowsShowRoughMarkers() { return crystalHollowsShowRoughMarkers; }
    public boolean crystalHollowsEntityDetection() { return crystalHollowsEntityDetection; }
    public boolean crystalHollowsChatDetection() { return crystalHollowsChatDetection; }
    public boolean coordinateShareHelper() { return coordinateShareHelper; }
    public boolean crystalHollowsMetalDetector() { return crystalHollowsMetalDetector; }
    public boolean mineshaftCorpseWaypoints() { return mineshaftCorpseWaypoints; }
    public boolean crystalHollowsRemoteSharing() { return crystalHollowsRemoteSharing; }
    public boolean crystalHollowsSkyblockerSharing() { return crystalHollowsSkyblockerSharing; }
    public boolean crystalHollowsWishingCompassSolver() { return crystalHollowsWishingCompassSolver; }
    public boolean crystalHollowsCompassRays() { return crystalHollowsCompassRays; }
    public boolean crystalHollowsAnnounceDetections() { return crystalHollowsAnnounceDetections; }
    public boolean crystalHollowsNucleusWaypoints() { return crystalHollowsNucleusWaypoints; }
    public boolean crystalHollowsCompassAutoFocus() { return crystalHollowsCompassAutoFocus; }
    public boolean crystalHollowsCompassTracers() { return crystalHollowsCompassTracers; }
    public boolean crystalHollowsTracers() { return crystalHollowsTracers; }
    public boolean irisShaderHudFallback()      { return irisShaderHudFallback; }
    /** The {@link TempMode#code()} of {@link #defaultTempMode()}, the number config.json stores. */
    public int tempDefaultMode() {
        return defaultTempMode().code();
    }
    /** How new temporary waypoints expire: {@link TempMode#TIME} unless the player chose otherwise. */
    public TempMode defaultTempMode() {
        return TempMode.isTemporaryCode(tempDefaultMode) ? TempMode.fromCode(tempDefaultMode) : TempMode.TIME;
    }
    public int tempDefaultDurationSec() {
        return clampTempDefaultDurationSec(tempDefaultDurationSec);
    }
    public int tempDefaultDurationMin() {
        int roundedUpMinutes = (tempDefaultDurationSec() + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE;
        return clamp(roundedUpMinutes, 1, 24 * 60);
    }
    public long defaultTempExpiresAtMillis(long nowMillis) {
        return defaultTempMode() == TempMode.TIME
                ? nowMillis + (long) tempDefaultDurationSec() * 1_000L
                : 0L;
    }

    public void setDefaultReachRadius(double v)        { changeDefaultReachRadius(v); save(); }
    public void setRoutesFollowDefaultReachRadius(boolean v) { this.routesFollowDefaultReachRadius = v; save(); }
    public void setShareCodesWithoutAngleBrackets(boolean v) { this.shareCodesWithoutAngleBrackets = v; save(); }
    public void setInWorldLabels(boolean v) { this.inWorldLabels = v; save(); }
    public void setInWorldTracers(boolean v) { this.inWorldTracers = v; save(); }
    public void setDetectHudCaching(boolean v) { this.detectHudCaching = v; save(); }
    public void setUpdateChecks(boolean v) { this.updateChecks = v; save(); }

    public interface DefaultReachRadiusListener {
        void changed(double previous, double current);
    }

    public void setDefaultReachRadiusListener(DefaultReachRadiusListener listener) {
        this.defaultReachRadiusListener = listener;
    }

    private void changeDefaultReachRadius(double v) {
        double previous = defaultReachRadius();
        defaultReachRadius = Waypoint.normalizeDefaultRadius(v);
        double current = defaultReachRadius();
        if (defaultReachRadiusListener != null && Double.compare(previous, current) != 0) {
            defaultReachRadiusListener.changed(previous, current);
        }
    }
    public void setEditModePlacementReach(double v)    { this.editModePlacementReach = normalizeEditModePlacementReach(v); save(); }
    public void setResetProgressOnWorldJoin(boolean v) { this.resetProgressOnWorldJoin = v; save(); }
    public void setRestartRouteWhenComplete(boolean v) { this.restartRouteWhenComplete = v; save(); }
    public void setShowRouteIndicesInGui(boolean v)    { this.showRouteIndicesInGui = v; save(); }
    public void setShowRouteIdsInMenus(boolean v)      { this.showRouteIdsInMenus = v; save(); }
    public void setKeepSubwaypointsVisibleUntilNextWaypoint(boolean v) {
        this.keepSubwaypointsVisibleUntilNextWaypoint = v;
        save();
    }
    /** Stepping back and skipping ahead pull the route opposite ways, so one turns the other off. */
    public void setAllowBackwardProgress(boolean v) {
        this.allowBackwardProgress = v;
        if (v) this.skipAheadMechanicEnabled = false;
        save();
    }
    public void setDefaultWaypointColor(int v)         { this.defaultWaypointColor = v & 0xFFFFFF; save(); }
    /** Keeps the colours masked to RGB; a palette without exactly 16 colours is refused, like other invalid input. */
    public boolean setWaypointPainterPalette(int[] palette) {
        if (palette == null || palette.length != WaypointPaint.PALETTE_SIZE) return false;
        waypointPainterPalette = palette.clone();
        for (int i = 0; i < waypointPainterPalette.length; i++) {
            waypointPainterPalette[i] &= 0xFFFFFF;
        }
        save();
        return true;
    }

    public String waypointPaint() {
        WaypointPaint paint = waypointPainterDefaultPaint();
        return paint == null ? "" : paint.toCode();
    }
    public void setWaypointPaint(String code) {
        setWaypointPainterDefaultPaint(code == null || code.isEmpty() ? null : WaypointPaint.fromCode(code));
    }
    public void setWaypointPainterDefaultPaint(WaypointPaint paint) {
        waypointPainterDefaultPalette = paint == null ? null : paint.paletteCopy();
        waypointPainterDefaultPixels = paint == null ? null : paint.pixelsBase64();
        waypointPainterDefaultPaintCache = paint;
        save();
    }
    public void setTracerColor(int v)                  { this.tracerColor = v & 0xFFFFFF; save(); }
    public void setMatchTracerToWaypointColor(boolean v) { this.matchTracerToWaypointColor = v; save(); }
    public void setTracerOpacity(double v) { setInRange(v, TRACER_OPACITY, value -> tracerOpacity = value); }
    public void setTracerThickness(double v) { setInRange(v, LINE_THICKNESS, value -> tracerThickness = value); }
    public void setWaypointOutlineThickness(double v) {
        setInRange(v, OUTLINE_THICKNESS, value -> waypointOutlineThickness = value);
    }
    public void setWaypointMarkerScale(double v) { setInRange(v, MARKER_SCALE, value -> waypointMarkerScale = value); }
    public void setWaypointOutlineOpacity(double v) {
        setInRange(v, OUTLINE_OPACITY, value -> waypointOutlineOpacity = value);
    }
    public void setMatchWaypointOutlineToWaypointColor(boolean v) {
        this.matchWaypointOutlineToWaypointColor = v;
        save();
    }
    public void setWaypointOutlineColor(int v)         { this.waypointOutlineColor = v & 0xFFFFFF; save(); }
    public void setBeaconOpacity(double v) { setInRange(v, BEACON_OPACITY, value -> beaconOpacity = value); }
    public void setShowWaypointNames(boolean v)        { this.showWaypointNames = v; save(); }
    public void setNumberUnnamedWaypoints(boolean v)   { this.numberUnnamedWaypoints = v; save(); }
    public void setShowWaypointDistances(boolean v)    { this.showWaypointDistances = v; save(); }
    public void setShowRouteProgress(boolean v)        { this.showRouteProgress = v; save(); }
    public void setLabelFollowCameraEffects(boolean v) { this.labelFollowCameraEffects = v; save(); }
    public void setLabelOpacity(double v) { setInRange(v, LABEL_OPACITY, value -> labelOpacity = value); }
    public void setLabelScale(double v) { setInRange(v, LABEL_SCALE, value -> labelScale = value); }
    public void setScaleWaypointTextWithDistance(boolean v) { this.scaleWaypointTextWithDistance = v; save(); }
    public void setMatchWaypointTextToWaypointColor(boolean v) { this.matchWaypointTextToWaypointColor = v; save(); }
    public void setLabelTextColor(int v) { this.labelTextColor = v & 0xFFFFFF; save(); }
    public void setLabelColorForAllText(boolean v) { this.labelColorForAllText = v; save(); }

    public void setShowCompleted(boolean v) {
        this.sequencePreviousWaypointCount = v ? SequenceVisibility.DEFAULT.previous() : 0;
        save();
    }
    public void setSequencePreviousWaypointCount(int v) {
        this.sequencePreviousWaypointCount = new SequenceVisibility(v, true, 0).previous();
        save();
    }
    public void setShowCurrentSequenceWaypoint(boolean v) {
        this.showCurrentSequenceWaypoint = v;
        save();
    }
    public void setSequenceNextWaypointCount(int v) {
        this.sequenceNextWaypointCount = new SequenceVisibility(0, true, v).next();
        save();
    }
    public void setColorSequenceWaypointsByRole(boolean v) {
        this.colorSequenceWaypointsByRole = v;
        save();
    }
    public void setSequencePreviousWaypointColor(int v) {
        this.sequencePreviousWaypointColor = v & 0xFFFFFF;
        save();
    }
    public void setSequenceCurrentWaypointColor(int v) {
        this.sequenceCurrentWaypointColor = v & 0xFFFFFF;
        save();
    }
    public void setSequenceNextWaypointColor(int v) {
        this.sequenceNextWaypointColor = v & 0xFFFFFF;
        save();
    }
    public void setShowTracer(boolean v)               { this.showTracer = v; save(); }
    public void setDimSequenceContextWaypoints(boolean v) { this.dimSequenceContextWaypoints = v; save(); }
    public void setHideTracerOnStaticRoutes(boolean v) { this.hideTracerOnStaticRoutes = v; save(); }
    public void setHideWaypointsNearPlayer(boolean v) { this.hideWaypointsNearPlayer = v; save(); }
    public void setHideWaypointsNearRadius(double v) {
        setInRange(v, NEAR_HIDE_RADIUS, value -> hideWaypointsNearRadius = value);
    }
    public void setHideWaypointLabelsNearPlayer(boolean v) {
        this.hideWaypointLabelsNearPlayer = v;
        save();
    }
    public void setShowLabels(boolean v) {
        this.showLabels = v;
        save();
    }
    /** Not a number means no limit (0), unlike the other ranges, which ignore it. */
    public void setLabelMaxDistance(double v) {
        this.labelMaxDistance = Double.isFinite(v) ? LABEL_MAX_DISTANCE.clampValue(v) : 0.0;
        save();
    }
    public void setHideWaypointLabelsNearRadius(double v) {
        setInRange(v, NEAR_HIDE_RADIUS, value -> hideWaypointLabelsNearRadius = value);
    }
    public void setHideReachedStaticWaypointsUntilCycleComplete(boolean v) {
        this.hideReachedStaticWaypointsUntilCycleComplete = v;
        save();
    }
    public void setSkipAheadOnlyVisibleWaypoints(boolean v) {
        this.skipAheadOnlyVisibleWaypoints = v;
        save();
    }
    public void setShowRouteLines(boolean v) {
        this.showRouteLines = v;
        save();
    }
    public void setLineOfSightOnly(boolean v) {
        this.lineOfSightOnly = v;
        save();
    }
    public void setUseEtherwarpHeight(boolean v) {
        this.useEtherwarpHeight = v;
        save();
    }
    public void setShowDungeonEntryPathToFirstWaypoint(boolean v) {
        this.showDungeonEntryPathToFirstWaypoint = v;
        if (!v) this.showDungeonEntryPathToFollowingWaypoints = false;
        save();
    }
    public void setShowDungeonEntryPathToFollowingWaypoints(boolean v) {
        this.showDungeonEntryPathToFollowingWaypoints = v;
        save();
    }
    public void setDungeonEntryPathColor(int v) {
        this.dungeonEntryPathColor = v & 0xFFFFFF;
        save();
    }
    public void setEtherwarpAlignmentSound(EtherwarpAlignmentSound v) {
        setEtherwarpAlignmentSound(v == null ? "" : v.id());
    }

    public void setEtherwarpAlignmentSound(String value) {
        this.etherwarpAlignmentSound = normalizeSoundId(value);
        save();
    }

    public static boolean isValidSoundId(String value) {
        return value != null && value.length() <= 256
                && (value.isBlank() || Identifier.tryParse(value.trim()) != null);
    }

    private static String normalizeSoundId(String value) {
        if (value == null || value.isBlank()) return "";
        if (!isValidSoundId(value)) throw new IllegalArgumentException("Invalid Minecraft sound ID");
        Identifier id = Identifier.parse(value.trim());
        return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
    }
    public void setRouteLineColor(int v) {
        this.routeLineColor = v & 0xFFFFFF;
        save();
    }
    public void setShowChatCoordBlockButton(boolean v) { this.showChatCoordBlockButton = v; save(); }
    public void setChatCoordDetection(boolean v)       { this.chatCoordDetection = v; save(); }
    public boolean addChatCoordSenderBlacklist(String senderName) {
        String normalized = normalizeChatCoordSender(senderName);
        if (normalized.isEmpty() || isChatCoordSenderBlacklisted(normalized)) return false;
        ensureChatCoordSenderBlacklist();
        chatCoordSenderBlacklist.add(normalized);
        save();
        return true;
    }
    public boolean removeChatCoordSenderBlacklist(String senderName) {
        String normalized = normalizeChatCoordSender(senderName);
        if (normalized.isEmpty()) return false;
        ensureChatCoordSenderBlacklist();
        for (int i = 0; i < chatCoordSenderBlacklist.size(); i++) {
            if (chatCoordSenderBlacklist.get(i).equalsIgnoreCase(normalized)) {
                chatCoordSenderBlacklist.remove(i);
                save();
                return true;
            }
        }
        return false;
    }
    public boolean toggleChatCoordSenderBlacklist(String senderName) {
        return removeChatCoordSenderBlacklist(senderName)
                ? false
                : addChatCoordSenderBlacklist(senderName);
    }
    public void setAutoAddChatTempWaypoints(boolean v) { this.autoAddChatTempWaypoints = v; save(); }
    public void setPlaceNewWaypointsBelowPlayer(boolean v) { this.placeNewWaypointsBelowPlayer = v; save(); }
    public void setFocusTempWaypoints(boolean v)       { this.focusTempWaypoints = v; save(); }
    public void setShowWaypointChatShareButtons(boolean v) { this.showWaypointChatShareButtons = v; save(); }
    public void setChatCodecDetection(boolean v)       { this.chatCodecDetection = v; save(); }
    public void setShowContributorBadges(boolean v)    { this.showContributorBadges = v; save(); }
    public void setImportedRouteColorMode(WaypointGroup.GradientMode v) {
        this.importedRouteColorMode = v == null ? WaypointGroup.GradientMode.STATIC : v;
        save();
    }
    public void setImportedRouteDefaultColor(int v) {
        this.importedRouteDefaultColor = v & 0xFFFFFF;
        save();
    }
    public void setExportIncludeNames(boolean v)        { this.exportIncludeNames = v; save(); }
    public void setExportIncludeColors(boolean v)       { this.exportIncludeColors = v; save(); }
    public void setExportIncludeRadii(boolean v)        { this.exportIncludeRadii = v; save(); }
    public void setExportIncludeWaypointFlags(boolean v){ this.exportIncludeWaypointFlags = v; save(); }
    public void setExportIncludeGroupMeta(boolean v)    { this.exportIncludeGroupMeta = v; save(); }
    public void setExportIncludeZone(boolean v)         { this.exportIncludeZone = v; save(); }
    public void setDungeonWaypointsFeatureEnabled(boolean v) { this.dungeonWaypointsFeatureEnabled = v; save(); }
    public void setCrystalHollowsMinimap(boolean v) { crystalHollowsMinimap = v; save(); }
    public void setCrystalHollowsMinimapSize(int v) { crystalHollowsMinimapSize = MINIMAP_SIZE.read(v); save(); }
    public void setCrystalHollowsMinimapCorner(int v) {
        crystalHollowsMinimapCorner = MINIMAP_CORNER.read(v);
        minimapCustomPosition = false;
        save();
    }
    public void setCrystalHollowsMinimapLabels(boolean v) { crystalHollowsMinimapLabels = v; save(); }
    public void setMinimapScale(double v) { setInRange(v, MINIMAP_SCALE, value -> minimapScale = value); }
    public void setMinimapCustomPosition(boolean v) { minimapCustomPosition = v; save(); }
    public void setMinimapPositionX(double v) { setInRange(v, MINIMAP_POSITION, value -> minimapPositionX = value); }
    public void setMinimapPositionY(double v) { setInRange(v, MINIMAP_POSITION, value -> minimapPositionY = value); }
    public void setCrystalHollowsDetectionEnabled(String structureId, boolean enabled) {
        if (structureId == null || structureId.isBlank() || structureId.length() > 80) return;
        if (enabled) crystalHollowsDetections.remove(structureId);
        else crystalHollowsDetections.put(structureId, false);
        save();
    }
    public void setCrystalHollowsEnabled(boolean v) { crystalHollowsEnabled = v; save(); }
    public void setCrystalHollowsStructureWaypoints(boolean v) { crystalHollowsStructureWaypoints = v; save(); }
    public void setCrystalHollowsHideStructuresFolder(boolean v) { crystalHollowsHideStructuresFolder = v; save(); }
    public void setCrystalHollowsShowRoughMarkers(boolean v) { crystalHollowsShowRoughMarkers = v; save(); }
    public void setCrystalHollowsEntityDetection(boolean v) { crystalHollowsEntityDetection = v; save(); }
    public void setCrystalHollowsChatDetection(boolean v) { crystalHollowsChatDetection = v; save(); }
    public void setCoordinateShareHelper(boolean v) { coordinateShareHelper = v; save(); }
    public void setCrystalHollowsMetalDetector(boolean v) { crystalHollowsMetalDetector = v; save(); }
    public void setMineshaftCorpseWaypoints(boolean v) { mineshaftCorpseWaypoints = v; save(); }
    public void setCrystalHollowsRemoteSharing(boolean v) { crystalHollowsRemoteSharing = v; save(); }
    public void setCrystalHollowsSkyblockerSharing(boolean v) { crystalHollowsSkyblockerSharing = v; save(); }
    public void setCrystalHollowsWishingCompassSolver(boolean v) { crystalHollowsWishingCompassSolver = v; save(); }
    public void setCrystalHollowsCompassRays(boolean v) { crystalHollowsCompassRays = v; save(); }
    public void setCrystalHollowsAnnounceDetections(boolean v) { crystalHollowsAnnounceDetections = v; save(); }
    public void setCrystalHollowsNucleusWaypoints(boolean v) { crystalHollowsNucleusWaypoints = v; save(); }
    public void setCrystalHollowsCompassAutoFocus(boolean v) { crystalHollowsCompassAutoFocus = v; save(); }
    public void setCrystalHollowsCompassTracers(boolean v) { crystalHollowsCompassTracers = v; save(); }
    public void setCrystalHollowsTracers(boolean v) { crystalHollowsTracers = v; save(); }
    public void setShowLabelBackdrop(boolean v)        { this.showLabelBackdrop = v; save(); }
    public void setShowLabelTextShadow(boolean v)      { this.showLabelTextShadow = v; save(); }
    public void setMaxWaypointLabels(int v) {
        this.maxWaypointLabels = WAYPOINT_LABEL_COUNT.read(v);
        save();
    }
    public void setMaxStaticWaypointRenderDistance(double v) {
        setInRange(v, STATIC_RENDER_DISTANCE, value -> maxStaticWaypointRenderDistance = value);
    }
    public void setLabelHeightOffset(double v) {
        if (!Double.isFinite(v)) return;
        this.labelHeightOffset = v;
        save();
    }
    public void setBoxStyle(BoxStyle v)                { this.boxStyle = v == null ? BoxStyle.FILLED_OUTLINED : v; save(); }
    public void setBeaconBeamMode(BeaconBeamMode v)    {
        this.beaconBeamMode = v == null ? BeaconBeamMode.OFF : v;
        save();
    }
    public void setBeaconBeamExtendsBelowWaypoint(boolean v) {
        this.beaconBeamExtendsBelowWaypoint = v;
        save();
    }
    public void setUseBeaconBeamTextures(boolean v) {
        this.useBeaconBeamTextures = v;
        save();
    }
    public void setEditSounds(boolean v) {
        this.editSounds = v;
        save();
    }
    public void setShowEditModeSubtitle(boolean v) {
        this.showEditModeSubtitle = v;
        save();
    }
    public void setSkipAheadMechanicEnabled(boolean v) {
        this.skipAheadMechanicEnabled = v;
        if (v) this.allowBackwardProgress = false;
        save();
    }

    /**
     * Gson reads NaN and Infinity from a hand-edited config.json, and Gson cannot write them back,
     * so every later save would throw. Such numbers fall back to their defaults.
     */
    boolean replaceNonFiniteNumbers() {
        WaypointerConfig defaults = null;
        boolean changed = false;
        for (ConfigSetting<?> setting : SETTINGS) {
            if (!(setting.stored(this) instanceof Double number) || Double.isFinite(number)) continue;
            if (defaults == null) defaults = new WaypointerConfig();
            setting.copy(this, defaults);
            changed = true;
        }
        return changed;
    }

    /**
     * Older configs and shares could turn on both; stepping back is opt-in, so it wins and skip
     * ahead goes off. Returns whether anything changed.
     */
    boolean keepStepBackExclusiveOfSkipAhead() {
        if (!allowBackwardProgress || !skipAheadMechanicEnabled) return false;
        skipAheadMechanicEnabled = false;
        return true;
    }
    public void setIrisShaderHudFallback(boolean v)    { this.irisShaderHudFallback = v; save(); }
    public void setTempDefaultMode(int v) {
        this.tempDefaultMode = TempMode.isTemporaryCode(v) ? v : TempMode.TIME.code();
        save();
    }
    public void setTempDefaultDurationSec(int v) {
        this.tempDefaultDurationSec = clampTempDefaultDurationSec(v);
        save();
    }
    public void setTempDefaultDurationMin(int v) {
        int clampedMinutes = clamp(v, 1, 24 * 60);
        this.tempDefaultDurationSec = clampedMinutes * SECONDS_PER_MINUTE;
        save();
    }
    public void replaceWith(WaypointerConfig replacement) {
        replaceShareableSettingsWith(replacement);
    }

    /** Takes every setting a config code carries from {@code replacement}; personal and local ones stay. */
    public void replaceShareableSettingsWith(WaypointerConfig replacement) {
        if (replacement == null) return;
        configSchemaVersion = CONFIG_SCHEMA_VERSION;
        for (ConfigSetting<?> setting : SETTINGS) {
            if (setting.coded()) setting.copy(this, replacement);
        }
        keepStepBackExclusiveOfSkipAhead();
        migratedDuringLoad = false;
        save();
    }

    /** Turns every feature and toggle off. */
    public void disableAllSettings() {
        for (ConfigSetting<?> setting : SETTINGS) setting.disable(this);
        save();
    }

    public void disableAllSettings(DungeonConfig dungeonConfig) {
        disableAllSettings();
        if (dungeonConfig != null) dungeonConfig.disableAllSettings();
    }

    /** Every setting back to its default; saved named styles stay. */
    public void resetToDefaults() {
        WaypointerConfig defaults = new WaypointerConfig();
        configSchemaVersion = CONFIG_SCHEMA_VERSION;
        for (ConfigSetting<?> setting : SETTINGS) {
            if (setting.resets()) setting.copy(this, defaults);
        }
        migratedDuringLoad = false;
        save();
    }

    private static int clampTempDefaultDurationSec(long seconds) {
        if (seconds < TEMP_DURATION_MIN_SECONDS) return TEMP_DURATION_MIN_SECONDS;
        if (seconds > TEMP_DURATION_MAX_SECONDS) return TEMP_DURATION_MAX_SECONDS;
        return (int) seconds;
    }

    private void ensureChatCoordSenderBlacklist() {
        if (chatCoordSenderBlacklist == null) {
            chatCoordSenderBlacklist = new ArrayList<>();
        }
    }

    private static String normalizeChatCoordSender(String senderName) {
        if (senderName == null) return "";
        String trimmed = senderName.trim();
        if (trimmed.length() > 16) trimmed = trimmed.substring(0, 16);
        return trimmed;
    }

    // ------------------------------------------------------------------ the settings table

    private static ConfigSetting<Boolean> bool(String name, Function<WaypointerConfig, Boolean> field,
                                               BiConsumer<WaypointerConfig, Boolean> setField) {
        return ConfigSetting.of(name, ConfigSetting.Kind.BOOLEAN, Boolean.class, field, setField);
    }

    private static ConfigSetting<Integer> rgb(String name, Function<WaypointerConfig, Integer> field,
                                              BiConsumer<WaypointerConfig, Integer> setField) {
        return ConfigSetting.of(name, ConfigSetting.Kind.RGB, Integer.class, field, setField);
    }

    private static ConfigSetting<Integer> count(String name, Function<WaypointerConfig, Integer> field,
                                                BiConsumer<WaypointerConfig, Integer> setField) {
        return ConfigSetting.of(name, ConfigSetting.Kind.UINT, Integer.class, field, setField);
    }

    private static ConfigSetting<Double> number(String name, Function<WaypointerConfig, Double> field,
                                                BiConsumer<WaypointerConfig, Double> setField) {
        return ConfigSetting.of(name, ConfigSetting.Kind.DOUBLE, Double.class, field, setField);
    }

    private static ConfigSetting<String> text(String name, Function<WaypointerConfig, String> field,
                                              BiConsumer<WaypointerConfig, String> setField) {
        return ConfigSetting.of(name, ConfigSetting.Kind.STRING, String.class, field, setField);
    }

    private static <E extends Enum<E>> ConfigSetting<E> choice(String name, Class<E> type,
                                                               Function<WaypointerConfig, E> field,
                                                               BiConsumer<WaypointerConfig, E> setField) {
        return ConfigSetting.of(name, ConfigSetting.Kind.ENUM, type, field, setField);
    }

    private static <K, V> Map<K, V> mapCopy(Map<K, V> source) {
        return source == null ? new LinkedHashMap<>() : new LinkedHashMap<>(source);
    }

    /** A collection setting's value as {@link ConfigSetting#store} receives it, untyped. */
    @SuppressWarnings("unchecked")
    private static <T> T cast(Object value) {
        return (T) value;
    }

    private static int[] arrayCopy(int[] source) {
        return source == null ? null : source.clone();
    }
}
