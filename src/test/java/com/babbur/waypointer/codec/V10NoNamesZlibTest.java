package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A "no names" kind-1 code carries a Rice or a quotient coordinate body, whichever made the shorter
 * text on the sender's zlib, so the decoder must accept either (the issue #199 failure, for v10).
 */
class V10NoNamesZlibTest {

    @Test
    void acceptsEitherCoordinateBodyInEveryFrame() throws Exception {
        Random random = new Random(1012);
        for (int round = 0; round < 60; round++) {
            WaypointGroup route = route(random, 2 + random.nextInt(80));
            int[][] points = V10BareRouteCodec.coordinatesOf(route);
            for (byte[] semantic : List.of(
                    V10CompactRouteCodec.encodeNoNamesSemantic(route, body(V10BareRouteCodec.encodeRiceSemantic(points))),
                    V10CompactRouteCodec.encodeNoNamesSemantic(route, body(V10BareEntropyCodec.encodeQuotient(points))))) {
                for (V10Transport.Outbound frame : frames(semantic)) {
                    WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.MAGIC + frame.transport()).getFirst();
                    assertEquals(route.waypoints().stream().map(Waypoint::flags).toList(),
                            decoded.waypoints().stream().map(Waypoint::flags).toList());
                    assertEquals(Arrays.deepToString(points),
                            Arrays.deepToString(V10BareRouteCodec.coordinatesOf(decoded)), "round " + round);
                    assertEquals(route.zoneId(), decoded.zoneId());
                    assertEquals(route.loadMode(), decoded.loadMode());
                    assertEquals(route.defaultRadius(), decoded.defaultRadius());
                    assertEquals(route.get(1).preciseX(), decoded.get(1).preciseX());
                }
            }
        }
    }

    @Test
    void theEncoderStillPicksTheShortestText() throws Exception {
        WaypointGroup route = route(new Random(7), 40);
        String code = V10CompactRouteCodec.encode(route, WaypointCodec.Options.NO_NAMES);
        V10Transport.CheckedFrame frame = V10Transport.probe(code);
        assertEquals(V10CompactRouteCodec.SUBTYPE_NO_NAMES, frame.semantic()[1] & 1);
        assertEquals(Arrays.deepToString(V10BareRouteCodec.coordinatesOf(route)),
                Arrays.deepToString(V10BareRouteCodec.coordinatesOf(V10CompactRouteCodec.decode(frame))));
    }

    @Test
    void stillRejectsWhatNoEncoderWrites() throws Exception {
        WaypointGroup route = route(new Random(3), 30);
        int[][] points = V10BareRouteCodec.coordinatesOf(route);
        byte[] rice = V10CompactRouteCodec.encodeNoNamesSemantic(route, body(V10BareRouteCodec.encodeRiceSemantic(points)));
        byte[] quotient = V10CompactRouteCodec.encodeNoNamesSemantic(route, body(V10BareEntropyCodec.encodeQuotient(points)));
        for (byte[] semantic : List.of(rice, quotient)) {
            assertThrows(IOException.class, () -> decodeDirect(Arrays.copyOf(semantic, semantic.length + 1)),
                    "trailing byte");
            byte[] control = semantic.clone();
            control[1] ^= 1 << 2;
            assertThrows(IOException.class, () -> decodeDirect(control), "flag stream bit");
        }

        // Coordinate bodies the bare-route encoder never writes.
        byte[] padded = body(V10BareRouteCodec.encodeRiceSemantic(points));
        padded = Arrays.copyOf(padded, padded.length + 1);
        byte[] paddedRice = V10CompactRouteCodec.encodeNoNamesSemantic(route, padded);
        assertThrows(IOException.class, () -> decodeDirect(paddedRice));
        WaypointGroup origin = plain(2);
        ByteArrayOutputStream k29 = V10BareRouteCodec.semanticPrefix(new int[2][3]);
        V10BareRouteCodec.RiceBitWriter bits = new V10BareRouteCodec.RiceBitWriter();
        bits.writeBits(3, 2);
        bits.writeBits(7, 3);
        bits.writeBits(1, 5);
        bits.writeBits(7, 3);
        bits.writeBits(29, 5);
        bits.writeBits(7, 3);
        bits.writeBits(31, 5);
        bits.writeBits(7, 3);
        bits.writeBits(31, 5);
        k29.writeBytes(bits.finish());
        byte[] quotientK29 = V10CompactRouteCodec.encodeNoNamesSemantic(origin, body(k29.toByteArray()));
        assertThrows(IOException.class, () -> decodeDirect(quotientK29));

        // Flag palette not in first-use order: same waypoints, different bytes.
        WaypointGroup flagged = plain(6);
        for (int i : new int[]{1, 4}) flagged.set(i, flagged.get(i).withFlags(Waypoint.FLAG_SUBWAYPOINT));
        byte[] good = encodeRice(flagged);
        decodeDirect(good);
        int end = good.length;
        assertEquals(encodeRice(plain(6)).length + 4, end, Arrays.toString(good));
        assertEquals(List.of(2, 0, Waypoint.FLAG_SUBWAYPOINT, 0x48),
                List.of((int) good[end - 4], (int) good[end - 3], (int) good[end - 2], good[end - 1] & 0xFF),
                Arrays.toString(good));
        byte[] reordered = good.clone();
        reordered[end - 3] = (byte) Waypoint.FLAG_SUBWAYPOINT;
        reordered[end - 2] = 0;
        reordered[end - 1] = (byte) 0xB4;
        assertThrows(IOException.class, () -> decodeDirect(reordered));

        // A precise-position record that only restates the block centre.
        byte[] plain = encodeRice(plain(6));
        byte[] explicitDefault = Arrays.copyOf(plain, plain.length + 5);
        explicitDefault[plain.length] = 1;
        assertThrows(IOException.class, () -> decodeDirect(explicitDefault));
    }

    private static WaypointGroup plain(int size) {
        WaypointGroup route = WaypointGroup.create("", "mining_3");
        route.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        for (int i = 0; i < size; i++) route.add(size == 2 ? Waypoint.at(0, 0, 0) : Waypoint.at(i * 3, 70, -i));
        return route;
    }

    private static byte[] encodeRice(WaypointGroup route) throws IOException {
        return V10CompactRouteCodec.encodeNoNamesSemantic(route,
                body(V10BareRouteCodec.encodeRiceSemantic(V10BareRouteCodec.coordinatesOf(route))));
    }

    private static void decodeDirect(byte[] semantic) throws IOException {
        V10CompactRouteCodec.decode(new V10Transport.CheckedFrame(V10Transport.MODE_DIRECT, semantic));
    }

    private static List<V10Transport.Outbound> frames(byte[] semantic) throws IOException {
        List<V10Transport.Outbound> frames = new ArrayList<>();
        frames.add(V10Transport.direct(semantic));
        frames.add(V10Transport.deflated(semantic, Deflater.DEFAULT_STRATEGY));
        frames.add(V10Transport.deflated(semantic, Deflater.FILTERED));
        frames.add(V10Transport.deflated(semantic, Deflater.HUFFMAN_ONLY));
        return frames;
    }

    private static byte[] body(byte[] kind2) {
        return Arrays.copyOfRange(kind2, 1, kind2.length);
    }

    private static WaypointGroup route(Random random, int size) {
        WaypointGroup route = WaypointGroup.create("", random.nextBoolean() ? "mining_3" : "dwarven_mines");
        route.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        route.setLoadMode(random.nextBoolean() ? WaypointGroup.LoadMode.STATIC : WaypointGroup.LoadMode.SEQUENCE);
        if (random.nextBoolean()) route.setDefaultRadius(1.5);
        int x = random.nextInt(400) - 200;
        int y = 60 + random.nextInt(80);
        int z = random.nextInt(400) - 200;
        int spread = 1 + random.nextInt(random.nextBoolean() ? 6 : 60);
        for (int i = 0; i < size; i++) {
            x += random.nextInt(2 * spread + 1) - spread;
            y += random.nextInt(5) - 2;
            z += random.nextInt(2 * spread + 1) - spread;
            Waypoint point = Waypoint.at(x, y, z);
            if (i % 5 == 1) point = point.withFlags(Waypoint.FLAG_SUBWAYPOINT);
            if (i == 1) point = point.withPreciseSixteenths(point.preciseX() + 3, point.preciseY(), point.preciseZ() - 2);
            route.add(point);
        }
        return route;
    }
}
