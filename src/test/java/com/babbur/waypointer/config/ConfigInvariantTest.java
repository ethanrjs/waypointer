package com.babbur.waypointer.config;

import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeSet;

import static com.babbur.waypointer.config.ReachableConfigs.json;
import static com.babbur.waypointer.config.ReachableConfigs.observe;
import static com.babbur.waypointer.config.ReachableConfigs.observeStyle;
import static org.junit.jupiter.api.Assertions.*;

class ConfigInvariantTest {

    private static final Gson GSON = new Gson();
    private static final int CASES = 1500;

    private static void assertExclusive(WaypointerConfig config, String where) {
        assertFalse(config.allowBackwardProgress() && config.skipAheadMechanicEnabled(),
                "step back and skip ahead both on after " + where);
    }

    static String diff(JsonObject a, JsonObject b) {
        StringBuilder out = new StringBuilder();
        TreeSet<String> keys = new TreeSet<>(a.keySet());
        keys.addAll(b.keySet());
        for (String key : keys) {
            if (!Objects.equals(a.get(key), b.get(key))) {
                out.append(key).append(": ").append(a.get(key)).append(" -> ").append(b.get(key)).append("; ");
            }
        }
        return out.toString();
    }

    private static WaypointerConfig loadJson(WaypointerConfig config) {
        return WaypointerConfig.fromJson(GSON.toJson(config));
    }

    // Exhaustive: every sequence of length <= 4 over {setAllow(t/f), setSkip(t/f)}, from each of the
    // three exclusive start states, matches the model "turning one on turns the other off".
    @Test
    void stepBackAndSkipAheadFollowTheExclusionModelForEverySetterSequenceUpToFour() {
        boolean[][] starts = {{false, true}, {false, false}, {true, false}};
        for (boolean[] start : starts) {
            for (int length = 0; length <= 4; length++) {
                int sequences = 1 << (2 * length);
                for (int code = 0; code < sequences; code++) {
                    WaypointerConfig config = new WaypointerConfig();
                    config.setSkipAheadMechanicEnabled(start[1]);
                    config.setAllowBackwardProgress(start[0]);
                    boolean allow = start[0];
                    boolean skip = start[1];
                    StringBuilder trace = new StringBuilder(Arrays.toString(start));
                    for (int step = 0; step < length; step++) {
                        int op = (code >> (2 * step)) & 3;
                        boolean value = (op & 1) == 1;
                        if (op < 2) {
                            config.setAllowBackwardProgress(value);
                            allow = value;
                            if (value) skip = false;
                            trace.append(" allow=").append(value);
                        } else {
                            config.setSkipAheadMechanicEnabled(value);
                            skip = value;
                            if (value) allow = false;
                            trace.append(" skip=").append(value);
                        }
                        assertExclusive(config, trace.toString());
                    }
                    assertEquals(allow, config.allowBackwardProgress(), trace.toString());
                    assertEquals(skip, config.skipAheadMechanicEnabled(), trace.toString());
                }
            }
        }
    }

