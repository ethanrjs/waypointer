package com.babbur.waypointer.debug;

/**
 * Stable identifiers shared by {@link DebugReportBuilder} and {@link DebugReportAnonymizer}.
 *
 * <p>Section ids never change when a heading is reworded or translated; the anonymizer keys its
 * redaction rules on them. Row keys are the report's technical field names: they stay English in every
 * locale so a report reads the same to whoever debugs it, and the anonymizer matches the constants here
 * rather than its own copies of the text.
 */
public final class DebugReportIds {

    /**
     * How the report shows a publisher ID. The anonymizer shortens any full ID it meets the same
     * way, so an ID in a log line and the one in the identity section become one alias.
     */
    static String shortPublisherId(String id) {
        return id == null ? "(none)" : id.substring(0, Math.min(14, id.length())) + "...";
    }

    public static final String SUMMARY = "summary";
    public static final String PC_SPECS = "pc_specs";
    public static final String ZLIB = "zlib";
    public static final String ACTIVE_MODS = "active_mods";
    public static final String SERVER_CONTEXT = "server_context";
    public static final String SERVER_TIMING = "server_timing";
    public static final String CRYSTAL_HOLLOWS = "crystal_hollows";
    public static final String WISHING_COMPASS = "wishing_compass";
    public static final String STRUCTURE_SHARING = "structure_sharing";
    public static final String PUBLISHING_IDENTITY = "publishing_identity";
    public static final String STORAGE_HEALTH = "storage_health";
    public static final String CLIENT_RUNTIME = "client_runtime";
    public static final String HUD_CACHING = "hud_caching";
    public static final String LANGUAGE = "language";
    public static final String ROUTE_ACTIVATION = "route_activation";
    public static final String ROUTE_IDS = "route_ids";
    public static final String SAVED_ROUTES = "saved_routes";
    public static final String IMPORT_FAILURES = "import_failures";
    public static final String CATALOG_FAILURES = "catalog_failures";
    public static final String PERFORMANCE = "performance";
    public static final String ROUTE_LIBRARY = "route_library";
    public static final String ACTIVE_ZONE = "active_zone";
    public static final String RENDER_ESTIMATE = "render_estimate";
    public static final String TICK_ESTIMATE = "tick_estimate";
    public static final String CONFIG_TOGGLES = "config_toggles";
    public static final String ACTIVE_GROUPS = "active_groups";
    public static final String SETTINGS = "settings";
    public static final String TRACER_SETTINGS = "tracer_settings";
    public static final String LIVE_TRACER = "live_tracer";
    public static final String DUNGEON_PATHS = "dungeon_paths";
    public static final String KEYBINDS = "keybinds";
    public static final String ACTIVE_ROUTES = "active_routes";
    public static final String DUNGEON_OVERVIEW = "dungeon_overview";
    public static final String ROOM_DETECTION = "room_detection";
    public static final String ZONE_BRIDGE = "zone_bridge";
    public static final String SETTINGS_CHANGES = "settings_changes";
    public static final String UI_ACTIVITY = "ui_activity";
    public static final String LOG_LINES = "log_lines";

    /** Prefix shared by every section that describes the clipboard payload. */
    public static final String CODEC_PREFIX = "codec_";

    public static final String CODEC_CLIPBOARD = "codec_clipboard";
    public static final String CODEC_PIPELINE = "codec_pipeline";
    public static final String CODEC_HEADER = "codec_header";
    public static final String CODEC_POOL = "codec_pool";
    public static final String CODEC_GROUP = "codec_group";
    private DebugReportIds() {
    }

    /** Row keys the anonymizer treats specially. */
    public static final class Keys {

        public static final String PRIVACY = "Privacy";
        public static final String CONNECTION = "Connection";
        public static final String MINECRAFT_ACCOUNT = "Minecraft account";
        public static final String MINECRAFT_UUID = "Minecraft UUID";
        public static final String PUBLISHER_ID = "publisher ID";
        public static final String PUBLISHER_NAME = "publisher name";
        public static final String SCOREBOARD_TEXT = "Scoreboard text";
        public static final String TAB_TEXT = "Tab text";
        public static final String NAME = "Name";
        public static final String ID = "ID";
        public static final String ROUTE_ID = "Route ID";
        public static final String INTERNAL_ID = "Internal ID";
        public static final String ROUTE_CODE = "Route code";
        public static final String GROUP = "Group";
        public static final String TARGET_NAME = "Target name";
        public static final String GROUP_ID_ZONE = "Group ID / zone";
        public static final String ZONE = "Zone";
        public static final String WAYPOINTER_ZONE = "Waypointer zone";
        public static final String CURRENT_ZONE = "Current zone";
        public static final String DUNGEON_ROOM = "Dungeon room";
        public static final String LARGEST_GROUP = "Largest group";
        public static final String LARGEST_ACTIVE = "Largest active";
        public static final String EVENT = "Event";
        public static final String LOG = "Log";
        public static final String HYPIXEL_MOD_API = "Hypixel Mod API";
        public static final String SENDER_BLACKLIST = "chatCoordSenderBlacklist";
        private Keys() {
        }
    }
}
