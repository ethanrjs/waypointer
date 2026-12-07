package com.babbur.waypointer.codec;

import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.routejson.RouteJson;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.SafeText;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.data.DungeonRoomCatalogEntry;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.zip.Deflater;

public final class V11Codec {

    static final int WIRE_VERSION = 11;
    static final int KIND_JSON = 0;
    static final int KIND_COMPACT = 1;
    static final int MAX_ROUTES = ShareLimits.MAX_ROUTES;
    static final int MAX_TOTAL_WAYPOINTS = ShareLimits.MAX_TOTAL_WAYPOINTS;
    /** The V11 payload is the storage JSON of each route. */
    private static final RouteJson ROUTE_JSON = new RouteJson(WaypointStyles::normalizeKeepingUnknown);

    public record Decoded(List<WaypointGroup> groups, String label, RouteLibraryMetadata metadata) {
        public Decoded {
            groups = List.copyOf(groups);
            label = label == null ? "" : label;
            metadata = metadata == null ? RouteLibraryMetadata.empty() : metadata;
        }
    }

    private V11Codec() {}

    public static boolean isPayload(String text) {
        return probe(text) != null;
    }

    private static V10Transport.CheckedFrame probe(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (!trimmed.startsWith(WaypointCodec.MAGIC)) return null;
        String transport = trimmed.substring(WaypointCodec.MAGIC.length());
        if (!V10Transport.looksLikeWireVersion(transport, WIRE_VERSION)) return null;
        try {
            V10Transport.CheckedFrame frame = V10Transport.probe(transport, WIRE_VERSION);
            return frame.contentKind() == KIND_JSON || frame.contentKind() == KIND_COMPACT ? frame : null;
        } catch (IOException | IllegalArgumentException notV11) {
            return null;
        }
    }

    public static Decoded decode(String text) {
        V10Transport.CheckedFrame frame = probe(text);
        if (frame == null) throw new IllegalArgumentException("not a v11 share");
        return decode(frame);
    }

    /** The decoded share when {@code text} is a V11 frame, null when it is not one. */
    static Decoded decodeIfPayload(String text) {
        return decodeIfPayload(text, MAX_TOTAL_WAYPOINTS);
    }

    /**
     * As {@link #decodeIfPayload(String)}, but a compact share claiming more than
     * {@code previewWaypoints} waypoints is not unpacked: {@link SharePreviewLimitException}.
     */
    static Decoded decodeIfPayload(String text, int previewWaypoints) {
        V10Transport.CheckedFrame frame = probe(text);
        return frame == null ? null : decode(frame, previewWaypoints);
    }

    /** Decodes a frame that verified as V11; a body that does not decode is a damaged share. */
    static Decoded decode(V10Transport.CheckedFrame frame) {
        return decode(frame, MAX_TOTAL_WAYPOINTS);
    }

    private static Decoded decode(V10Transport.CheckedFrame frame, int previewWaypoints) {
        try {
            return withSafeNames(switch (frame.contentKind()) {
                case KIND_JSON -> decodeJsonBody(frame.semantic());
                case KIND_COMPACT -> V11CompactCodec.decode(frame.semantic(), previewWaypoints);
                default -> throw new IOException("unsupported v11 share kind " + frame.contentKind());
            });
        } catch (SharePreviewLimitException notUnpacked) {
            // The label is shown as it would be after a full decode.
            throw new SharePreviewLimitException(
                    SafeText.line(WaypointCodec.Options.sanitizeLabel(notUnpacked.label())));
        } catch (IOException | RuntimeException failure) {
            throw new DamagedShareException("invalid v11 share: " + failure.getMessage(), failure);
        }
    }

    /**
     * Anyone can paste a share, so names lose formatting codes, control and bidi characters the
     * way the V9/V10 decoders and third-party importers already refuse or strip them.
     */
    private static Decoded withSafeNames(Decoded decoded) {
        for (WaypointGroup group : decoded.groups()) withSafeNames(group);
        return new Decoded(decoded.groups(), SafeText.line(decoded.label()), decoded.metadata());
    }

