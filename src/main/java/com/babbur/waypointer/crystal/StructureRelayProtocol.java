package com.babbur.waypointer.crystal;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class StructureRelayProtocol {
    public static final String SOURCE = "relay";
    public static final int MAX_MESSAGE = 16_384;
    public static final long MAX_AGE = 1_000_000_000_000L;
    private static final Pattern SERVER = Pattern.compile(CrystalHollowsSidebar.SERVER_ID_PATTERN);

    private StructureRelayProtocol() {}

    public static String connectionTiming(int day, long dayTicks, int closingInSeconds) {
        StringBuilder query = new StringBuilder("&protocol=2");
        timing(day, dayTicks, closingInSeconds).entrySet().forEach(entry ->
                query.append('&').append(entry.getKey()).append('=').append(entry.getValue().getAsLong()));
        return query.toString();
    }

    public static String sync(long age, int day, long dayTicks, int closingInSeconds) {
        JsonObject json = timing(day, dayTicks, closingInSeconds);
        json.addProperty("type", "sync");
        json.addProperty("age", age);
        return json.toString();
    }

    private static JsonObject timing(int day, long dayTicks, int closingInSeconds) {
        JsonObject json = new JsonObject();
        if (day >= 0 && day <= 1_000_000_000) json.addProperty("day", day);
        if (dayTicks >= 0 && dayTicks <= MAX_AGE) json.addProperty("dayTicks", dayTicks);
        if (closingInSeconds >= 0 && closingInSeconds <= 3599) {
            json.addProperty("closingInSeconds", closingInSeconds);
        }
        return json;
    }

    public record Update(boolean snapshot, List<StructureSighting> sightings) {}

    public static boolean validServer(String server) {
        return server != null && SERVER.matcher(server).matches();
    }

    public static boolean shareable(CrystalHollowsStructure structure) {
        return structure != null && switch (structure) {
            case CRYSTAL_NUCLEUS, WISHING_TARGET, CORLEONE, KEY_GUARDIAN -> false;
            default -> true;
        };
    }

    public static boolean local(StructureSighting sighting) {
        return shareable(sighting.structure()) && CrystalHollowsGeometry.insideHollows(
                sighting.x(), sighting.y(), sighting.z()) && switch (sighting.confidence()) {
            case ENTITY, NPC_CHAT, COMPASS -> true;
            default -> false;
        };
    }

    public static String encode(StructureSighting sighting, long age) {
        if (!local(sighting)) throw new IllegalArgumentException("Only local observations can be shared");
        JsonObject json = new JsonObject();
        json.addProperty("type", "sighting");
        json.addProperty("structure", sighting.structure().id());
        json.addProperty("x", sighting.x());
        json.addProperty("y", sighting.y());
        json.addProperty("z", sighting.z());
        json.addProperty("age", age);
        String evidence = switch (sighting.confidence()) {
            case ENTITY -> "entity";
            case COMPASS -> "compass";
            case NPC_CHAT -> "npc";
            default -> null;
        };
        if (evidence != null) json.addProperty("evidence", evidence);
        return json.toString();
    }

    public static List<StructureSighting> decode(String message, long age, long now) {
        Update update = decodeUpdate(message, age, now);
        return update == null ? List.of() : update.sightings();
    }

    public static Update decodeUpdate(String message, long age, long now) {
        if (message == null || message.length() > MAX_MESSAGE || age < 0 || age > MAX_AGE) return null;
        try {
            JsonObject json = JsonParser.parseString(message).getAsJsonObject();
            String type = json.get("type").getAsString();
            List<StructureSighting> result = new ArrayList<>();
            if (type.equals("snapshot")) {
                var sightings = json.getAsJsonArray("sightings");
                if (sightings.size() > 128) return null;
                for (var value : sightings) result.add(decodeSighting(value.getAsJsonObject(), age, now));
            } else if (type.equals("sighting")) {
                result.add(decodeSighting(json, age, now));
            } else return null;
            return new Update(type.equals("snapshot"), List.copyOf(result));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static StructureSighting decodeSighting(JsonObject json, long age, long now) {
        String id = json.get("structure").getAsString();
        CrystalHollowsStructure structure = null;
        for (var candidate : CrystalHollowsStructure.values()) {
            if (candidate.id().equals(id)) structure = candidate;
        }
        if (!shareable(structure)) throw new IllegalArgumentException();
        int x = Math.toIntExact(integer(json, "x"));
        int y = Math.toIntExact(integer(json, "y"));
        int z = Math.toIntExact(integer(json, "z"));
        long observedAge = integer(json, "age");
        long at = integer(json, "at");
        long observedAt = json.has("observedAt") ? integer(json, "observedAt") : at;
        if (!CrystalHollowsGeometry.insideHollows(x, y, z)
                || observedAge < 0 || observedAge > MAX_AGE
                || at < now - 1_800_000 || at > now + 60_000
                || observedAt < 0 || observedAt > at || observedAt > now + 60_000
                || Math.abs(observedAge + Math.max(0, now - at) / 50 - age) > 1_200) {
            throw new IllegalArgumentException();
        }
        SightingConfidence evidence = null;
        if (json.has("evidence")) {
            var value = json.getAsJsonPrimitive("evidence");
            if (!value.isString()) throw new IllegalArgumentException();
            evidence = switch (value.getAsString()) {
                case "entity" -> SightingConfidence.ENTITY;
                case "compass" -> SightingConfidence.COMPASS;
                case "npc" -> SightingConfidence.NPC_CHAT;
                default -> throw new IllegalArgumentException();
            };
        }
        String source = SOURCE;
        if (json.has("reporter")) {
            var reporter = json.getAsJsonPrimitive("reporter");
            if (!reporter.isString() || !reporter.getAsString().matches(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
                throw new IllegalArgumentException();
            }
            source += ":" + reporter.getAsString();
        }
        return new StructureSighting(structure, x, y, z, SightingConfidence.SHARED_REMOTE,
                source, observedAt, List.of(), "", evidence);
    }

    private static long integer(JsonObject json, String key) {
        var value = json.getAsJsonPrimitive(key);
        if (!value.isNumber()) throw new IllegalArgumentException();
        return value.getAsBigDecimal().longValueExact();
    }
}
