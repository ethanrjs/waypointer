package com.babbur.waypointer.codec;

import com.babbur.waypointer.config.V10ConfigBodyCodec;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointerConfigCodec;
import com.babbur.waypointer.core.WaypointGroup;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

public final class UniversalShareCodec {

    public enum Type { WAYPOINTS, CONFIG, DUNGEON, CATALOG }

    public sealed interface Decoded permits Waypoints, Configuration, DungeonRoutes, CatalogReference {
        Type type();
    }

    public record CatalogReference(String routeId) implements Decoded {
        public CatalogReference {
            if (!V10CatalogReferenceCodec.isValidRouteId(routeId)) {
                throw new IllegalArgumentException("invalid catalog route id");
            }
        }

        @Override
        public Type type() {
            return Type.CATALOG;
        }

        public String shareUrl() {
            return CatalogShareLink.forRouteId(routeId);
        }
    }

    public record Waypoints(WaypointImporter.ImportResult result) implements Decoded {
        @Override
        public Type type() {
            return Type.WAYPOINTS;
        }
    }

    public record Configuration(WaypointerConfig config) implements Decoded {
        @Override
        public Type type() {
            return Type.CONFIG;
        }
    }

    public record DungeonRoutes(DungeonRouteImporter.Result result) implements Decoded {
        @Override
        public Type type() {
            return Type.DUNGEON;
        }
    }

    private static volatile BooleanSupplier bracketFreeShares = () -> false;

    private UniversalShareCodec() {}

    public static String encodeWaypoints(List<WaypointGroup> groups,
                                         WaypointCodec.Options options) {
        EmptyShareException.requireWaypoints(groups);
        return shared(V11Codec.encodeBest(groups, options, RouteLibraryMetadata.empty()));
    }

    public static String encodeWaypoints(
            List<WaypointGroup> groups,
            WaypointCodec.Options options,
            RouteLibraryMetadata metadata) {
        EmptyShareException.requireWaypoints(groups);
        return shared(V11Codec.encodeBest(groups, options, metadata));
    }

    public static String encodeConfig(WaypointerConfig config) {
        try {
            return shared(V10ConfigCodec.encode(config));
        } catch (IOException failure) {
            throw new IllegalStateException("v10 config encode failed", failure);
        }
    }

    public static String encodeDungeon(Collection<WaypointGroup> routes) {
        EmptyShareException.requireWaypoints(routes);
        return shared(V11Codec.encodeBestDungeon(routes));
    }

    public static String encodeCatalogReference(String routeId) {
        try {
            return shared(WaypointCodec.MAGIC + V10CatalogReferenceCodec.encode(routeId));
        } catch (IOException failure) {
            throw new IllegalStateException("v10 catalog reference encode failed", failure);
        }
    }

    /**
     * Decides whether shared codes use the bracket-free spelling. Off unless the player opts in:
     * clients older than 1.14 and the website cannot read that spelling yet. Import always reads both.
     */
    public static void shareWithoutAngleBracketsWhen(BooleanSupplier setting) {
        bracketFreeShares = setting == null ? () -> false : setting;
    }

    static String shared(String code) {
        return bracketFreeShares.getAsBoolean() ? withoutAngleBrackets(code) : code;
    }

    /**
     * Re-spells a verified V10/V11 share so it has no {@code <} or {@code >} (YouTube rejects them).
     * Anything else, and codes that already have no angle bracket, come back unchanged.
     */
    public static String withoutAngleBrackets(String code) {
        if (code == null || !code.startsWith(WaypointCodec.MAGIC)) return code;
        String transport = code.substring(WaypointCodec.MAGIC.length());
        if (!V10Transport.hasAngleBracket(transport)) return code;
        int version = V10Transport.looksLikeWireVersion(transport, V11Codec.WIRE_VERSION)
                ? V11Codec.WIRE_VERSION : V9Wire.V10;
        try {
            V10Transport.probe(transport, version);
            return WaypointCodec.MAGIC + V10Transport.bracketFree(transport);
        } catch (IOException | IllegalArgumentException notAFrame) {
            return code;
        }
    }

    public static Decoded decode(String payload) {
        return decode(payload, null);
    }

    /**
     * Decodes any share. {@code defaultImportedRouteName} names routes from formats that carry no
     * name of their own; null keeps the importer's default.
     */
    public static Decoded decode(String payload, String defaultImportedRouteName) {
        return decode(payload, defaultImportedRouteName, ShareLimits.MAX_TOTAL_WAYPOINTS);
    }

    /**
     * Decodes a share nobody has asked to import yet, such as a code seen in chat. A compact share
     * claiming more than {@code maxWaypoints} waypoints is not unpacked: a short code can stand for
     * tens of thousands, and the caller gets {@link SharePreviewLimitException} with its label.
     */
    public static Decoded decodeForPreview(String payload, int maxWaypoints) {
        return decode(payload, null, maxWaypoints);
    }

