package com.babbur.waypointer.screen.settings;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsPresetsTest {

    @AfterEach
    void forgetRecentSettings() {
        RecentSettings.clear();
    }

    @Test
    void presetsPreserveTheLiveChatSenderBlacklist() {
        WaypointerConfig live = new WaypointerConfig();
        live.addChatCoordSenderBlacklist("Notch");

        assertTrue(SettingsPresets.minimal(live).isChatCoordSenderBlacklisted("Notch"));
        assertTrue(SettingsPresets.minimal(null).chatCoordSenderBlacklist().isEmpty());
    }

    @Test
    void presetsRegisterAsChangedSettingsAgainstDefaults() {
        WaypointerConfig defaults = new WaypointerConfig();
        assertTrue(SettingsCatalog.countChangedSettings(defaults, SettingsPresets.minimal(defaults)) > 0);
    }

    @Test
    void minimalPresetDoesNotCountOrChangeLocalSharingOptOut() {
        WaypointerConfig live = SettingsPresets.minimal(new WaypointerConfig());
        live.setCrystalHollowsSkyblockerSharing(false);
        WaypointerConfig preset = SettingsPresets.minimal(live);

        assertEquals(0, SettingsCatalog.countImportedSettings(live, preset));
        live.replaceWith(preset);
        assertFalse(live.crystalHollowsSkyblockerSharing());
        assertEquals(0, SettingsCatalog.countImportedSettings(live, preset));
    }

    @Test
    void disableAllPresetKeepsStoredValues() {
        WaypointerConfig config = new WaypointerConfig();
        DungeonConfig dungeon = new DungeonConfig();
        config.addChatCoordSenderBlacklist("Notch");
        config.setImportedRouteDefaultColor(0x123456);
        config.setCrystalHollowsSkyblockerSharing(true);

        SettingsPresets.applyDisableAll(config, dungeon);

        assertFalse(config.showWaypointNames());
        assertFalse(config.chatCoordDetection());
        assertFalse(config.crystalHollowsSkyblockerSharing());
        assertFalse(dungeon.enabled());
        assertFalse(dungeon.showDungeonRouteLines());
        assertTrue(config.isChatCoordSenderBlacklisted("Notch"));
        assertEquals(0x123456, config.importedRouteDefaultColor());
    }

    @Test
    void recentSettingsStoreOrdersMostRecentFirstAndCaps() {
        RecentSettings.clear();
        assertTrue(RecentSettings.isEmpty());

        RecentSettings.record("a");
        RecentSettings.record("b");
        RecentSettings.record("a");
        assertEquals(List.of("a", "b"), RecentSettings.mostRecentFirst());

        for (int i = 0; i < 20; i++) {
            RecentSettings.record("setting" + i);
        }
        assertEquals(RecentSettings.MAX_ENTRIES, RecentSettings.mostRecentFirst().size());
        assertEquals("setting19", RecentSettings.mostRecentFirst().get(0));

        RecentSettings.clear();
        assertTrue(RecentSettings.isEmpty());
    }
}
