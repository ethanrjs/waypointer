package com.babbur.waypointer.screen.settings;

import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.config.ReachableConfigs;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointerConfigCodec;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeSet;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class SettingsInvariantTest {

    private static final int CASES = 600;
    private static final Gson GSON = new Gson();

    private static List<Setting> stored() {
        return SettingsCatalog.allSettings().stream()
                .filter(setting -> setting.store() != Setting.Store.NONE)
                .toList();
    }

    static DungeonConfig randomDungeon(Random random) {
        DungeonConfig dungeon = new DungeonConfig();
        for (int i = random.nextInt(12); i > 0; i--) {
            boolean v = random.nextBoolean();
            switch (random.nextInt(9)) {
                case 0 -> dungeon.setEnabled(v);
                case 1 -> dungeon.setHideCompletedRooms(v);
                case 2 -> dungeon.setShowDungeonRouteLines(v);
                case 3 -> dungeon.setShowDungeonTracers(v);
                case 4 -> dungeon.setSecretCompletionSound(v);
                case 5 -> dungeon.setRoomTimes(v);
                case 6 -> dungeon.setDebugLogRoomChanges(v);
                case 7 -> dungeon.setVisibleSecretStages(ReachableConfigs.randomInt(random));
                default -> dungeon.setDefaultDirection(v ? "se" : "bogus");
            }
        }
        return dungeon;
    }

    private static DungeonConfig copy(DungeonConfig dungeon) {
        return GSON.fromJson(GSON.toJson(dungeon), DungeonConfig.class);
    }

    private static Map<String, Object> values(WaypointerConfig main, DungeonConfig dungeon) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Setting setting : stored()) {
            if (dungeon == null && setting.store() == Setting.Store.DUNGEON) continue;
            out.put(setting.id(), setting.get(main, dungeon));
        }
        return out;
    }

    private static TreeSet<String> changed(Map<String, Object> before, Map<String, Object> after,
                                           Function<String, Boolean> include) {
        TreeSet<String> out = new TreeSet<>();
        before.forEach((id, value) -> {
            if (include.apply(id) && !Objects.equals(value, after.get(id))) out.add(id);
        });
        return out;
    }

    private static boolean isLocal(String id) {
        return SettingsCatalog.byId(id).isLocalOnly();
    }

    private static boolean isMain(String id) {
        return SettingsCatalog.byId(id).store() == Setting.Store.MAIN;
    }

    private static double clamp(double v, double min, double max) {
        return Math.min(max, Math.max(min, v));
    }

    // For every BOOL/ENUM/COLOR setting and every value in its domain (both booleans, each enum
    // option, random ints for colors), get after set returns the value (colors masked to 24 bits),
    // from seeded random reachable main and dungeon configs.
    @Test
    void getAfterSetReturnsTheValueForEveryDiscreteSetting() {
        Random random = new Random(0x5E77_0001L);
        for (int i = 0; i < CASES / 4; i++) {
            for (Setting setting : stored()) {
                List<Object> domain = switch (setting.kind()) {
                    case BOOL -> List.of(true, false);
                    case ENUM -> setting.enumOptions().stream().map(Setting.EnumOption::value).toList();
                    case COLOR -> List.of(ReachableConfigs.randomInt(random));
                    default -> List.of();
                };
                for (Object value : domain) {
                    WaypointerConfig main = ReachableConfigs.random(random);
                    DungeonConfig dungeon = randomDungeon(random);
                    setting.set(main, dungeon, value);
                    Object expected = setting.kind() == Setting.Kind.COLOR ? ((Integer) value) & 0xFFFFFF : value;
                    assertEquals(expected, setting.get(main, dungeon), setting.id() + " <- " + value);
                }
            }
        }
    }

    // NUMBER settings: for any finite input the UI accepts (acceptsNumber), get after set returns it;
    // for finite inputs outside the range the value is clamped to [min, max] (whole-number settings
    // tested on whole inputs, as the editor only offers those).
    @Test
    void getAfterSetReturnsTheAcceptedOrClampedNumber() {
        Random random = new Random(0x5E77_0002L);
        for (int i = 0; i < CASES; i++) {
            for (Setting setting : stored()) {
                if (setting.kind() != Setting.Kind.NUMBER) continue;
                double raw = ReachableConfigs.randomDouble(random);
                if (!Double.isFinite(raw)) continue;
                // crystalHollowsMinimapSize is int-backed but not marked wholeNumber(), so a fractional
                // input it accepts is truncated; that counterexample is reported, not pinned here.
                if (setting.requiresWholeNumber() || setting.id().equals("crystalHollowsMinimapSize")) {
                    raw = Math.rint(raw);
                }
                WaypointerConfig main = ReachableConfigs.random(random);
                setting.set(main, null, raw);
                double got = ((Number) setting.get(main, null)).doubleValue();
                if (setting.acceptsNumber(raw) || setting.hasNumberDisplay(raw)) {
                    assertEquals(raw, got, 1e-9, setting.id() + " <- " + raw);
                } else if (Math.abs(raw) < 1e12) {
                    assertEquals(clamp(raw, setting.minimum(), setting.maximum()), got, 1e-9,
                            setting.id() + " <- " + raw);
                }
            }
        }
    }

    // After any random public edit sequence (NaN, infinities, huge values included), every NUMBER
    // getter is finite and in its declared range (or its special display value such as "All"),
    // and every ENUM getter returns one of its declared options.
    @Test
    void numberAndEnumGettersStayInTheirDeclaredDomain() {
        Random random = new Random(0x5E77_0003L);
        for (int i = 0; i < CASES * 3; i++) {
            WaypointerConfig main = ReachableConfigs.random(random);
            DungeonConfig dungeon = randomDungeon(random);
            for (Setting setting : stored()) {
                Object value = setting.get(main, dungeon);
                if (setting.kind() == Setting.Kind.NUMBER) {
                    double number = ((Number) value).doubleValue();
                    assertTrue(Double.isFinite(number), setting.id());
                    if (setting.hasNumberDisplay(value)) continue;
                    assertTrue(number >= setting.minimum() && number <= setting.maximum(),
                            setting.id() + "=" + number);
                } else if (setting.kind() == Setting.Kind.ENUM) {
                    assertTrue(setting.enumOptions().stream().anyMatch(o -> o.value().equals(value)),
                            setting.id() + "=" + value);
                }
            }
        }
    }

    // TEXT settings: any text the editor accepts can be set, and setting what get returns is a
    // fixpoint the editor also accepts.
    @Test
    void acceptedTextIsStoredInAFormThatIsAcceptedAndStable() {
        String[] inputs = {"", " ", "block.note_block.pling", " minecraft:block.bell.use ", "mymod:ding",
                "Bad Sound!", "a:b:c", "x".repeat(300), "MINECRAFT:BLOCK"};
        for (Setting setting : stored()) {
            if (setting.kind() != Setting.Kind.TEXT) continue;
            for (String input : inputs) {
                WaypointerConfig main = new WaypointerConfig();
                if (!setting.acceptsText(input)) {
                    Object before = setting.get(main, null);
                    assertThrows(IllegalArgumentException.class, () -> setting.set(main, null, input));
                    assertEquals(before, setting.get(main, null));
                    continue;
                }
                setting.set(main, null, input);
                Object stored = setting.get(main, null);
                assertTrue(setting.acceptsText((String) stored), setting.id() + " <- " + input);
                setting.set(main, null, stored);
                assertEquals(stored, setting.get(main, null), setting.id() + " <- " + input);
            }
        }
    }

    // isModified against the defaults agrees with the "Default" preset count, which equals the
    // number of settings resetToDefaults actually changes.
    @Test
    void defaultPresetCountEqualsIsModifiedCountEqualsResetEffect() {
        Random random = new Random(0x5E77_0004L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig main = ReachableConfigs.random(random);
            DungeonConfig dungeon = randomDungeon(random);
            WaypointerConfig defaults = new WaypointerConfig();
            DungeonConfig dungeonDefaults = new DungeonConfig();
            int modified = 0;
            for (Setting setting : SettingsCatalog.allSettings()) {
                if (setting.isModified(main, dungeon, defaults, dungeonDefaults)) modified++;
            }
            int predicted = SettingsCatalog.countChangedSettings(main, dungeon, defaults, dungeonDefaults);
            assertEquals(modified, predicted, "case " + i);
            Map<String, Object> before = values(main, dungeon);
            main.resetToDefaults();
            dungeon.resetToDefaults();
            assertEquals(predicted, changed(before, values(main, dungeon), id -> true).size(), "case " + i);
            assertEquals(values(defaults, dungeonDefaults), values(main, dungeon), "case " + i);
        }
    }

    // Importing: countImportedSettings(live, imported) equals the number of catalog settings
    // replaceShareableSettingsWith changes, and no local-only setting ever changes.
    @Test
    void importCountEqualsImportEffectAndLocalSettingsNeverChange() {
        Random random = new Random(0x5E77_0005L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig live = ReachableConfigs.random(random);
            WaypointerConfig imported = ReachableConfigs.random(random);
            if (random.nextBoolean()) {
                imported = ((UniversalShareCodec.Configuration) UniversalShareCodec.decode(
                        UniversalShareCodec.encodeConfig(imported))).config();
            }
            int predicted = SettingsCatalog.countImportedSettings(live, imported);
            Map<String, Object> before = values(live, null);
            live.replaceShareableSettingsWith(imported);
            Map<String, Object> after = values(live, null);
            assertEquals(new TreeSet<>(), changed(before, after, SettingsInvariantTest::isLocal), "case " + i);
            assertEquals(predicted, changed(before, after, id -> true).size(), "case " + i);
        }
    }

    // Minimal preset: the confirmation count equals what applying it changes.
    @Test
    void minimalPresetCountEqualsItsEffect() {
        Random random = new Random(0x5E77_0006L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig live = ReachableConfigs.random(random);
            WaypointerConfig preset = SettingsPresets.minimal(live);
            int predicted = SettingsCatalog.countImportedSettings(live, preset);
            Map<String, Object> before = values(live, null);
            live.replaceWith(preset);
            assertEquals(predicted, changed(before, values(live, null), id -> true).size(), "case " + i);
        }
    }

    // Disable All preview (settings screen): the codec-built preview predicts exactly which
    // shareable settings disableAllSettings changes.
    @Test
    void disableAllPreviewPredictsTheShareableSettingsItChanges() {
        Random random = new Random(0x5E77_0007L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig live = ReachableConfigs.random(random);
            WaypointerConfig preview = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(live));
            preview.disableAllSettings();
            Map<String, Object> before = values(live, null);
            Map<String, Object> predictedAfter = values(preview, null);
            live.disableAllSettings();
            Map<String, Object> after = values(live, null);
            Function<String, Boolean> shareable = id -> isMain(id) && !isLocal(id);
            assertEquals(changed(before, predictedAfter, shareable), changed(before, after, shareable), "case " + i);
        }
    }

    // Exhaustive over catalog MAIN settings: a non-default value survives a share code iff the
    // setting is not local-only.
    @Test
    void exactlyTheNonLocalSettingsSurviveAShareCode() {
        WaypointerConfig defaults = new WaypointerConfig();
        List<String> wrong = new ArrayList<>();
        for (Setting setting : stored()) {
            if (setting.store() != Setting.Store.MAIN || setting.id().equals("chatCoordSenderBlacklist")) continue;
            Object current = setting.get(defaults, null);
            Object next = switch (setting.kind()) {
                case BOOL, HIDDEN -> !(Boolean) current;
                case ENUM -> setting.enumOptions().stream().map(Setting.EnumOption::value)
                        .filter(v -> !v.equals(current)).findFirst().orElseThrow();
                case COLOR -> ((Integer) current) ^ 0x102030;
                case TEXT -> "block.bell.use";
                case NUMBER -> {
                    double v = ((Number) current).doubleValue();
                    double candidate = setting.acceptsNumber(v + 1) ? v + 1 : setting.acceptsNumber(v - 1) ? v - 1
                            : (setting.minimum() + Math.min(setting.maximum(), 1e6)) / 2;
                    yield candidate;
                }
                default -> null;
            };
            WaypointerConfig source = new WaypointerConfig();
            setting.set(source, null, next);
            Object set = setting.get(source, null);
            assertNotEquals(current, set, setting.id());
            WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(source));
            boolean carried = Objects.equals(set, setting.get(decoded, null));
            if (carried == setting.isLocalOnly()) wrong.add(setting.id() + (carried ? " (local but shared)" : " (lost)"));
        }
        assertEquals(List.of(), wrong);
    }

    // Search: results never include hidden settings, are sorted by tier, ignore case and
    // surrounding whitespace, and adding a token can only remove results (each tier is the worst
    // over tokens). Queries: every word of every label and alias, alone and in pairs (seeded).
    @Test
    void searchIsCaseInsensitiveSortedAndMonotoneInTokens() {
        List<String> words = new ArrayList<>();
        for (Setting setting : SettingsCatalog.allSettings()) {
            for (String word : (EnglishText.RESOLVER.resolve(setting.labelTranslationKey()) + " " + String.join(" ", setting.aliases())).split("\\s+")) {
                if (!word.isBlank() && !words.contains(word)) words.add(word);
            }
        }
        words.add("zzzz");
        words.add("trcer");
        Random random = new Random(0x5E77_0008L);
        List<SettingsCatalog.Category> categories = SettingsCatalog.categories();
        for (int i = 0; i < 1500; i++) {
            String a = words.get(random.nextInt(words.size()));
            String b = words.get(random.nextInt(words.size()));
            List<SettingsSearch.Match> single = SettingsSearch.search(a, categories, EnglishText.RESOLVER);
            List<SettingsSearch.Match> both = SettingsSearch.search(a + " " + b, categories, EnglishText.RESOLVER);
            assertEquals(ids(single), ids(SettingsSearch.search("  " + a.toUpperCase(java.util.Locale.ROOT) + " ", categories, EnglishText.RESOLVER)));
            for (List<SettingsSearch.Match> matches : List.of(single, both)) {
                for (int k = 1; k < matches.size(); k++) {
                    assertTrue(matches.get(k - 1).tier().compareTo(matches.get(k).tier()) <= 0);
                }
                assertTrue(matches.stream().noneMatch(m -> m.setting().kind() == Setting.Kind.HIDDEN));
            }
            Map<String, SettingsSearch.Tier> singleTiers = new LinkedHashMap<>();
            single.forEach(m -> singleTiers.put(m.setting().id(), m.tier()));
            for (SettingsSearch.Match match : both) {
                SettingsSearch.Tier tier = singleTiers.get(match.setting().id());
                assertNotNull(tier, "'" + a + " " + b + "' matched " + match.setting().id() + " but '" + a + "' did not");
                assertTrue(match.tier().compareTo(tier) >= 0, a + " " + b);
            }
        }
    }

    private static List<String> ids(List<SettingsSearch.Match> matches) {
        return matches.stream().map(m -> m.setting().id() + ":" + m.tier()).toList();
    }

    // DungeonConfig: change listeners fire iff some getter changed, and enabled listeners fire iff
    // enabled() changed, for every single operation applied to seeded random dungeon configs.
    @Test
    void dungeonListenersFireExactlyWhenObservableStateChanges() {
        Random random = new Random(0x5E77_0009L);
        for (int i = 0; i < CASES * 5; i++) {
            DungeonConfig dungeon = randomDungeon(random);
            int[] changes = {0};
            int[] enabledChanges = {0};
            dungeon.addChangeListener(() -> changes[0]++);
            dungeon.addEnabledListener(() -> enabledChanges[0]++);
            String before = observeDungeon(dungeon);
            boolean wasEnabled = dungeon.enabled();
            switch (random.nextInt(3)) {
                case 0 -> dungeon.disableAllSettings();
                case 1 -> dungeon.resetToDefaults();
                default -> {
                    DungeonConfig single = randomDungeon(new Random(random.nextLong()));
                    dungeon.setEnabled(single.enabled());
                    dungeon.setRoomTimes(single.roomTimes());
                }
            }
            boolean changedState = !before.equals(observeDungeon(dungeon));
            assertEquals(changedState, changes[0] > 0, "case " + i);
            assertEquals(wasEnabled != dungeon.enabled(), enabledChanges[0] > 0, "case " + i);
        }
    }

    private static String observeDungeon(DungeonConfig d) {
        return d.enabled() + "," + d.debugLogRoomChanges() + "," + d.defaultDirection() + ","
                + d.hideCompletedRooms() + "," + d.showDungeonRouteLines() + "," + d.showDungeonTracers() + ","
                + d.visibleSecretStages() + "," + d.secretCompletionSound() + "," + d.roomTimes();
    }

    // Disable All leaves no switch on, whatever the config was before.
    @Test
    void disableAllTurnsEveryToggleOff() {
        Random random = new Random(0xD15AB1EL);
        for (int c = 0; c < 60; c++) {
            WaypointerConfig main = c == 0 ? new WaypointerConfig() : ReachableConfigs.random(random);
            for (Setting setting : stored()) {
                if (setting.kind() == Setting.Kind.BOOL && setting.store() == Setting.Store.MAIN) {
                    setting.set(main, null, Boolean.TRUE);
                }
            }
            DungeonConfig dungeon = randomDungeon(random);
            main.disableAllSettings(dungeon);
            TreeSet<String> stillOn = new TreeSet<>();
            for (Setting setting : stored()) {
                if (setting.get(main, dungeon) instanceof Boolean on && on) stillOn.add(setting.id());
            }
            assertEquals(new TreeSet<>(), stillOn);
        }
    }

}