    private static Decoded decode(String payload, String defaultImportedRouteName, int previewWaypoints) {
        if (payload == null) throw new IllegalArgumentException("null payload");
        WaypointImporter.enforceTextPayloadLimit(payload);
        String normalized = WaypointImporter.stripMarkdownCodeFence(payload);
        Optional<String> linkedRoute = CatalogShareLink.routeIdFromLink(normalized);
        if (linkedRoute.isPresent()) {
            return new CatalogReference(linkedRoute.get());
        }
        if (normalized.startsWith(WaypointerConfigCodec.MAGIC)) {
            return new Configuration(WaypointerConfigCodec.decode(normalized));
        }
        V11Codec.Decoded decoded = V11Codec.decodeIfPayload(normalized, previewWaypoints);
        if (decoded != null) {
            boolean allRooms = decoded.groups().stream()
                    .allMatch(group -> group.routeKind() == WaypointGroup.RouteKind.DUNGEON);
            if (allRooms) {
                return new DungeonRoutes(new DungeonRouteImporter.Result(decoded.groups(),
                        decoded.groups().stream().mapToInt(WaypointGroup::size).sum(), List.of(), 0,
                        DungeonRouteImporter.Format.WAYPOINTER));
            }
            return new Waypoints(WaypointImporter.importV11(decoded));
        }
        V10Transport.CheckedFrame committedV10 = probeV10(normalized);
        if (committedV10 != null) {
            return decodeCommittedV10(normalized, committedV10);
        }
        if (DungeonRoomShareCodec.isPayload(normalized)
                || DungeonRouteImporter.isOdinRoomPack(normalized)) {
            return new DungeonRoutes(DungeonRouteImporter.parse(normalized));
        }

        try {
            return new Waypoints(defaultImportedRouteName == null
                    ? WaypointImporter.importAny(normalized)
                    : WaypointImporter.importAny(normalized, defaultImportedRouteName));
        } catch (IllegalArgumentException waypointFailure) {
            try {
                return new DungeonRoutes(DungeonRouteImporter.parse(normalized));
            } catch (IllegalArgumentException dungeonFailure) {
                waypointFailure.addSuppressed(dungeonFailure);
                throw waypointFailure;
            }
        }
    }

    private static V10Transport.CheckedFrame probeV10(String normalized) {
        if (!normalized.startsWith(WaypointCodec.MAGIC)) return null;
        String transport = normalized.substring(WaypointCodec.MAGIC.length());
        if (!V10Transport.looksLikeV10(transport)) return null;
        try {
            return V10Transport.probe(transport);
        } catch (IOException | IllegalArgumentException uncommitted) {
            // Not a verifiable V10 frame: the other formats get a go.
            return null;
        }
    }

    private static Decoded decodeCommittedV10(String normalized,
                                              V10Transport.CheckedFrame frame) {
        try {
            if (frame.contentKind() == V10BareRoutePackCodec.CONTENT_KIND
                    && V10CatalogReferenceCodec.isReferenceSemantic(frame.semantic())) {
                return new CatalogReference(V10CatalogReferenceCodec.decode(frame));
            }
            return switch (frame.contentKind()) {
                case V10ConfigBodyCodec.CONTENT_KIND ->
                        new Configuration(V10ConfigCodec.decode(frame));
                case V10DungeonBodyCodec.CONTENT_KIND -> {
                    V10DungeonBodyCodec.Decoded decoded = V10DungeonCodec.decode(frame);
                    yield new DungeonRoutes(new DungeonRouteImporter.Result(
                            decoded.routes(), decoded.waypointCount(), List.of(), 0,
                            DungeonRouteImporter.Format.WAYPOINTER));
                }
                case V10GeneralRouteCodec.CONTENT_KIND,
                     V10CompactRouteCodec.CONTENT_KIND,
                     V10BareRouteCodec.CONTENT_KIND,
                     V10SparseRouteCodec.CONTENT_KIND,
                     V10BareRoutePackCodec.CONTENT_KIND,
                     V10GeneralRouteCodec.LABELED_CONTENT_KIND ->
                        new Waypoints(WaypointImporter.importAny(normalized));
                default -> throw new IllegalArgumentException(
                        "unsupported committed v10 share kind " + frame.contentKind());
            };
        } catch (EmptyShareException empty) {
            throw empty;
        } catch (IOException | IllegalArgumentException failure) {
            throw new DamagedShareException("share decode failed: committed v10 kind "
                    + frame.contentKind() + "=" + failure.getMessage(), failure);
        }
    }

}