    private static WaypointGroup withSafeNames(WaypointGroup group) {
        String name = SafeText.line(group.name());
        if (!name.equals(group.name())) group.setName(name);
        for (int i = 0; i < group.size(); i++) {
            Waypoint waypoint = group.get(i);
            String safe = SafeText.line(waypoint.name());
            if (!safe.equals(waypoint.name())) group.set(i, waypoint.withName(safe));
        }
        return group;
    }

    public static String encodeBest(List<WaypointGroup> groups, WaypointCodec.Options options,
                                    RouteLibraryMetadata metadata) {
        WaypointCodec.Options safe = options == null ? WaypointCodec.Options.FULL_FIDELITY : options;
        RouteLibraryMetadata library = metadata == null ? RouteLibraryMetadata.empty() : metadata;
        List<WaypointGroup> carried = new ArrayList<>(groups.size());
        for (WaypointGroup group : groups) carried.add(shareCopy(group));
        library.applyTo(carried);
        List<WaypointGroup> projected = projectCopies(carried, safe);
        String label = WaypointCodec.Options.sanitizeLabel(safe.label);
        List<RouteLibraryMetadata.FolderDefinition> folders = library.folders();

        String best = encodeV11(projected, label, folders);
        if (safe.hasAllExportFieldsOff() && folders.isEmpty()) {
            try {
                String v10 = RouteLibraryCodec.encode(groups, safe, library);
                if (v10.length() < best.length()
                        && v10RoundTrips(v10, fingerprint(projected, label, folders))) {
                    best = v10;
                }
            } catch (RuntimeException unsupported) {
                // Not a V10 bare selection: the V11 code stands.
            }
        }
        return best;
    }

    public static String encodeBestDungeon(Collection<WaypointGroup> routes) {
        return encodeV11(project(List.copyOf(routes), WaypointCodec.Options.FULL_FIDELITY), "", List.of());
    }

    /**
     * The compact body when it decodes back to exactly these routes, otherwise the JSON body,
     * which must round-trip too: a share that imports as something else is refused.
     */
    static String encodeV11(List<WaypointGroup> groups, String label,
                            List<RouteLibraryMetadata.FolderDefinition> folders) {
        validate(groups);
        // Importers refuse a longer route, so a share that carried one could never be opened.
        for (WaypointGroup group : groups) {
            if (group.size() > ShareLimits.MAX_WAYPOINTS_PER_ROUTE) {
                throw new IllegalArgumentException("route \"" + group.name()
                        + "\" has too many waypoints to share (" + group.size()
                        + " > " + ShareLimits.MAX_WAYPOINTS_PER_ROUTE + ")");
            }
        }
        new RouteLibraryMetadata(List.of(), folders).validateForGroups(groups);
        JsonObject root = toJson(groups, label, folders);
        String expected = fingerprint(root.deepCopy());
        try {
            // Decoded exactly as a recipient will (canonical re-encode included): a body that
            // passes here is one every client accepts.
            byte[] compact = V11CompactCodec.encodeRoot(root.deepCopy());
            if (compact.length <= V10Transport.MAX_SEMANTIC_BYTES
                    && expected.equals(fingerprint(V11CompactCodec.decode(compact)))) {
                return WaypointCodec.MAGIC + V10Transport.direct(compact).transport();
            }
        } catch (IOException | RuntimeException compactUnavailable) {
            // Something the compact grammar does not model: the JSON body carries it.
        }
        byte[] json = jsonBody(root);
        if (json.length > V10Transport.MAX_SEMANTIC_BYTES) {
            throw new IllegalArgumentException("routes are too large to share as one code ("
                    + json.length + " > " + V10Transport.MAX_SEMANTIC_BYTES + " bytes)");
        }
        try {
            if (!expected.equals(fingerprint(decodeJsonBody(json)))) {
                throw new IllegalArgumentException("these routes cannot be shared exactly");
            }
        } catch (IOException unreadable) {
            throw new IllegalArgumentException("these routes cannot be shared exactly", unreadable);
        }
        return WaypointCodec.MAGIC + frame(json);
    }

