package com.babbur.waypointer.compat;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the real LWJGL encoding used by the 26.3 clipboard path. The SDL native call itself is
 * replaced, since it needs an initialized SDL video subsystem.
 */
class ClipboardCompatTest {

    @Test
    void largeTextIsHeapEncodedAsNulTerminatedUtf8ThatTheStackOverloadCannotHold() {
        assumeLwjgl();
        StringBuilder builder = new StringBuilder();
        for (int i = 0; builder.length() < 200_000; i++) builder.append("WP:").append(i).append('€');
        String text = builder.toString();
        assertTrue(text.getBytes(StandardCharsets.UTF_8).length > 64 * 1024);

        MemoryStack stack = MemoryStack.stackGet();
        int pointer = stack.getPointer();
        try {
            assertThrows(OutOfMemoryError.class, () -> stack.nUTF8(text, true),
                    "vanilla's CharSequence overload encodes on this stack");
        } finally {
            stack.setPointer(pointer);
        }

        List<String> received = new ArrayList<>();
        ClipboardCompat.setClipboard(text, buffer -> {
            assertEquals(0, buffer.get(buffer.limit() - 1), "must be NUL-terminated");
            received.add(MemoryUtil.memUTF8(buffer, buffer.remaining() - 1));
            return true;
        });

        assertEquals(List.of(text), received);
        assertEquals(pointer, stack.getPointer());
    }

    @Test
    void nativeFailureThrowsSoTheCallerReportsIt() {
        assumeLwjgl();
        ByteBuffer[] seen = new ByteBuffer[1];
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ClipboardCompat.setClipboard("WP:code", buffer -> {
                    seen[0] = buffer;
                    return false;
                }));
        assertTrue(failure.getMessage().startsWith("SDL_SetClipboardText failed"));
        assertTrue(seen[0] != null);
    }

    @Test
    void emptyTextIsANoOpLikeVanilla() {
        ClipboardCompat.setClipboard("", buffer -> {
            throw new AssertionError("native setter must not run for empty text");
        });
    }

    private static void assumeLwjgl() {
        try {
            MemoryStack.stackGet();
        } catch (Throwable unavailable) {
            Assumptions.abort("LWJGL natives unavailable: " + unavailable);
        }
    }
}
