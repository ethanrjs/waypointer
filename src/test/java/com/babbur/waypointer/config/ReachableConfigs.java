package com.babbur.waypointer.config;

import com.babbur.waypointer.core.WaypointStyle;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Builds configs only through the public API (setters, style and blacklist mutators), so every
 * config it returns is one a player can reach in game. Inputs include NaN, infinities, huge and
 * negative numbers and out-of-domain strings, because setters are the boundary that must absorb them.
 */
public final class ReachableConfigs {

    public static final Gson RAW_GSON = new GsonBuilder().serializeSpecialFloatingPointValues().create();

    static final List<Method> SCALAR_SETTERS = scalarSetters();
    private static final String[] SOUND_IDS = {"", " ", "entity.experience_orb.pickup",
            "block.note_block.pling", "minecraft:block.bell.use", "mymod:ding", "Bad Sound!", "a:b:c"};
    private static final String[] ICONS = {"NONE", "diamond", "CIRCLE", "square", "STAR", "bogus", null,
            "CUSTOM:" + "01".repeat(40) + "1", "custom:" + "1".repeat(81), "CUSTOM:2"};
    private static final String[] STYLE_IDS = {"", "A", "B", " A ", "Zone"};
    private static final String[] ZONE_KEYS = {"hub", "mineshaft", "mineshaft_crystal", "dungeon",
            "dungeon_f7", "crystal_hollows", "", " "};
    private static final String[] SENDERS = {"Steve", "steve", " Alex ", "", "ThisNameIsWayTooLongForMinecraft"};

    private ReachableConfigs() {}