    // Seeded random setter sequences (all public setters, hostile inputs), then every way a config is
    // copied or loaded: JSON reload, both share codecs, replaceShareable, export snapshot.
    @Test
    void stepBackAndSkipAheadStayExclusiveThroughEveryLoadCopyAndImportPath() throws Exception {
        Random random = new Random(0x5EED_0001L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            assertExclusive(config, "setters, case " + i);
            assertExclusive(loadJson(config), "JSON reload, case " + i);
            assertExclusive(WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)), "WPC, case " + i);
            assertExclusive(V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)), "v10 body, case " + i);
            assertExclusive(config.exportSnapshot(), "snapshot, case " + i);
            WaypointerConfig target = ReachableConfigs.random(random);
            target.replaceShareableSettingsWith(config);
            assertExclusive(target, "replaceShareable, case " + i);
        }
    }

    // Exhaustive over schema versions 1..9 and the four flag combinations written by hand or by
    // older versions: loading never yields both, and when both were on, step back wins.
    @Test
    void loadingAnyFlagCombinationAtAnySchemaKeepsStepBackAndDropsSkipAhead() {
        for (int schema = 1; schema <= 9; schema++) {
            for (int bits = 0; bits < 4; bits++) {
                boolean allow = (bits & 1) != 0;
                boolean skip = (bits & 2) != 0;
                JsonObject raw = new JsonObject();
                raw.addProperty("configSchemaVersion", schema);
                raw.addProperty("allowBackwardProgress", allow);
                raw.addProperty("skipAheadMechanicEnabled", skip);
                WaypointerConfig loaded = WaypointerConfig.fromJson(raw.toString());
                assertEquals(allow, loaded.allowBackwardProgress(), raw.toString());
                assertEquals(skip && !allow, loaded.skipAheadMechanicEnabled(), raw.toString());
                WaypointerConfig target = new WaypointerConfig();
                target.replaceShareableSettingsWith(loaded);
                assertEquals(allow, target.allowBackwardProgress(), raw.toString());
                assertExclusive(target, raw.toString());
            }
        }
    }

    // Tagged (v10) config fields are decoded in ascending tag order; skip ahead (50) precedes
    // step back (90), so a crafted share with both on resolves to step back, like a JSON load.
    @Test
    void aTaggedShareWithBothFlagsOnDecodesToStepBack() throws Exception {
        WaypointerConfig decoded = WaypointerConfigCodec.decodeTaggedFields(List.of(
                new WaypointerConfigCodec.TaggedField(50, new byte[] {1}),
                new WaypointerConfigCodec.TaggedField(90, new byte[] {1})));
        assertTrue(decoded.allowBackwardProgress());
        assertFalse(decoded.skipAheadMechanicEnabled());
    }

    // fromJson(toJson(c)) restores the exact persisted state and every getter, for seeded random
    // reachable configs; a second reload is a fixpoint.
    @Test
    void jsonReloadIsLosslessForReachableConfigs() {
        Random random = new Random(0x5EED_0002L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            WaypointerConfig reloaded = loadJson(config);
            assertEquals(json(config), json(reloaded), "case " + i + " " + diff(json(config), json(reloaded)));
            assertEquals(observe(config), observe(reloaded), "case " + i);
            assertEquals(json(reloaded), json(loadJson(reloaded)), "case " + i);
        }
    }

    // Every double getter is finite and every color getter is 24-bit after any random sequence of
    // public edits (NaN, infinities, +-1e300, negatives, Integer.MIN/MAX among the inputs).
    @Test
    void gettersStayFiniteAndColorsStay24BitAfterHostileSetterInput() {
        Random random = new Random(0x5EED_0003L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            observe(config).forEach((name, value) -> {
                if (value instanceof Double d) assertTrue(Double.isFinite(d), name + "=" + d);
                if (value instanceof Integer n && name.endsWith("Color")) {
                    assertEquals(n & 0xFFFFFF, n, name);
                }
                assertNotNull(value, name);
            });
        }
    }

    // A setter that rejects its input by throwing must leave the persisted state untouched.
    @Test
    void aRejectedEditLeavesTheConfigUnchanged() {
        Random random = new Random(0x5EED_0004L);
        int rejected = 0;
        for (int i = 0; i < CASES * 4; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            JsonObject before = json(config);
            if (!ReachableConfigs.applyRandomEdit(config, random)) {
                rejected++;
                assertEquals(before, json(config), "case " + i);
            }
        }
        assertTrue(rejected > 0, "the generator never produced rejected input");
    }

    // resetToDefaults equals a fresh config in every persisted field except the user's named style
    // library, for seeded random reachable configs.
    @Test
    void resetToDefaultsEqualsAFreshConfigExceptNamedStyles() {
        Random random = new Random(0x5EED_0005L);
        JsonObject fresh = json(new WaypointerConfig());
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            config.resetToDefaults();
            assertEquals(ReachableConfigs.without(fresh, "namedStyles"),
                    ReachableConfigs.without(json(config), "namedStyles"), "case " + i + " " + diff(fresh, json(config)));
        }
    }

    // disableAllSettings is idempotent and keeps the flag exclusion.
    @Test
    void disableAllIsIdempotent() {
        Random random = new Random(0x5EED_0006L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            config.disableAllSettings();
            JsonObject once = json(config);
            config.disableAllSettings();
            assertEquals(once, json(config), "case " + i + " " + diff(once, json(config)));
            assertExclusive(config, "disableAll");
        }
    }

    // ---- shareable field set ----

    /** One persisted field, read and written raw through the settings table. */
    record Persisted(ConfigSetting<Object> setting, Class<?> type) {
        String name() { return setting.name; }
        Object get(WaypointerConfig config) { return setting.stored(config); }
        void set(WaypointerConfig config, Object value) { setting.store(config, value); }
    }

    /** Every setting stored in a field of its own; the table names every persisted field. */
    @SuppressWarnings("unchecked")
    static List<Persisted> persistedFields() {
        List<Persisted> out = new ArrayList<>();
        for (ConfigSetting<?> setting : WaypointerConfig.SETTINGS) {
            Field field;
            try {
                field = WaypointerConfig.class.getDeclaredField(setting.name);
            } catch (NoSuchFieldException derived) {
                continue;
            }
            out.add(new Persisted((ConfigSetting<Object>) setting, field.getType()));
        }
        return out;
    }

    private static List<Object> candidates(Persisted field, Object current) {
        Class<?> type = field.type();
        if (type == boolean.class) return List.of(!(Boolean) current);
        if (type == int.class) return List.of((Integer) current + 1, 0, 2, 3, 100, 150, 0x123456, 2000);
        if (type == double.class) return List.of(0.75, 0.5, 2.0, 7.0, 50.0, 1.5);
        if (type == String.class) return List.of("block.note_block.pling", "DIAMOND", "A");
        if (type.isEnum()) {
            List<Object> out = new ArrayList<>(Arrays.asList(type.getEnumConstants()));
            out.remove(current);
            return out;
        }
        if (type == List.class) return List.of(new ArrayList<>(List.of("Steve")));
        if (type == int[].class) {
            int[] palette = new int[16];
            Arrays.fill(palette, 0x123456);
            return List.of(palette);
        }
        if (type == Map.class) {
            if (field.name().equals("crystalHollowsDetections")) {
                return List.of(new java.util.LinkedHashMap<>(Map.of("jungle_temple", false)));
            }
            return List.of(new java.util.LinkedHashMap<>(Map.of("hub", WaypointStyle.EMPTY.with("labelScale", 2.0))));
        }
        throw new AssertionError("no candidates for " + field);
    }

    /** A copy of a fresh config with one field changed so that some getter sees the change, if any can. */
    private static WaypointerConfig withChanged(Persisted field) {
        WaypointerConfig base = new WaypointerConfig();
        Map<String, Object> seen = observe(base);
        WaypointerConfig fallback = null;
        for (Object candidate : candidates(field, field.get(base))) {
            WaypointerConfig changed = new WaypointerConfig();
            field.set(changed, candidate);
            if (fallback == null) fallback = changed;
            if (!observe(changed).equals(seen)) return changed;
        }
        return fallback;
    }

    private interface Pipeline { WaypointerConfig apply(WaypointerConfig source) throws Exception; }

    private static TreeSet<String> carried(Pipeline pipeline) throws Exception {
        TreeSet<String> out = new TreeSet<>();
        WaypointerConfig plain = pipeline.apply(new WaypointerConfig());
        for (Persisted field : persistedFields()) {
            WaypointerConfig through = pipeline.apply(withChanged(field));
            if (!Objects.deepEquals(field.get(plain), field.get(through))) out.add(field.name());
        }
        return out;
    }

    // Field-by-field: change one persisted field, push the config through a pipeline, and see if
    // the change arrives. Import (replaceShareable) must carry exactly what share codes carry.
    @Test
    void replaceShareableCarriesExactlyTheFieldsShareCodesCarry() throws Exception {
        TreeSet<String> replace = carried(source -> {
            WaypointerConfig target = new WaypointerConfig();
            target.replaceShareableSettingsWith(source);
            return target;
        });
        TreeSet<String> wpc = carried(source -> WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(source)));
        TreeSet<String> v10 = carried(source -> V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(source)));
        assertEquals(wpc, v10, "WPC and v10 config codes carry different fields");
        assertEquals(wpc, replace, "replaceShareable vs share codes");
        assertTrue(wpc.contains("allowBackwardProgress") && wpc.contains("skipAheadMechanicEnabled") && wpc.size() > 90,
                "probe found too few carried fields: " + wpc);
        assertFalse(wpc.contains("menuOpacity") || wpc.contains("namedStyles"), wpc.toString());
    }

    // For seeded random reachable configs: importing c's share code into any target gives the same
    // getters as copying c directly, and encode(decode(encode(c))) == encode(c).
    @Test
    void importingAShareCodeEqualsCopyingTheSettingsDirectly() throws Exception {
        Random random = new Random(0x5EED_0007L);
        for (int i = 0; i < CASES / 3; i++) {
            WaypointerConfig source = ReachableConfigs.random(random);
            WaypointerConfig targetSeed = ReachableConfigs.random(random);
            String code = UniversalShareCodec.encodeConfig(source);
            WaypointerConfig viaV10 = ((UniversalShareCodec.Configuration) UniversalShareCodec.decode(code)).config();
            WaypointerConfig viaWpc = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(source));
            assertEquals(code, UniversalShareCodec.encodeConfig(viaV10), "v10 fixpoint, case " + i);
            assertEquals(WaypointerConfigCodec.encode(source), WaypointerConfigCodec.encode(viaWpc),
                    "WPC fixpoint, case " + i);

            Map<String, Object> direct = importInto(targetSeed, source);
            assertEquals(direct, importInto(targetSeed, viaV10), "v10 import, case " + i);
            assertEquals(direct, importInto(targetSeed, viaWpc), "WPC import, case " + i);
        }
    }

    private static Map<String, Object> importInto(WaypointerConfig seed, WaypointerConfig source) {
        WaypointerConfig target = seed.exportSnapshot();
        target.replaceShareableSettingsWith(source);
        return observe(target);
    }

    // ---- styles ----

    // capture(c) applied to a fresh config reproduces capture(c), for seeded random reachable configs.
    @Test
    void capturingThenApplyingAStyleReproducesIt() {
        Random random = new Random(0x5EED_0008L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig config = ReachableConfigs.random(random);
            WaypointStyle captured = WaypointStyles.capture(config);
            WaypointerConfig applied = new WaypointerConfig();
            WaypointStyles.applyTo(applied, captured);
            assertEquals(captured, WaypointStyles.capture(applied), "case " + i);
        }
    }

    // Applying A then B equals applying A overlaid by B (style properties don't interact), for
    // seeded random styles over seeded random bases.
    @Test
    void layeringTwoStylesEqualsApplyingTheirOverlay() {
        Random random = new Random(0x5EED_0009L);
        for (int i = 0; i < CASES; i++) {
            WaypointerConfig base = ReachableConfigs.random(random);
            WaypointStyle a = ReachableConfigs.randomValidStyle(random);
            WaypointStyle b = ReachableConfigs.randomValidStyle(random);
            WaypointerConfig sequential = WaypointStyles.preview(WaypointStyles.preview(base, a), b);
            Map<String, String> overlay = new java.util.LinkedHashMap<>(a.values());
            overlay.putAll(b.values());
            WaypointerConfig merged = WaypointStyles.preview(base, new WaypointStyle(overlay));
            assertEquals(WaypointStyles.capture(sequential), WaypointStyles.capture(merged),
                    "case " + i + " a=" + a + " b=" + b);
        }
    }

    // normalize keeps only entries that apply, so it is idempotent and never adds entries.
    @Test
    void normalizeIsIdempotentAndOnlyDropsEntries() {
        Random random = new Random(0x5EED_000AL);
        for (int i = 0; i < CASES; i++) {
            WaypointStyle style = ReachableConfigs.randomStyle(random);
            WaypointStyle once = WaypointStyles.normalize(style);
            assertEquals(once, WaypointStyles.normalize(once), "case " + i);
            once.values().forEach((k, v) -> assertEquals(v, style.values().get(k)));
            assertEquals(WaypointStyles.capture(WaypointStyles.preview(new WaypointerConfig(), style)),
                    WaypointStyles.capture(WaypointStyles.preview(new WaypointerConfig(), once)), "case " + i);
        }
    }

    private static final String[] ZONES = {"hub", "mineshaft_crystal", "mineshaft", "dungeon_f7", "dungeon",
            "crystal_hollows", "dwarven_mines", "goblin_queens_den", "unknown"};
    private static final String[] PRESETS = {"", "A", "B", "Zone", "missing"};

    private static WaypointerConfig layeredByHand(WaypointerConfig base, WaypointGroup group, Waypoint point) {
        WaypointerConfig draft = base.exportSnapshot();
        WaypointStyles.applyTo(draft, base.namedStyle(base.preferredStyleId()));
        if (group != null) {
            for (String key : WaypointStyles.zoneKeys(group.zoneId())) WaypointStyles.applyTo(draft, base.zoneStyle(key));
            WaypointStyles.applyTo(draft, base.namedStyle(group.stylePresetId()));
            WaypointStyles.applyTo(draft, group.styleOverride());
        }
        if (point != null) WaypointStyles.applyTo(draft, point.styleOverride());
        return draft;
    }

    private static boolean anyLayerSetsColor(WaypointerConfig base, WaypointGroup group, Waypoint point) {
        List<WaypointStyle> layers = new ArrayList<>(List.of(base.namedStyle(base.preferredStyleId()),
                base.namedStyle(group.stylePresetId()), group.styleOverride(), point.styleOverride()));
        for (String key : WaypointStyles.zoneKeys(group.zoneId())) layers.add(base.zoneStyle(key));
        return layers.stream().anyMatch(style -> style.values().containsKey("defaultWaypointColor"));
    }

    // Cache coherence: after every step of a seeded random edit sequence (global setters, named /
    // zone / preferred styles, route preset, route and waypoint overrides, zone moves), resolve()
    // equals layering global < zone family < zone < preset < route < waypoint by hand, in every
    // getter; route and waypoint colors agree with it whenever some layer sets a color.
    @Test
    void resolvedStylesMatchFreshLayeringAfterEveryEdit() {
        Random random = new Random(0x5EED_000BL);
        for (int run = 0; run < 60; run++) {
            WaypointerConfig base = ReachableConfigs.random(random);
            WaypointGroup group = WaypointGroup.create("Route", ZONES[random.nextInt(ZONES.length)]);
            Waypoint point = Waypoint.at(1, 2, 3).withColor(random.nextInt(1 << 24));
            for (int step = 0; step < 25; step++) {
                switch (random.nextInt(7)) {
                    case 0 -> group.setStyleOverride(ReachableConfigs.randomValidStyle(random));
                    case 1 -> group.setStylePresetId(PRESETS[random.nextInt(PRESETS.length)]);
                    case 2 -> group.setZoneId(ZONES[random.nextInt(ZONES.length)]);
                    case 3 -> point = point.withStyleOverride(ReachableConfigs.randomValidStyle(random));
                    case 4 -> base.putNamedStyle(PRESETS[1 + random.nextInt(PRESETS.length - 1)],
                            ReachableConfigs.randomValidStyle(random));
                    case 5 -> base.setZoneStyle(WaypointStyles.zoneKeys(ZONES[random.nextInt(ZONES.length)]).getFirst(),
                            ReachableConfigs.randomValidStyle(random));
                    default -> ReachableConfigs.applyRandomEdit(base, random);
                }
                ResolvedStyle resolved = WaypointStyles.resolve(base, group, point);
                String where = "run " + run + " step " + step;
                assertEquals(observeStyle(layeredByHand(base, group, point)), observeStyle(resolved), where);
                assertEquals(observeStyle(layeredByHand(base, group, null)),
                        observeStyle(WaypointStyles.resolve(base, group, null)), where);
                if (anyLayerSetsColor(base, group, point)) {
                    assertEquals(resolved.defaultWaypointColor(), WaypointStyles.waypointColor(base, group, point), where);
                }
                assertEquals(observeStyle(WaypointStyles.resolve(base, group, null)),
                        observeStyle(AppearanceScope.route(base, group, group::setStyleOverride).effective()), where);
            }
        }
    }

    // Appearance editor: capturing a property at a level makes that level's effective value equal
    // the requested one, and inheriting it makes the effective value the inherited one; for route,
    // waypoint and zone levels, seeded random properties and values.
    @Test
    void appearanceLevelsShowWhatWasSetOrInherited() {
        Random random = new Random(0x5EED_000CL);
        List<String> properties = new ArrayList<>(new TreeSet<>(WaypointStyles.supportedProperties()));
        for (int run = 0; run < 300; run++) {
            WaypointerConfig base = ReachableConfigs.random(random);
            WaypointGroup group = WaypointGroup.create("Route", ZONES[random.nextInt(ZONES.length)]);
            group.add(Waypoint.at(1, 2, 3));
            group.setStyleOverride(ReachableConfigs.randomValidStyle(random));
            AppearanceScope scope = switch (random.nextInt(3)) {
                case 0 -> AppearanceScope.route(base, group, group::setStyleOverride);
                case 1 -> AppearanceScope.waypoint(base, group, 0, style -> group.setWaypointStyle(0, style));
                default -> AppearanceScope.zone(base, WaypointStyles.zoneKeys(group.zoneId()).getLast());
            };
            for (int step = 0; step < 10; step++) {
                String property = properties.get(random.nextInt(properties.size()));
                if (random.nextInt(3) == 0) {
                    scope.inherit(property);
                    assertEquals(scope.inheritedValue(property), WaypointStyles.valueOf(scope.effective(), property),
                            "inherit " + property);
                    continue;
                }
                WaypointerConfig draft = scope.effective();
                ReachableConfigs.applyRandomScalar(draft, random);
                WaypointStyles.applyTo(draft, ReachableConfigs.randomValidStyle(random));
                scope.capture(draft, property);
                assertEquals(WaypointStyles.valueOf(draft, property), WaypointStyles.valueOf(scope.effective(), property),
                        scope.level() + " " + property);
            }
        }
    }

    // Zone keys: never empty for a real id, at most [family, exact], the exact key is canonical, and a
    // family key leads its own key list (mineshaft canonicalizes to mineshaft_unknown under it).
    @Test
    void zoneKeysAreFamilyThenCanonicalExactId() {
        List<String> ids = new ArrayList<>(List.of(ZONES));
        for (com.babbur.waypointer.core.Zone zone : com.babbur.waypointer.core.Zone.knownZones()) ids.add(zone.id());
        ids.addAll(List.of("mineshaft_crystal_legacy", "dungeon_m3", "jungle_temple", "MINESHAFT"));
        for (String id : ids) {
            List<String> keys = WaypointStyles.zoneKeys(id);
            assertTrue(keys.size() == 1 || keys.size() == 2, id + " " + keys);
            assertEquals(com.babbur.waypointer.core.Zone.canonicalId(id), keys.getLast(), id);
            assertEquals(keys.getFirst(), WaypointStyles.zoneKeys(keys.getFirst()).getFirst(), id + " family");
        }
    }

    // ---- storage ----

    private static WaypointGroup randomGroup(Random random, boolean lockColors) {
        WaypointGroup group = WaypointGroup.create(random.nextBoolean() ? "Route" : "R\u00e9 \"q\"",
                ZONES[random.nextInt(ZONES.length)]);
        int size = random.nextInt(8);
        for (int i = 0; i < size; i++) {
            int flags = random.nextInt(1 << 22) & random.nextInt(1 << 22) & random.nextInt(1 << 22);
            Waypoint point = new Waypoint(random.nextInt(2000) - 1000, random.nextInt(320) - 64,
                    random.nextInt(2000) - 1000, random.nextBoolean() ? "" : "p" + i,
                    random.nextInt(1 << 24), flags, random.nextBoolean() ? 0.0 : random.nextDouble() * 120);
            if (random.nextInt(4) == 0) point = point.withStyleOverride(ReachableConfigs.randomValidStyle(random));
            if (random.nextInt(4) == 0) point = point.withPreciseSixteenths(random.nextInt(32000) - 16000,
                    random.nextInt(32000) - 16000, random.nextInt(32000) - 16000);
            group.add(point);
        }
        // A lock made while the gradient is AUTO leaves unlocked subwaypoints of that waypoint on
        // their old color until the next recolor, which a reload performs (reported, not pinned).
        if (lockColors && size > 0 && random.nextBoolean()) {
            group.lockWaypointColor(random.nextInt(size), random.nextInt(1 << 24));
        }
        if (random.nextBoolean()) group.setGradientMode(WaypointGroup.GradientMode.values()[random.nextInt(3)]);
        if (random.nextBoolean()) group.setLoadMode(WaypointGroup.LoadMode.values()[
                random.nextInt(WaypointGroup.LoadMode.values().length)]);
        if (random.nextBoolean()) group.setSkipAheadEnabled(random.nextBoolean());
        if (random.nextBoolean()) group.setStaticColor(random.nextInt());
        if (random.nextBoolean()) group.setGradientStartColor(random.nextInt());
        if (random.nextBoolean()) group.setCustomRadius(ReachableConfigs.randomDouble(random));
        if (random.nextBoolean()) group.setStylePresetId(PRESETS[random.nextInt(PRESETS.length)]);
        if (random.nextBoolean()) group.setStyleOverride(ReachableConfigs.randomValidStyle(random));
        if (random.nextBoolean()) group.setRouteNumber(1 + random.nextInt(50));
        if (random.nextBoolean()) group.setEnabled(false);
        if (size > 0 && random.nextBoolean()) group.setCurrentIndex(random.nextInt(size + 1));
        return group;
    }

    // Storage JSON of a persisted route is a fixpoint: groupToJson(groupFromJson(groupToJson(g)))
    // == groupToJson(g), for seeded random routes (random flags, styles, precise positions, modes;
    // no temporary waypoints, which never reach a persisted route; no AUTO-mode color locks).
    @Test
    void savedRouteJsonIsAFixpointOfLoading() {
        Random random = new Random(0x5EED_000DL);
        for (int i = 0; i < CASES * 2; i++) {
            WaypointGroup group = randomGroup(random, false);
            JsonObject saved = Storage.groupToJson(group);
            JsonObject reloaded = Storage.groupToJson(Storage.groupFromJson(saved));
            assertEquals(saved, reloaded, "case " + i + " " + diff(saved, reloaded));
        }
    }

    // With color locks in the mix, one load normalizes: loading a loaded route changes nothing.
    @Test
    void loadingAnAlreadyLoadedRouteChangesNothing() {
        Random random = new Random(0x5EED_000FL);
        for (int i = 0; i < CASES * 2; i++) {
            JsonObject once = Storage.groupToJson(Storage.groupFromJson(Storage.groupToJson(randomGroup(random, true))));
            JsonObject twice = Storage.groupToJson(Storage.groupFromJson(once));
            assertEquals(once, twice, "case " + i + " " + diff(once, twice));
        }
    }

    // A whole waypoints.json (routes plus folders) written, read into a new manager and written
    // again is the same JSON (key order of the route-number map may differ), for seeded random managers.
    @Test
    void savedWaypointFileIsAFixpointOfLoading(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        Random random = new Random(0x5EED_000EL);
        for (int i = 0; i < 30; i++) {
            com.babbur.waypointer.core.ActiveGroupManager manager = new com.babbur.waypointer.core.ActiveGroupManager();
            List<WaypointGroup> groups = new ArrayList<>();
            for (int g = random.nextInt(6); g > 0; g--) {
                WaypointGroup group = randomGroup(random, false);
                manager.add(group);
                groups.add(group);
            }
            for (WaypointGroup group : groups) {
                if (random.nextInt(3) == 0 && manager.folderIdForGroup(group.id()) == null) {
                    manager.createFolder("F" + i, group.zoneId(), List.of(group.id()));
                }
            }
            java.nio.file.Path first = dir.resolve("a" + i + ".json");
            java.nio.file.Path second = dir.resolve("b" + i + ".json");
            new Storage(first).save(manager);
            com.babbur.waypointer.core.ActiveGroupManager loaded = new com.babbur.waypointer.core.ActiveGroupManager();
            new Storage(first).load(loaded);
            new Storage(second).save(loaded);
            assertEquals(com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(first)),
                    com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(second)), "case " + i);
        }
    }

    // Guards the generators above against silently shrinking (e.g. a refactor renaming setters).
    @Test
    void generatorsCoverThePublicApi() {
        assertTrue(observe(new WaypointerConfig()).size() > 100);
        assertTrue(ReachableConfigs.SCALAR_SETTERS.size() > 100);
        for (Method m : ReachableConfigs.SCALAR_SETTERS) assertNotNull(m);
    }

    // Counterexample found by this suite, now fixed: a hand-edited NaN made every save throw.
    @Test
    void nonFiniteNumbersInConfigJsonFallBackToDefaultsAndStaySaveable() {
        WaypointerConfig loaded = WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":9,\"tracerOpacity\":NaN,\"labelScale\":Infinity}");
        WaypointerConfig defaults = new WaypointerConfig();
        org.junit.jupiter.api.Assertions.assertEquals(defaults.tracerOpacity(), loaded.tracerOpacity());
        org.junit.jupiter.api.Assertions.assertEquals(defaults.labelScale(), loaded.labelScale());
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(loaded::exportSnapshot);
    }


}
