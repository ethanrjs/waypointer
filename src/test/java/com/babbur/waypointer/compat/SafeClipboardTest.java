package com.babbur.waypointer.compat;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafeClipboardTest {

    @Test
    void validCodesOfAnySizeReachTheSinkUnaltered() {
        String code = "WP:" + "AbCd0123-_".repeat(30_000);
        List<String> written = new ArrayList<>();

        assertTrue(SafeClipboard.set(code, written::add));

        assertEquals(1, written.size());
        assertSame(code, written.getFirst());
    }

    @Test
    void anyThrowableFromTheSinkBecomesFalse() {
        assertFalse(SafeClipboard.set("x", text -> { throw new OutOfMemoryError("Out of stack space."); }));
        assertFalse(SafeClipboard.set("x", text -> { throw new IllegalStateException("no clipboard"); }));
        assertFalse(SafeClipboard.set("x", text -> { throw new java.io.IOException("locked"); }));
    }

    @Test
    void writePropagatesFailuresForCallersThatReportThem() {
        OutOfMemoryError failure = new OutOfMemoryError("Out of stack space.");
        assertSame(failure, assertThrows(OutOfMemoryError.class,
                () -> SafeClipboard.write("x", text -> { throw failure; })));
    }

    @Test
    void withoutARunningGameTheRealPathFailsCleanly() {
        assertFalse(SafeClipboard.set("WP:code"));
    }

    @Test
    void nulAndLoneSurrogatesAreReplacedAndNullBecomesEmpty() throws Exception {
        List<String> written = new ArrayList<>();
        SafeClipboard.write("a\0b\uD800c\uDC00d😀", written::add);
        SafeClipboard.write(null, written::add);

        assertEquals(List.of("a b�c�d😀", ""), written);
        assertEquals("�", SafeClipboard.sanitize("\uD83D"));
    }

    @Test
    void vanillaSafeLimitIsMeasuredInUtf8Bytes() {
        assertTrue(SafeClipboard.fitsVanillaClipboard("x".repeat(SafeClipboard.VANILLA_SAFE_BYTES)));
        assertFalse(SafeClipboard.fitsVanillaClipboard("x".repeat(SafeClipboard.VANILLA_SAFE_BYTES + 1)));
        assertFalse(SafeClipboard.fitsVanillaClipboard("€".repeat(SafeClipboard.VANILLA_SAFE_BYTES / 3 + 1)));
        assertTrue(SafeClipboard.fitsVanillaClipboard(null));

        String mixed = "aé€😀\n";
        assertEquals(mixed.getBytes(StandardCharsets.UTF_8).length, SafeClipboard.utf8Length(mixed));
    }
}