    private static List<Method> scalarSetters() {
        List<Method> out = new ArrayList<>();
        for (Method method : WaypointerConfig.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || Modifier.isStatic(method.getModifiers())) continue;
            if (!method.getName().startsWith("set") || method.getParameterCount() != 1) continue;
            Class<?> type = method.getParameterTypes()[0];
            if (type == boolean.class || type == int.class || type == double.class || type.isEnum()) {
                out.add(method);
            }
        }
        out.sort(Comparator.comparing(Method::getName)
                .thenComparing(method -> method.getParameterTypes()[0].getName()));
        return List.copyOf(out);
    }

    public static WaypointerConfig random(Random random) {
        WaypointerConfig config = new WaypointerConfig();
        int steps = random.nextInt(80);
        for (int i = 0; i < steps; i++) applyRandomEdit(config, random);
        return config;
    }

    public static double randomDouble(Random random) {
        return switch (random.nextInt(12)) {
            case 0 -> Double.NaN;
            case 1 -> random.nextBoolean() ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
            case 2 -> random.nextBoolean() ? 1e300 : -1e300;
            case 3 -> random.nextBoolean() ? -0.0 : Double.MIN_VALUE;
            case 4 -> random.nextInt(10) / 4.0;
            case 5 -> random.nextDouble();
            case 6 -> -random.nextDouble() * 50;
            default -> random.nextDouble() * 150;
        };
    }

    public static int randomInt(Random random) {
        return switch (random.nextInt(10)) {
            case 0 -> Integer.MIN_VALUE;
            case 1 -> Integer.MAX_VALUE;
            case 2 -> random.nextInt();
            case 3 -> random.nextInt(1 << 24);
            case 4 -> 33;
            default -> random.nextInt(400) - 50;
        };
    }

    static Object randomArgument(Class<?> type, Random random) {
        if (type == boolean.class) return random.nextBoolean();
        if (type == int.class) return randomInt(random);
        if (type == double.class) return randomDouble(random);
        Object[] constants = type.getEnumConstants();
        return random.nextInt(constants.length + 1) == 0 ? null : constants[random.nextInt(constants.length)];
    }

    /** One random public mutation. Returns false when the API rejected the input with an exception. */
    public static boolean applyRandomEdit(WaypointerConfig config, Random random) {
        try {
            switch (random.nextInt(20)) {
                case 0 -> config.setEtherwarpAlignmentSound(SOUND_IDS[random.nextInt(SOUND_IDS.length)]);
                case 1 -> config.setWaypointIcon(ICONS[random.nextInt(ICONS.length)]);
                case 2 -> config.toggleChatCoordSenderBlacklist(SENDERS[random.nextInt(SENDERS.length)]);
                case 3 -> config.setCrystalHollowsDetectionEnabled(
                        random.nextBoolean() ? "goblin_queens_den" : "jungle_temple", random.nextBoolean());
                case 4 -> {
                    switch (random.nextInt(4)) {
                        case 0 -> config.setPreferredStyleId(STYLE_IDS[random.nextInt(STYLE_IDS.length)]);
                        case 1 -> config.putNamedStyle(STYLE_IDS[random.nextInt(STYLE_IDS.length)],
                                randomValidStyle(random));
                        case 2 -> config.setZoneStyle(ZONE_KEYS[random.nextInt(ZONE_KEYS.length)],
                                randomValidStyle(random));
                        default -> config.setCrystalHollowsStyle("goblin_queens_den", randomValidStyle(random));
                    }
                }
                default -> {
                    Method setter = SCALAR_SETTERS.get(random.nextInt(SCALAR_SETTERS.size()));
                    setter.invoke(config, randomArgument(setter.getParameterTypes()[0], random));
                }
            }
            return true;
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof IllegalArgumentException) return false;
            throw new AssertionError(failure.getCause());
        } catch (IllegalArgumentException rejected) {
            return false;
        } catch (IllegalAccessException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** A sparse style built from real property names with a mix of valid and invalid values. */
    public static WaypointStyle randomStyle(Random random) {
        List<String> names = new ArrayList<>(WaypointStyles.supportedProperties());
        names.sort(null);
        WaypointerConfig source = new WaypointerConfig();
        for (int i = random.nextInt(30); i > 0; i--) applyRandomScalar(source, random);
        WaypointStyle captured = WaypointStyles.capture(source);
        Map<String, String> values = new LinkedHashMap<>();
        int count = random.nextInt(6);
        for (int i = 0; i < count; i++) {
            String name = names.get(random.nextInt(names.size()));
            values.put(name, random.nextInt(8) == 0 ? "garbage" : captured.values().get(name));
        }
        return new WaypointStyle(values);
    }

    /** A sparse style whose values all parse (captured from a reachable config). */
    public static WaypointStyle randomValidStyle(Random random) {
        List<String> names = new ArrayList<>(WaypointStyles.supportedProperties());
        names.sort(null);
        WaypointerConfig source = new WaypointerConfig();
        for (int i = random.nextInt(30); i > 0; i--) applyRandomScalar(source, random);
        WaypointStyle captured = WaypointStyles.capture(source);
        Map<String, String> values = new LinkedHashMap<>();
        int count = random.nextInt(6);
        for (int i = 0; i < count; i++) {
            String name = names.get(random.nextInt(names.size()));
            values.put(name, captured.values().get(name));
        }
        return new WaypointStyle(values);
    }

    static void applyRandomScalar(WaypointerConfig config, Random random) {
        Method setter = SCALAR_SETTERS.get(random.nextInt(SCALAR_SETTERS.size()));
        try {
            setter.invoke(config, randomArgument(setter.getParameterTypes()[0], random));
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    /** Raw persisted state: every non-transient field, NaN-safe. */
    public static JsonObject json(WaypointerConfig config) {
        return RAW_GSON.toJsonTree(config).getAsJsonObject();
    }

    private static final Set<String> NOT_OBSERVED = Set.of("exportSnapshot", "waypointPainterDefaultPaint",
            "hashCode", "toString");

    /** Every value the rest of the mod can read: the result of each public no-argument getter. */
    public static Map<String, Object> observe(WaypointerConfig config) {
        Map<String, Object> out = new LinkedHashMap<>();
        Method[] methods = WaypointerConfig.class.getDeclaredMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName));
        for (Method method : methods) {
            if (!Modifier.isPublic(method.getModifiers()) || Modifier.isStatic(method.getModifiers())) continue;
            if (method.getParameterCount() != 0 || method.getReturnType() == void.class) continue;
            if (NOT_OBSERVED.contains(method.getName())) continue;
            try {
                Object value = method.invoke(config);
                if (value instanceof int[] ints) value = Arrays.toString(ints);
                if (value instanceof Double d && d == 0.0) value = 0.0; // -0.0 and 0.0 read the same
                out.put(method.getName(), value);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(method.getName(), failure);
            }
        }
        return out;
    }

    /** Every style property a renderer can read: the result of each {@link ResolvedStyle} getter. */
    public static Map<String, Object> observeStyle(ResolvedStyle style) {
        Map<String, Object> out = new LinkedHashMap<>();
        Method[] methods = ResolvedStyle.class.getMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName));
        for (Method method : methods) {
            if (Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 0) continue;
            if (NOT_OBSERVED.contains(method.getName())) continue;
            try {
                Object value = method.invoke(style);
                if (value instanceof Double d && d == 0.0) value = 0.0;
                out.put(method.getName(), value);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(method.getName(), failure);
            }
        }
        return out;
    }

    public static JsonElement without(JsonObject json, String... keys) {
        JsonObject copy = json.deepCopy();
        for (String key : keys) copy.remove(key);
        return copy;
    }
}
