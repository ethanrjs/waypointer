package com.babbur.waypointer.config;

import com.babbur.waypointer.core.WaypointStyle;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every setting is checked through the same paths, driven by {@link WaypointerConfig#SETTINGS}:
 * a setting added to the table is covered by every check here without a test of its own.
 */
class ConfigSettingsTableTest {

    @Test
    void theTableNamesEveryPersistedFieldOnce() {
        Set<String> fields = new TreeSet<>();
        for (Field field : WaypointerConfig.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) continue;
            if (field.getName().equals("configSchemaVersion")) continue;
            fields.add(field.getName());
        }
        Set<String> listed = new TreeSet<>();
        Set<String> seen = new HashSet<>();
        for (ConfigSetting<?> setting : WaypointerConfig.SETTINGS) {
            assertTrue(seen.add(setting.name), "listed twice: " + setting);
            if (setting.copied()) listed.add(setting.name);
        }
        assertEquals(fields, listed);
    }

    @Test
    void everyCodedSettingSurvivesBothConfigCodes() throws Exception {
        for (ConfigSetting<?> setting : valued()) {
            if (!setting.coded()) continue;
            WaypointerConfig config = new WaypointerConfig();
            Object changed = change(setting, config);
            WaypointerConfig legacy = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config));
            WaypointerConfig v10 = V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config));
            assertEquals(changed, setting.get(legacy), setting + " through a WPC code");
            assertEquals(changed, setting.get(v10), setting + " through a V10 body");
        }
    }

    @Test
    void importingSettingsTakesTheCodedOnesAndKeepsTheRest() {
        for (ConfigSetting<?> setting : valued()) {
            WaypointerConfig source = new WaypointerConfig();
            Object changed = change(setting, source);
            WaypointerConfig target = new WaypointerConfig();
            Object before = setting.get(target);
            target.replaceShareableSettingsWith(source);
            assertEquals(setting.coded() ? changed : before, setting.get(target), setting.name);
        }
    }

    @Test
    void resetRestoresEverySettingButNamedStyles() {
        WaypointerConfig config = new WaypointerConfig();
        for (ConfigSetting<?> setting : valued()) change(setting, config);
        config.resetToDefaults();
        WaypointerConfig fresh = new WaypointerConfig();
        List<String> different = new ArrayList<>();
        for (ConfigSetting<?> setting : valued()) {
            if (!Objects.equals(setting.get(fresh), setting.get(config))) different.add(setting.name);
        }
        assertEquals(List.of(), different);
    }

    @Test
    void disableAllTurnsEveryToggleOff() {
        WaypointerConfig config = new WaypointerConfig();
        for (ConfigSetting<?> setting : valued()) {
            if (setting.kind == ConfigSetting.Kind.BOOLEAN) set(setting, config, true);
        }
        config.disableAllSettings();
        List<String> stillOn = new ArrayList<>();
        for (ConfigSetting<?> setting : valued()) {
            if (setting.kind == ConfigSetting.Kind.BOOLEAN && setting.disables()
                    && Boolean.TRUE.equals(setting.get(config))) {
                stillOn.add(setting.name);
            }
        }
        assertEquals(List.of(), stillOn);
        assertFalse(config.crystalHollowsDetectionEnabled("odawa"));
    }

    @Test
    void blockedPlayersNeverTravelInConfigCodes() {
        WaypointerConfig config = new WaypointerConfig();
        config.addChatCoordSenderBlacklist("Babbur");
        assertTrue(WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config))
                .chatCoordSenderBlacklist().isEmpty());
        WaypointerConfig target = new WaypointerConfig();
        target.addChatCoordSenderBlacklist("Kept");
        target.replaceShareableSettingsWith(config);
        assertEquals(List.of("Kept"), target.chatCoordSenderBlacklist());
    }

    @Test
    void styleValuesAreStoredInOneCanonicalForm() {
        assertEquals("0.5", WaypointStyles.normalize(
                WaypointStyle.EMPTY.with("labelOpacity", "0.50")).values().get("labelOpacity"));
        assertEquals(WaypointStyles.normalize(WaypointStyle.EMPTY.with("labelScale", "2")),
                WaypointStyles.normalize(WaypointStyle.EMPTY.with("labelScale", "2.0")));
    }

    @Test
    void settingNamesThatAreNotStylePropertiesAreDroppedFromLoadedStyles() {
        WaypointStyle style = WaypointStyle.EMPTY
                .with("menuOpacity", "0.5")
                .with("hashCode", "1")
                .with("someFutureProperty", "x");
        assertEquals(Map.of("hashCode", "1", "someFutureProperty", "x"),
                WaypointStyles.normalizeKeepingUnknown(style).values());
    }

    /** Settings with a single value to compare: everything but collections and the paint. */
    private static List<ConfigSetting<?>> valued() {
        List<ConfigSetting<?>> out = new ArrayList<>();
        for (ConfigSetting<?> setting : WaypointerConfig.SETTINGS) {
            if (setting.kind != ConfigSetting.Kind.OTHER && setting.copied()) out.add(setting);
        }
        return out;
    }

    /** Sets a value the setting accepts and does not already hold; returns what it now reads. */
    private static <T> T change(ConfigSetting<T> setting, WaypointerConfig config) {
        T before = setting.get(config);
        for (Object candidate : candidates(setting)) {
            try {
                set(setting, config, candidate);
            } catch (IllegalArgumentException refused) {
                continue;
            }
            T after = setting.get(config);
            if (!Objects.equals(before, after)) return after;
        }
        throw new AssertionError("no other value for " + setting);
    }

    @SuppressWarnings("unchecked")
    private static <T> void set(ConfigSetting<T> setting, WaypointerConfig config, Object value) {
        setting.set(config, (T) value);
    }

    private static List<Object> candidates(ConfigSetting<?> setting) {
        return switch (setting.kind) {
            case BOOLEAN -> List.of(true, false);
            case INT, RGB, UINT -> List.of(2, 3, 120, 0x123456);
            case DOUBLE -> List.of(0.75, 2.5, 7.0, 40.0, 0.3);
            case ENUM -> List.of((Object[]) setting.enumValues());
            case STRING -> List.of("STAR", "block.bell.use", "Named");
            case OTHER -> List.of();
        };
    }
}
