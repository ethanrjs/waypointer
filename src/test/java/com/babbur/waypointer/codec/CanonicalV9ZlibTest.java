package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Catalog routes must install whatever zlib the uploader or the player has (issue #199). */
class CanonicalV9ZlibTest {

    @Test
    void acceptsTheSameBodyCompressedDifferently() throws Exception {
        for (List<WaypointGroup> groups : List.of(List.of(route("Solo", 40)),
                List.of(route("A", 30), route("B", 12)))) {
            String code = WaypointCodec.encodeCatalog(groups);
            for (int strategy : new int[]{Deflater.DEFAULT_STRATEGY, Deflater.HUFFMAN_ONLY}) {
                String other = recompress(code, Deflater.BEST_SPEED, strategy);
                if (strategy == Deflater.HUFFMAN_ONLY) assertNotEquals(code, other);
                assertSameRoutes(groups, WaypointCodec.decodeCanonicalV9(other));
            }
        }
    }

    @Test
    void acceptsPackingChoicesAnotherZlibWouldHaveMade() {
        List<WaypointGroup> groups = List.of(route("A", 30), route("B", 12));
        for (WaypointCodec.PackingMode mode : WaypointCodec.PackingMode.values()) {
            String code = WaypointCodec.encode(groups, WaypointCodec.Options.FULL_FIDELITY, mode);
            if (mode == WaypointCodec.PackingMode.AUTO) continue; // AUTO writes a V10 or V11 share
            assertSameRoutes(groups, WaypointCodec.decodeCanonicalV9(code));
        }
    }

    @Test
    void stillRejectsBodiesTheCatalogEncoderNeverWrites() {
        String anonymous = WaypointCodec.encode(List.of(route("A", 30)),
                WaypointCodec.Options.BARE_COORDINATES, WaypointCodec.PackingMode.FORCE_VECTOR);
        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.decodeCanonicalV9(anonymous));
        String code = WaypointCodec.encodeCatalog(List.of(route("A", 30)));
        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.decodeCanonicalV9(code + " "));
        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.decodeCanonicalV9(code + "A"));
    }

    private static void assertSameRoutes(List<WaypointGroup> expected, WaypointCodec.Decoded actual) {
        assertEquals(WaypointCodec.encodeCatalog(expected), WaypointCodec.encodeCatalog(actual.groups()));
    }

    private static WaypointGroup route(String name, int size) {
        WaypointGroup group = WaypointGroup.create(name, "hub");
        for (int i = 0; i < size; i++) {
            group.add(Waypoint.at(i * 37 % 211 - 90, 60 + i * 13 % 40, i * 53 % 307 - 150)
                    .withName(i % 3 == 0 ? "Stop " + i : ""));
        }
        return group;
    }

    private static String recompress(String code, int level, int strategy) throws Exception {
        byte[] compressed = AsciiStreamCodec.decode(HypixelEmoteEscape.unescapeLegacy(
                code.substring(WaypointCodec.MAGIC.length())));
        Inflater inflater = new Inflater(true);
        inflater.setInput(compressed);
        inflater.setDictionary(V9CodecDictionary.BYTES);
        byte[] raw = drain(buffer -> inflater.inflate(buffer), inflater::finished);
        inflater.end();
        Deflater deflater = new Deflater(level, true);
        deflater.setStrategy(strategy);
        deflater.setDictionary(V9CodecDictionary.BYTES);
        deflater.setInput(raw);
        deflater.finish();
        byte[] other = drain(buffer -> deflater.deflate(buffer), deflater::finished);
        deflater.end();
        return WaypointCodec.MAGIC + HypixelEmoteEscape.escapeLegacy(AsciiStreamCodec.encode(other));
    }

    private interface Step { int into(byte[] buffer) throws Exception; }

    private static byte[] drain(Step step, java.util.function.BooleanSupplier done) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        while (!done.getAsBoolean()) out.write(buffer, 0, step.into(buffer));
        return out.toByteArray();
    }
}
