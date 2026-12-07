package com.babbur.waypointer.screen.settings;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.dungeon.config.DungeonConfig;

import java.util.ArrayList;
import java.util.List;

public final class SettingsPresets {

    /** The preset buttons, in display order. */
    public enum Preset {
        MINIMAL("minimal"),
        DEFAULT("default"),
        DISABLE_ALL("nothing");

        private final String id;

        Preset(String id) {
            this.id = id;
        }

        public String translationKey() {
            return "waypointer.screen.settings.preset." + id;
        }
    }

    private SettingsPresets() {}

    /** The preset buttons' translation keys, so search finds the presets by their labels. */
    public static List<String> buttonKeys() {
        List<String> keys = new ArrayList<>();
        for (Preset preset : Preset.values()) keys.add(preset.translationKey());
        return List.copyOf(keys);
    }

    public static WaypointerConfig minimal(WaypointerConfig live) {
        WaypointerConfig out = withLiveBlacklist(live);
        out.setShowWaypointDistances(false);
        out.setShowLabelBackdrop(false);
        out.setShowLabelTextShadow(false);
        out.setShowTracer(false);
        out.setDimSequenceContextWaypoints(false);
        out.setEditSounds(false);
        out.setShowEditModeSubtitle(false);
        out.setShowWaypointChatShareButtons(false);
        out.setShowContributorBadges(false);
        out.setMaxWaypointLabels(12);
        out.setMaxStaticWaypointRenderDistance(128);
        return out;
    }

    public static void applyDisableAll(WaypointerConfig live, DungeonConfig dungeon) {
        if (live != null) live.disableAllSettings(dungeon);
    }

    private static WaypointerConfig withLiveBlacklist(WaypointerConfig live) {
        WaypointerConfig out = new WaypointerConfig();
        if (live != null) {
            for (String name : live.chatCoordSenderBlacklist()) {
                out.addChatCoordSenderBlacklist(name);
            }
        }
        return out;
    }
}
