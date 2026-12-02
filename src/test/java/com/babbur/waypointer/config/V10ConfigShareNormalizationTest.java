package com.babbur.waypointer.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Saved settings are read without the setters' clamping, so a settings code could carry values a
 * receiver normalises; such codes were refused by every client, the sender's included.
 */
class V10ConfigShareNormalizationTest {

    @Test
    void sharesSettingsSavedOutsideTheSettersRanges() throws Exception {
        WaypointerConfig saved = WaypointerConfig.fromJson("""
                {"tracerOpacity":2.55,"beaconOpacity":-1,"hideWaypointsNearRadius":1e9,
                 "labelMaxDistance":1e9,"chatCoordSenderBlacklist":[" Foo ","Foo","Bar"]}
                """);
        byte[] body = V10ConfigBodyCodec.encode(saved);
        WaypointerConfig received = V10ConfigBodyCodec.decode(body);

        assertEquals(1.0, received.tracerOpacity());
        assertEquals(100_000.0, received.labelMaxDistance());
        assertEquals(100.0, received.hideWaypointsNearRadius());
        assertEquals(List.of("Foo", "Bar"), received.chatCoordSenderBlacklist());
        assertTrue(acceptedByStrictReceivers(body), "1.15.0 receivers compare field by field");
    }

    @Test
    void acceptsCodesThatCarryValuesTheReceiverNormalises() throws Exception {
        WaypointerConfig saved = WaypointerConfig.fromJson("""
                {"tracerOpacity":2.55,"chatCoordSenderBlacklist":[" Foo ","foo"]}
                """);
        byte[] unnormalised = wire(saved);
        assertTrue(!acceptedByStrictReceivers(unnormalised));
        WaypointerConfig received = V10ConfigBodyCodec.decode(unnormalised);
        assertEquals(1.0, received.tracerOpacity());
        assertEquals(List.of("Foo"), received.chatCoordSenderBlacklist());
    }

    @Test
    void everySavedValueSharesToACodeEveryVersionAccepts() throws Exception {
        List<String> refused = new ArrayList<>();
        for (Field field : WaypointerConfig.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            for (Object value : edgeValues(field.getType())) {
                WaypointerConfig config = WaypointerConfig.configCodeBaseline();
                field.set(config, value instanceof List<?> list ? new ArrayList<>(list) : value);
                byte[] body;
                try {
                    body = V10ConfigBodyCodec.encode(config);
                } catch (IllegalArgumentException | IllegalStateException | IOException unshareable) {
                    continue;
                }
                try {
                    V10ConfigBodyCodec.decode(body);
                    if (!acceptedByStrictReceivers(body)) refused.add(field.getName() + "=" + value + " (1.15.0)");
                } catch (IOException | RuntimeException failure) {
                    refused.add(field.getName() + "=" + value + ": " + failure.getMessage());
                }
            }
        }
        assertEquals(List.of(), refused);
    }

    @Test
    void stillRejectsMalformedBodies() throws Exception {
        WaypointerConfig config = WaypointerConfig.configCodeBaseline();
        config.setShowTracer(!config.showTracer());
        byte[] body = V10ConfigBodyCodec.encode(config);
        int value = body[body.length - 1];
        int token = 0;
        for (int i = 1, shift = 0; i < body.length - 1; i++, shift += 7) token |= (body[i] & 0x7F) << shift;
        int tag = token >>> 2;
        assertArrayEquals(body, bytes(tag << 2, value));

        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(bytes(tag << 2, 2)), "boolean 2");
        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(bytes(tag << 2, value, 0)), "zero token");
        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(
                bytes(tag << 2, value, 1, 0, 0, 0)), "repeated tag");
        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(
                bytes((tag << 2) | 3, 1, value)), "explicit length for a one-byte value");
        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(
                bytes(tag << 2, value, 0x80 | 4, 0, 0)), "non-minimal varint");
        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(
                Arrays.copyOf(body, body.length - 1)), "truncated");
    }

    private static byte[] bytes(int token, int... rest) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(V10ConfigBodyCodec.SEMANTIC_HEADER);
        int t = token;
        do {
            int next = t & 0x7F;
            t >>>= 7;
            out.write(t == 0 ? next : next | 0x80);
        } while (t != 0);
        for (int b : rest) out.write(b);
        return out.toByteArray();
    }

    private static List<Object> edgeValues(Class<?> type) {
        if (type == int.class) {
            return List.of(-5, -1, 0, 1, 7, 300, 100_000, Integer.MAX_VALUE, Integer.MIN_VALUE, 0xFF123456);
        }
        if (type == double.class) {
            return List.of(-1.0, -0.0, 0.0, 0.001, 2.55, 7.3, 1e9, Double.NaN, Double.POSITIVE_INFINITY);
        }
        if (type == List.class) {
            return List.of(List.of(" Foo "), List.of("a", "A"), List.of(""), List.of("x".repeat(30)));
        }
        if (type == String.class) return List.of("", " ", "minecraft:block.note_block.pling");
        return List.of();
    }

    /** The 1.15.0 decoder's rule: the fields must be exactly what it would write for its result. */
    private static boolean acceptedByStrictReceivers(byte[] body) throws Exception {
        return Arrays.equals(body, wire(V10ConfigBodyCodec.decode(body)));
    }

    private static byte[] wire(WaypointerConfig config) throws Exception {
        Method fields = V10ConfigBodyCodec.class.getDeclaredMethod("encodeWireFields", WaypointerConfig.class);
        fields.setAccessible(true);
        Method write = V10ConfigBodyCodec.class.getDeclaredMethod("writeBody", List.class);
        write.setAccessible(true);
        try {
            return (byte[]) write.invoke(null, fields.invoke(null, config));
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception cause) throw cause;
            throw failure;
        }
    }
}