    private static boolean v10RoundTrips(String v10, String expected) {
        try {
            WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(v10);
            return expected.equals(fingerprint(decoded.groups(), decoded.label(),
                    decoded.metadata().folders()));
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    static String frame(byte[] semantic) {
        try {
            V10Transport.Outbound best = V10Transport.direct(semantic);
            for (int strategy : new int[]{Deflater.DEFAULT_STRATEGY, Deflater.FILTERED}) {
                try {
                    V10Transport.Outbound deflated = V10Transport.deflated(semantic, strategy);
                    if (deflated.compareTo(best) < 0) best = deflated;
                } catch (V10ProfileLimitException oversizedCandidate) {
                    // Deflating made it longer than a frame may be; the direct frame stands.
                }
            }
            return best.transport();
        } catch (IOException failure) {
            throw new IllegalStateException("v11 framing failed", failure);
        }
    }

    static byte[] encodeJsonBody(List<WaypointGroup> groups, String label,
                                 List<RouteLibraryMetadata.FolderDefinition> folders) {
        return jsonBody(toJson(groups, label, folders));
    }

    private static byte[] jsonBody(JsonObject root) {
        byte[] json = root.toString().getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[json.length + 1];
        body[0] = (byte) (WIRE_VERSION | KIND_JSON << 4);
        System.arraycopy(json, 0, body, 1, json.length);
        return body;
    }

    static Decoded decodeJsonBody(byte[] semantic) throws IOException {
        try {
            String json = new String(semantic, 1, semantic.length - 1, StandardCharsets.UTF_8);
            return fromJson(BoundedJson.parse(json).getAsJsonObject());
        } catch (RuntimeException invalid) {
            throw new IOException("invalid v11 routes: " + invalid.getMessage(), invalid);
        }
    }

    static Decoded fromJson(JsonObject root) {
        List<WaypointGroup> groups = new ArrayList<>();
        for (JsonElement route : root.getAsJsonArray("routes")) {
            groups.add(ROUTE_JSON.routeFromShareJson(route.getAsJsonObject()));
        }
        validate(groups);
        List<RouteLibraryMetadata.FolderDefinition> folders = new ArrayList<>();
        if (root.has("folders")) {
            for (JsonElement element : root.getAsJsonArray("folders")) {
                JsonObject folder = element.getAsJsonObject();
                List<Integer> members = new ArrayList<>();
                for (JsonElement member : folder.getAsJsonArray("routes")) members.add(member.getAsInt());
                folders.add(new RouteLibraryMetadata.FolderDefinition(folder.get("name").getAsString(),
                        folder.get("color").getAsInt(), folder.has("collapsed")
                        && folder.get("collapsed").getAsBoolean(), members));
            }
        }
        String label = root.has("label") ? WaypointCodec.Options.sanitizeLabel(root.get("label").getAsString()) : "";
        RouteLibraryMetadata metadata = new RouteLibraryMetadata(List.of(), folders);
        metadata.validateForGroups(groups);
        return new Decoded(groups, label, metadata);
    }

    static JsonObject toJson(List<WaypointGroup> groups, String label,
                             List<RouteLibraryMetadata.FolderDefinition> folders) {
        JsonObject root = new JsonObject();
        if (label != null && !label.isEmpty()) root.addProperty("label", label);
        JsonArray routes = new JsonArray();
        for (WaypointGroup group : groups) routes.add(ROUTE_JSON.routeToShareJson(group));
        root.add("routes", routes);
        if (folders != null && !folders.isEmpty()) {
            JsonArray encoded = new JsonArray();
            for (RouteLibraryMetadata.FolderDefinition folder : folders) {
                JsonObject object = new JsonObject();
                object.addProperty("name", folder.name());
                object.addProperty("color", folder.color());
                if (folder.collapsed()) object.addProperty("collapsed", true);
                JsonArray members = new JsonArray();
                folder.memberOrdinals().forEach(members::add);
                object.add("routes", members);
                encoded.add(object);
            }
            root.add("folders", encoded);
        }
        return root;
    }

    static String fingerprint(List<WaypointGroup> groups, String label,
                              List<RouteLibraryMetadata.FolderDefinition> folders) {
        return fingerprint(toJson(groups, label, folders));
    }

    /** The share as compared for round trips: {@code paintEnabled} only matters with a paint. Mutates {@code root}. */
    static String fingerprint(JsonObject root) {
        for (JsonElement route : root.getAsJsonArray("routes")) {
            JsonObject object = route.getAsJsonObject();
            if (!object.has("paint")) object.remove("paintEnabled");
        }
        return root.toString();
    }

    static String fingerprint(Decoded decoded) {
        return fingerprint(decoded.groups(), decoded.label(), decoded.metadata().folders());
    }

    private static void validate(List<WaypointGroup> groups) {
        if (groups == null || groups.isEmpty()) throw new IllegalArgumentException("nothing to share");
        if (groups.size() > MAX_ROUTES) throw new IllegalArgumentException("too many routes to share");
        long total = 0;
        for (WaypointGroup group : groups) total += group.size();
        if (total > MAX_TOTAL_WAYPOINTS) throw new IllegalArgumentException("too many waypoints to share");
    }

    /** {@code original} as a share carries it, in a route with an ID of its own. */
    public static WaypointGroup shareCopy(WaypointGroup original) {
        // Encoding cleans names the same way decoding does, so our own shares round-trip exactly.
        return withSafeNames(ROUTE_JSON.routeFromShareJson(ROUTE_JSON.routeToShareJson(original)));
    }

    static List<WaypointGroup> project(List<WaypointGroup> groups, WaypointCodec.Options options) {
        List<WaypointGroup> copies = new ArrayList<>(groups.size());
        for (WaypointGroup source : groups) copies.add(shareCopy(source));
        return projectCopies(copies, options);
    }

    /** {@link #project} for routes that are already {@linkplain #shareCopy share copies}. */
    private static List<WaypointGroup> projectCopies(List<WaypointGroup> copies, WaypointCodec.Options options) {
        List<WaypointGroup> out = new ArrayList<>(copies.size());
        for (WaypointGroup copy : copies) {
            JsonObject route = ROUTE_JSON.routeToShareJson(copy);
            boolean dungeon = copy.routeKind() == WaypointGroup.RouteKind.DUNGEON;
            if (dungeon) {
                route.addProperty("zone", DungeonRoomCatalogEntry.normalizeId(copy.zoneId()));
            } else if (!options.includeZone) {
                route.addProperty("zone", Zone.UNKNOWN.id());
                route.remove("grottoLayout");
            }
            if (options.hasAllExportFieldsOff()) route.addProperty("name", "");
            if (!options.includeGroupMeta) {
                route.addProperty("loadMode", WaypointGroup.LoadMode.SEQUENCE.name());
                route.addProperty("skipAheadEnabled", true);
                route.addProperty("defaultRadius", Waypoint.DEFAULT_REACH_RADIUS);
                route.remove("icon");
                route.remove("stylePresetId");
                route.remove("styleOverride");
            }
            if (!options.includeColors || !options.includeGroupMeta) {
                route.addProperty("gradientMode", WaypointGroup.GradientMode.MANUAL.name());
                route.addProperty("staticColor", WaypointCodec.DEFAULT_STATIC_COLOR);
                route.addProperty("gradientStartColor", WaypointCodec.DEFAULT_GRADIENT_START_COLOR);
                route.addProperty("gradientEndColor", WaypointCodec.DEFAULT_GRADIENT_END_COLOR);
                route.remove("paint");
                route.addProperty("paintEnabled", false);
            }
            if (!options.includeColors) route.remove("manualColors");
            JsonArray waypoints = route.getAsJsonArray("waypoints");
            for (int i = 0; i < waypoints.size(); i++) {
                JsonObject w = waypoints.get(i).getAsJsonObject();
                Waypoint original = copy.get(i);
                int flags = GeneralBody.exportedWaypointFlags(original, options);
                if (flags == 0) w.remove("flags");
                else w.addProperty("flags", flags);
                if (!options.includeNames) w.remove("name");
                if (!options.includeColors) {
                    w.addProperty("color", Waypoint.DEFAULT_COLOR);
                    w.remove("styleOverride");
                }
                if (!options.includeRadii) w.remove("radius");
                if (!GeneralBody.shouldExportPrecisePosition(original, options)) {
                    w.remove("preciseX");
                    w.remove("preciseY");
                    w.remove("preciseZ");
                }
            }
            out.add(ROUTE_JSON.routeFromShareJson(route));
        }
        return out;
    }
}
