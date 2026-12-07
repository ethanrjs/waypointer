package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Compact V11 bodies that claim more than they carry: anyone can put one in chat. */
class V11CompactLimitsTest {

    @Test
    void aRouteClaimingBillionsOfWaypointsIsRefusedBeforeTheyAreRead() throws IOException {
        JsonObject share = twoRoutes(List.of());
        assertEquals(2, V11CompactCodec.decode(V11CompactCodec.encodeShare(share)).groups().size());

        // The first route's single waypoint plus this count wraps a 32-bit total negative.
        int[] counts = {0};
        byte[] body = V11CompactCodec.encodeForged(share, (context, value) ->
                context == V11CompactCodec.C_WAYPOINT_COUNT && ++counts[0] == 2 ? Integer.MAX_VALUE : value);

        assertEquals(2, counts[0]);
        assertThrows(IOException.class, () -> V11CompactCodec.decode(body));
        String code = WaypointCodec.MAGIC + V10Transport.direct(body).transport();
        assertTrue(V11Codec.isPayload(code), "the frame itself is sound");
        assertThrows(IllegalArgumentException.class, () -> UniversalShareCodec.decode(code));
    }

    @Test
    void countsWrittenAsOneLessAreRefusedAtTheirLargestValue() throws IOException {
        List<RouteLibraryMetadata.FolderDefinition> folders = List.of(
                new RouteLibraryMetadata.FolderDefinition("Folder", 0x2468AC, false, List.of(0)));
        assertEquals(1, V11CompactCodec.decode(V11CompactCodec.encodeShare(twoRoutes(folders)))
                .metadata().folders().size());

        int[] oneLessCounts = {V11CompactCodec.C_ROUTE_COUNT, V11CompactCodec.C_RADIUS,
                V11CompactCodec.C_FOLDER_COUNT, V11CompactCodec.C_FOLDER_MEMBERS};
        for (int forgedContext : oneLessCounts) {
            boolean[] forged = {false};
            byte[] body = V11CompactCodec.encodeForged(twoRoutes(folders), (context, value) -> {
                if (context != forgedContext) return value;
                forged[0] = true;
                return Integer.MAX_VALUE;
            });

            assertTrue(forged[0], "context " + forgedContext);
            assertThrows(IOException.class, () -> V11CompactCodec.decode(body), "context " + forgedContext);
        }
    }

    @Test
    void oneStyleSharedByManyWaypointsDecodesForEachOfThem() throws IOException {
        WaypointStyle style = wideStyle(8);
        JsonObject share = V11Codec.toJson(List.of(styledRoute(style, 500)), "", List.of());
        String expected = V11Codec.fingerprint(share.deepCopy());

        V11Codec.Decoded decoded = V11CompactCodec.decode(V11CompactCodec.encodeRoot(share));

        assertEquals(expected, V11Codec.fingerprint(decoded));
        WaypointGroup route = decoded.groups().getFirst();
        for (int i = 0; i < route.size(); i++) assertEquals(style, route.get(i).styleOverride());
    }

    @Test
    void aStyleRepeatedPastTheValueBudgetIsRefused() throws IOException {
        int keys = 60;
        int valuesPerWaypoint = keys + 1;
        int most = V11CompactCodec.MAX_STYLE_VALUES / valuesPerWaypoint;
        WaypointStyle style = wideStyle(keys);

        JsonObject fits = V11Codec.toJson(List.of(styledRoute(style, most)), "", List.of());
        assertEquals(most, V11CompactCodec.decode(V11CompactCodec.encodeShare(fits)).groups().getFirst().size());

        JsonObject tooMany = V11Codec.toJson(List.of(styledRoute(style, most + 1)), "", List.of());
        assertThrows(IOException.class, () -> V11CompactCodec.encodeShare(tooMany));
        // The same share as a sender who skips the encoder's own check would write it.
        byte[] body = V11CompactCodec.encodeForged(tooMany, (context, value) -> value);
        assertThrows(IOException.class, () -> V11CompactCodec.decode(body));
    }

    @Test
    void aPreviewStopsAtItsWaypointLimitAndKeepsTheLabel() {
        WaypointCodec.Options labeled = WaypointCodec.Options.FULL_FIDELITY.toBuilder().label("Pack").build();
        String code = UniversalShareCodec.encodeWaypoints(
                List.of(styledRoute(WaypointStyle.EMPTY, 200), styledRoute(WaypointStyle.EMPTY, 200)), labeled);

        assertEquals(UniversalShareCodec.Type.WAYPOINTS, UniversalShareCodec.decodeForPreview(code, 400).type());
        SharePreviewLimitException stopped = assertThrows(SharePreviewLimitException.class,
                () -> UniversalShareCodec.decodeForPreview(code, 399));
        assertEquals("Pack", stopped.label());
        assertEquals(UniversalShareCodec.Type.WAYPOINTS, UniversalShareCodec.decode(code).type(),
                "an import has no such limit");
    }

    private static JsonObject twoRoutes(List<RouteLibraryMetadata.FolderDefinition> folders) {
        WaypointGroup first = WaypointGroup.create("First", "hub");
        first.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        first.setDefaultRadius(4.5);
        first.add(Waypoint.at(1, 64, 1));
        WaypointGroup second = WaypointGroup.create("Second", "hub");
        second.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        return V11Codec.toJson(List.of(first, second), "", folders);
    }

    private static WaypointStyle wideStyle(int keys) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < keys; i++) values.put("custom" + i, "v");
        return new WaypointStyle(values);
    }

    private static WaypointGroup styledRoute(WaypointStyle style, int waypoints) {
        WaypointGroup route = WaypointGroup.create("Styled", "hub");
        route.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        for (int i = 0; i < waypoints; i++) {
            route.add(Waypoint.at(i, 64, 0).withStyleOverride(style));
        }
        return route;
    }
}
