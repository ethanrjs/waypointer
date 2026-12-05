package com.babbur.waypointer.screen.settings;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointerConfigCodec;
import com.babbur.waypointer.core.SequenceVisibility;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsCatalogTest {

    private static final Set<String> MAIN_EXEMPT = Set.of(
            "configSchemaVersion",
            "namedStyles", "preferredStyleId", "crystalHollowsStyles", "zoneStyles",
            "beaconMotionSpeed", "beaconWidthScale", "completedWaypointOpacity", "currentWaypointOpacity", "labelBackdropOpacity", "labelDetailDistance", "labelDetailOnDemand", "labelShowCoordinates", "labelShowRouteName", "preventLabelOverlap", "routeLineDashed", "routeLineWidth", "sequenceContextOpacity", "showWaypointRoleBadge", "tracerCenterGap", "tracerEdgeArrow", "upcomingWaypointOpacity", "waypointIcon",
            "minimapScale", "minimapCustomPosition", "minimapPositionX", "minimapPositionY",
            "crystalHollowsDetections",
            "waypointPainterPalette",
            "waypointPainterDefaultPalette",
            "waypointPainterDefaultPixels");

    private static final Set<String> DUNGEON_EXEMPT = Set.of(
            "debugLogRoomChanges",
            "defaultDirection", "visibleSecretStages", "roomBestMillis");

    @Test
    void mainEntriesCoverEveryWaypointerConfigField() {
        Set<String> fields = persistedFieldNames(WaypointerConfig.class, MAIN_EXEMPT);
        Set<String> catalogIds = idsByStore(Setting.Store.MAIN);
        catalogIds.removeIf(id -> id.startsWith("crystalHollowsDetections."));
        assertEquals(fields, catalogIds,
                "WaypointerConfig fields and catalog MAIN ids must match exactly; "
                        + "catalog new fields or add them to MAIN_EXEMPT deliberately");
    }

    @Test
    void miningCategoryBodyFollowsItsMasterSwitch() {
        SettingsCatalog.Category category = SettingsCatalog.categories().stream()
                .filter(candidate -> candidate.id().equals("mining"))
                .findFirst().orElseThrow();

        WaypointerConfig config = new WaypointerConfig();
        config.setCrystalHollowsEnabled(true);
        assertTrue(category.bodyVisibleWhen().test(config, null));
        config.setCrystalHollowsEnabled(false);
        assertFalse(category.bodyVisibleWhen().test(config, null));
    }

    @Test
    void automaticDetectionControlsWriteTheirDetectionAndStayLocalOnly() {
        WaypointerConfig defaults = new WaypointerConfig();
        WaypointerConfig config = new WaypointerConfig();
        List<Setting> detections = SettingsCatalog.allSettings().stream()
                .filter(setting -> setting.id().startsWith("crystalHollowsDetections.")).toList();
        assertFalse(detections.isEmpty());
        for (Setting setting : detections) {
            assertEquals(true, setting.get(config, null));
            setting.set(config, null, false);
            assertFalse(config.crystalHollowsDetectionEnabled(
                    setting.id().substring("crystalHollowsDetections.".length())));
        }
        assertEquals(detections.size(), SettingsCatalog.countChangedSettings(defaults, config));
        assertEquals(0, SettingsCatalog.countImportedSettings(defaults, config));
    }

    @Test
    void feedbackActionIsAvailableWithoutExtrasEnabled() {
        Setting feedback = SettingsCatalog.byId(SettingsCatalog.ACTION_FEEDBACK);
        assertNotNull(feedback);
        assertTrue(feedback.isEnabled(new WaypointerConfig(), null));
    }

    @Test
    void skyblockerSharingRequiresMasterSharingAndIsNotImported() {
        WaypointerConfig config = new WaypointerConfig();
        Setting sharing = SettingsCatalog.byId("crystalHollowsSkyblockerSharing");
        assertNotNull(sharing);
        sharing.set(config, null, false);
        assertFalse(config.crystalHollowsSkyblockerSharing());
        assertTrue(sharing.isLocalOnly());
        assertEquals(1, SettingsCatalog.countChangedSettings(new WaypointerConfig(), config));
        assertEquals(0, SettingsCatalog.countImportedSettings(new WaypointerConfig(), config));
        config.setCrystalHollowsRemoteSharing(false);
        assertFalse(sharing.isEnabled(config, null));
        config.setCrystalHollowsRemoteSharing(true);
        config.setCrystalHollowsEnabled(false);
        assertFalse(sharing.isEnabled(config, null));
        config.setCrystalHollowsEnabled(true);
        assertTrue(sharing.isEnabled(config, null));
    }

    @Test
    void sequenceRoleColorsAreEnabledOnlyByTheRoleColorToggle() {
        WaypointerConfig config = new WaypointerConfig();
        config.setColorSequenceWaypointsByRole(false);
        for (String id : List.of("sequencePreviousWaypointColor",
                "sequenceCurrentWaypointColor", "sequenceNextWaypointColor")) {
            Setting color = SettingsCatalog.byId(id);
            assertNotNull(color);
            assertFalse(color.isEnabled(config, null));
            config.setColorSequenceWaypointsByRole(true);
            assertTrue(color.isEnabled(config, null));
            config.setColorSequenceWaypointsByRole(false);
        }
    }

    @Test
    void dungeonEntriesCoverEveryPlayerFacingDungeonConfigField() {
        Set<String> fields = persistedFieldNames(DungeonConfig.class, DUNGEON_EXEMPT);
        Set<String> catalogIds = idsByStore(Setting.Store.DUNGEON);
        assertEquals(fields, catalogIds);
    }

    @Test
    void idsAreUnique() {
        Set<String> seen = new HashSet<>();
        for (Setting setting : SettingsCatalog.allSettings()) {
            assertTrue(seen.add(setting.id()), "duplicate setting id: " + setting.id());
        }
    }

    @Test
    void translatedGroupsAndEnumOptionsUseStableSemanticIds() {
        for (SettingsCatalog.Category category : SettingsCatalog.categories()) {
            Set<String> groupIds = new HashSet<>();
            for (SettingsCatalog.Group group : category.groups()) {
                if (group.label() == null) continue;
                assertNotNull(group.id(), category.id() + " has a translated group without an id");
                assertFalse(group.id().isBlank(), category.id() + " has a translated group without an id");
                assertTrue(groupIds.add(group.id()),
                        category.id() + " has duplicate group id " + group.id());
                assertEquals("waypointer.settings.group." + category.id() + "." + group.id(),
                        SettingsCatalog.groupTranslationKey(category, group));
            }
        }

        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.kind() != Setting.Kind.ENUM) continue;
            Set<String> optionIds = new HashSet<>();
            for (int i = 0; i < setting.enumOptions().size(); i++) {
                Setting.EnumOption option = setting.enumOptions().get(i);
                assertTrue(optionIds.add(option.id()),
                        setting.id() + " has duplicate enum option id " + option.id());
                assertEquals("waypointer.settings.setting." + setting.id() + ".option." + option.id(),
                        setting.enumOptionTranslationKey(i));
                assertEquals("waypointer.settings.setting." + setting.id() + ".option." + i,
                        setting.legacyEnumOptionTranslationKey(i));
            }
        }
    }

    @Test
    void everyVisibleEntryHasALabelAndNoWhitespaceOnlyTooltip() {
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.kind() == Setting.Kind.HIDDEN) continue;
            assertFalse(setting.label().isBlank(), setting.id() + " needs a label");
            assertEquals(setting.tooltip().isEmpty(), setting.tooltip().isBlank(),
                    setting.id() + " has a whitespace-only tooltip");
        }
    }

    @Test
    void enumEntriesListDistinctOptionsIncludingTheDefault() {
        WaypointerConfig defaults = new WaypointerConfig();
        DungeonConfig dungeonDefaults = new DungeonConfig();
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.kind() != Setting.Kind.ENUM) continue;
            List<Setting.EnumOption> options = setting.enumOptions();
            assertTrue(options.size() >= 2, setting.id() + " needs at least two options");
            Set<Object> values = new HashSet<>();
            for (Setting.EnumOption option : options) {
                assertFalse(option.label().isBlank());
                assertTrue(values.add(option.value()), setting.id() + " has duplicate option values");
            }
            Object defaultValue = setting.defaultValue(defaults, dungeonDefaults);
            assertTrue(values.contains(defaultValue),
                    setting.id() + " default " + defaultValue + " is not among its options");
        }
    }

    @Test
    void parentedGroupsLeadWithTheirParentAndMastersExist() {
        for (SettingsCatalog.Category category : SettingsCatalog.categories()) {
            Set<String> categoryIds = new HashSet<>();
            for (SettingsCatalog.Group group : category.groups()) {
                for (Setting setting : group.settings()) categoryIds.add(setting.id());
                if (group.parentSettingId() != null) {
                    assertEquals(group.parentSettingId(), group.settings().get(0).id(),
                            "parented group in " + category.id() + " must lead with its parent");
                    assertNotNull(group.childrenVisibleWhen(),
                            "parented group in " + category.id() + " needs a collapse predicate");
                }
            }
            if (category.masterSettingId() != null) {
                assertTrue(categoryIds.contains(category.masterSettingId()),
                        category.id() + " master must be one of its own settings");
                assertNotNull(category.bodyVisibleWhen());
            }
        }
    }

    @Test
    void everyShareableMainEntrySurvivesTheCodecRoundTrip() {
        WaypointerConfig defaults = new WaypointerConfig();
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.store() != Setting.Store.MAIN || setting.isLocalOnly()) continue;

            WaypointerConfig live = new WaypointerConfig();
            Object probe = probeValue(setting, defaults);
            setting.set(live, null, probe);
            assertNotEquals(setting.get(defaults, null), setting.get(live, null),
                    setting.id() + " probe did not change the live value (clamped back to default?)");

            // Stepping back turns waypoint skipping off, so it changes two settings.
            int linked = setting.id().equals("showDungeonEntryPathToFollowingWaypoints")
                    || setting.id().equals("allowBackwardProgress") ? 1 : 0;
            assertEquals(1 + linked, SettingsCatalog.countChangedSettings(defaults, live),
                    setting.id() + " probe should register as exactly one changed setting");

            WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(live));
            assertEquals(setting.get(live, null), setting.get(decoded, null),
                    setting.id() + " did not survive the config-code round trip");
        }
    }

    @Test
    void probingEveryShareableMainEntryCountsThemAllAndRoundTripsToZeroDiff() {
        WaypointerConfig defaults = new WaypointerConfig();
        WaypointerConfig live = new WaypointerConfig();
        int mainEntries = 0;
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.store() != Setting.Store.MAIN || setting.isLocalOnly()) continue;
            setting.set(live, null, probeValue(setting, defaults));
            mainEntries++;
        }
        assertEquals(mainEntries, SettingsCatalog.countChangedSettings(defaults, live));

        WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(live));
        assertEquals(0, SettingsCatalog.countChangedSettings(live, decoded));
    }

    @Test
    void hiddenLegacyEntriesStillCountInTheImportDiff() {
        WaypointerConfig defaults = new WaypointerConfig();
        WaypointerConfig decoded = new WaypointerConfig();
        decoded.setDungeonWaypointsFeatureEnabled(true);
        assertEquals(1, SettingsCatalog.countChangedSettings(defaults, decoded));

        WaypointerConfig withBadges = new WaypointerConfig();
        withBadges.setShowContributorBadges(false);
        assertEquals(1, SettingsCatalog.countChangedSettings(defaults, withBadges),
                "the old hand-written diff missed showContributorBadges; the derived one must not");
    }

    @Test
    void dungeonEntriesReadAndWriteTheDungeonConfig() {
        DungeonConfig dungeon = new DungeonConfig();
        DungeonConfig dungeonDefaults = new DungeonConfig();
        WaypointerConfig config = new WaypointerConfig();
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.store() != Setting.Store.DUNGEON) continue;
            Object defaultValue = setting.get(config, dungeonDefaults);
            Object probe = probeValue(setting, new WaypointerConfig(), dungeonDefaults);
            setting.set(config, dungeon, probe);
            assertNotEquals(defaultValue, setting.get(config, dungeon),
                    setting.id() + " probe did not change the dungeon value");
            assertTrue(setting.isModified(config, dungeon, config, dungeonDefaults));
        }
    }

    @Test
    void combinedDiffIncludesMainAndDungeonSettings() {
        WaypointerConfig liveMain = new WaypointerConfig();
        DungeonConfig liveDungeon = new DungeonConfig();
        WaypointerConfig nextMain = new WaypointerConfig();
        DungeonConfig nextDungeon = new DungeonConfig();
        nextMain.setShowTracer(false);
        nextDungeon.setEnabled(false);

        assertEquals(2, SettingsCatalog.countChangedSettings(
                liveMain, liveDungeon, nextMain, nextDungeon));
    }

    @Test
    void actionEntriesNeverDiffOrReportModified() {
        WaypointerConfig a = new WaypointerConfig();
        WaypointerConfig b = new WaypointerConfig();
        assertEquals(0, SettingsCatalog.countChangedSettings(a, b));
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.kind() != Setting.Kind.ACTION) continue;
            assertEquals(Setting.Store.NONE, setting.store());
            assertFalse(setting.isModified(a, null, b, null));
        }
    }

    @Test
    void etherwarpAlignmentSoundAcceptsOnlySoundIdsOrBlank() {
        Setting setting = SettingsCatalog.byId("etherwarpAlignmentSound");

        assertNotNull(setting);
        assertTrue(setting.acceptsText("block.note_block.pling"));
        assertTrue(setting.acceptsText("custom:cue/ready"));
        assertTrue(setting.acceptsText(""));
        assertFalse(setting.acceptsText("not a sound"));
    }

    @Test
    void sequenceVisibilityControlsUseBoundedWholeNumbers() {
        assertRange("sequencePreviousWaypointCount", 0,
                SequenceVisibility.MAX_CONTEXT_WAYPOINTS, true);
        assertRange("sequenceNextWaypointCount", 0,
                SequenceVisibility.MAX_CONTEXT_WAYPOINTS, true);
        Setting previous = SettingsCatalog.byId("sequencePreviousWaypointCount");
        Setting next = SettingsCatalog.byId("sequenceNextWaypointCount");
        assertEquals("All", previous.formatValue((double) SequenceVisibility.ALL));
        assertEquals("32", previous.formatValue(32.0D));
        assertEquals("All", next.formatValue((double) SequenceVisibility.ALL));
    }

    @Test
    void formatValueRendersEveryKindReadably() {
        assertEquals("3", Setting.formatValue(Setting.Kind.NUMBER, 3.0, List.of()));
        assertEquals("0.95", Setting.formatValue(Setting.Kind.NUMBER, 0.95, List.of()));
        assertEquals("#00FF00", Setting.formatValue(Setting.Kind.COLOR, 0x00FF00, List.of()));
        assertEquals("Gradient", Setting.formatValue(Setting.Kind.ENUM, "AUTO",
                List.of(new Setting.EnumOption("One color", "STATIC"),
                        new Setting.EnumOption("Gradient", "AUTO"))));
    }

    private static Object probeValue(Setting setting, WaypointerConfig defaults) {
        return probeValue(setting, defaults, new DungeonConfig());
    }

    private static void assertRange(String id, double minimum, double maximum,
                                    boolean wholeNumber) {
        Setting setting = SettingsCatalog.byId(id);
        assertNotNull(setting, id);
        assertEquals(minimum, setting.minimum(), id);
        assertEquals(maximum, setting.maximum(), id);
        assertEquals(wholeNumber, setting.requiresWholeNumber(), id);
    }

    private static Object probeValue(Setting setting, WaypointerConfig defaults, DungeonConfig dungeonDefaults) {
        Object defaultValue = setting.get(defaults, dungeonDefaults);
        if (setting.kind() == Setting.Kind.ENUM) {
            for (Setting.EnumOption option : setting.enumOptions()) {
                if (!Objects.equals(option.value(), defaultValue)) return option.value();
            }
            throw new AssertionError(setting.id() + " has no non-default option");
        }
        if (setting.kind() == Setting.Kind.COLOR) {
            return ((Number) defaultValue).intValue() ^ 0x0F0F0F;
        }
        if (setting.kind() == Setting.Kind.TEXT) return "block.note_block.pling";
        if (defaultValue instanceof Boolean b) return !b;
        if ("waypointOutlineOpacity".equals(setting.id()) || "labelOpacity".equals(setting.id())) return 0.5;
        if (defaultValue instanceof Double d) {
            double candidate = Math.min(setting.maximum(), d + 2.0);
            return candidate != d ? candidate : Math.max(setting.minimum(), d - 0.5);
        }
        if (defaultValue instanceof List<?>) return List.of("ProbePlayer");
        throw new AssertionError(setting.id() + " has unprobeable default " + defaultValue);
    }

    private static Set<String> persistedFieldNames(Class<?> type, Set<String> exempt) {
        Set<String> out = new TreeSet<>();
        for (Field field : type.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) continue;
            if (exempt.contains(field.getName())) continue;
            out.add(field.getName());
        }
        return out;
    }

    private static Set<String> idsByStore(Setting.Store store) {
        Set<String> out = new TreeSet<>();
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.store() == store) out.add(setting.id());
        }
        return out;
    }
}
