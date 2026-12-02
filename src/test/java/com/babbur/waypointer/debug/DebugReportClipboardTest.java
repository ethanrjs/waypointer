package com.babbur.waypointer.debug;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.system.MemoryStack;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugReportClipboardTest {

    private static final Supplier<LocalDateTime> CLOCK = () -> LocalDateTime.of(2026, 12, 1, 15, 30, 12);

    @TempDir
    Path gameDir;

    @Test
    void smallReportIsCopiedVerbatimWithoutWritingAFile() throws Exception {
        List<String> copied = new ArrayList<>();
        String report = "== Troubleshooting Report ==\n  Version: 1.15.0\n";

        DebugReportClipboard.Result result = DebugReportClipboard.copy(report, copied::add, gameDir, CLOCK);

        assertEquals(DebugReportClipboard.Status.COPIED, result.status());
        assertEquals(List.of(report), copied);
        assertFalse(result.saved());
        assertNull(result.failure());
        assertFalse(Files.exists(gameDir.resolve(DebugReportClipboard.DIRECTORY_NAME)));
    }

    @Test
    void largeReportCopiesABoundedPrefixAndSavesTheFullReport() throws Exception {
        List<String> copied = new ArrayList<>();
        String report = report(400_000);

        DebugReportClipboard.Result result = DebugReportClipboard.copy(report, copied::add, gameDir, CLOCK);

        assertEquals(DebugReportClipboard.Status.COPIED_SHORTENED, result.status());
        assertEquals(1, copied.size());
        String clip = copied.getFirst();
        assertTrue(clip.getBytes(StandardCharsets.UTF_8).length <= DebugReportClipboard.MAX_CLIPBOARD_BYTES);
        assertTrue(clip.startsWith("== Report Shortened ==\n"));
        assertTrue(clip.contains("waypointer-reports/report-20261201-153012.txt in the Minecraft folder"));
        assertFalse(clip.contains(gameDir.toString()), "clipboard must not reveal the absolute game path");
        String body = clip.substring(clip.indexOf("\n\n") + 2);
        assertTrue(report.startsWith(body), "copied body is the start of the report");
        assertTrue(body.endsWith("\n"), "the copied body ends on a whole line");

        assertEquals("waypointer-reports/report-20261201-153012.txt", result.displayPath());
        assertEquals(report, Files.readString(result.savedFile(), StandardCharsets.UTF_8));
    }

    @Test
    void reportAtTheLimitIsNotShortenedButOneByteMoreIs() {
        String exact = "x".repeat(DebugReportClipboard.MAX_CLIPBOARD_BYTES);
        assertEquals(DebugReportClipboard.Status.COPIED,
                DebugReportClipboard.copy(exact, text -> { }, gameDir, CLOCK).status());
        assertEquals(DebugReportClipboard.Status.COPIED_SHORTENED,
                DebugReportClipboard.copy(exact + "y", text -> { }, gameDir, CLOCK).status());
    }

    @Test
    void multiByteTextIsMeasuredInUtf8BytesAndNeverSplitMidCharacter() {
        List<String> copied = new ArrayList<>();
        // 20k three-byte chars is under the char-count limit but over the UTF-8 byte limit.
        String report = "€".repeat(20_000) + "\n" + "😀".repeat(20_000);

        DebugReportClipboard.Result result = DebugReportClipboard.copy(report, copied::add, gameDir, CLOCK);

        assertEquals(DebugReportClipboard.Status.COPIED_SHORTENED, result.status());
        String clip = copied.getFirst();
        assertTrue(clip.getBytes(StandardCharsets.UTF_8).length <= DebugReportClipboard.MAX_CLIPBOARD_BYTES);
        assertFalse(Character.isHighSurrogate(clip.charAt(clip.length() - 1)));
        assertEquals(clip, DebugReportClipboard.clipboardSafe(clip));
    }

    @Test
    void singleHugeLineIsCutToTheBudget() {
        String clip = DebugReportClipboard.shorten("a".repeat(10_000) + "\nnext\n", "N\n", 100);
        assertEquals("N\n" + "a".repeat(98), clip);
        assertEquals("N\nok\n", DebugReportClipboard.shorten("ok\n" + "b".repeat(1_000) + "\n", "N\n", 100));
        assertEquals("NOTI",DebugReportClipboard.shorten("body\n", "NOTICE", 4));
    }

    @Test
    void loneSurrogatesAndNulsAreReplacedBeforeReachingTheClipboard() {
        assertEquals("a�b�c d😀", DebugReportClipboard.clipboardSafe("a\uD800b\uDC00c\0d😀"));
        String clean = "plain text 😀";
        assertSame(clean, DebugReportClipboard.clipboardSafe(clean));
        assertEquals("�", DebugReportClipboard.clipboardSafe("\uD800"));
    }

    @Test
    void utf8LengthMatchesTheJdkEncoder() {
        String text = "aé€😀\n";
        assertEquals(text.getBytes(StandardCharsets.UTF_8).length, DebugReportClipboard.utf8Length(text));
    }

    @Test
    void clipboardFailureIncludingErrorsIsReportedAndTheReportIsSaved() throws Exception {
        OutOfMemoryError stackOverflow = new OutOfMemoryError("Out of stack space.");

        DebugReportClipboard.Result result = DebugReportClipboard.copy("short report\n",
                text -> { throw stackOverflow; }, gameDir, CLOCK);

        assertEquals(DebugReportClipboard.Status.FAILED, result.status());
        assertSame(stackOverflow, result.failure());
        assertTrue(result.saved());
        assertEquals("short report\n", Files.readString(result.savedFile(), StandardCharsets.UTF_8));
    }

    @Test
    void unsavableReportStillCopiesAShortenedVersionAndSaysSo() throws Exception {
        Files.writeString(gameDir.resolve(DebugReportClipboard.DIRECTORY_NAME), "not a directory");
        List<String> copied = new ArrayList<>();

        DebugReportClipboard.Result result = DebugReportClipboard.copy(report(100_000), copied::add, gameDir, CLOCK);

        assertEquals(DebugReportClipboard.Status.COPIED_SHORTENED, result.status());
        assertFalse(result.saved());
        assertNull(result.displayPath());
        assertTrue(copied.getFirst().contains("The full report could not be saved"));
        assertNull(DebugReportClipboard.save("x", null, CLOCK));
    }

    @Test
    void sameSecondReportsGetDistinctFilesAndOldOnesArePruned() throws Exception {
        Path first = DebugReportClipboard.save("one", gameDir, CLOCK).file();
        Path second = DebugReportClipboard.save("two", gameDir, CLOCK).file();
        assertFalse(first.equals(second));
        assertEquals("report-20261201-153012-1.txt", second.getFileName().toString());

        for (int day = 1; day <= DebugReportClipboard.MAX_SAVED_REPORTS + 5; day++) {
            int d = day;
            assertNotNull(DebugReportClipboard.save("r", gameDir, () -> LocalDateTime.of(2027, 1, d, 0, 0)));
        }
        try (var files = Files.list(gameDir.resolve(DebugReportClipboard.DIRECTORY_NAME))) {
            assertEquals(DebugReportClipboard.MAX_SAVED_REPORTS, files.count());
        }
        assertFalse(Files.exists(first));
    }

    /**
     * Minecraft 26.3 copies through LWJGL's {@code SDL_SetClipboardText(CharSequence)}, which encodes
     * the text onto the default 64 KiB {@link MemoryStack}. Pins that the raw 1.15.0 behaviour fails
     * for large reports and that the shortened payload fits.
     */
    @Test
    void shortenedPayloadFitsOnTheLwjglStackThatRejectsTheRawReport() {
        MemoryStack stack;
        try {
            stack = MemoryStack.stackGet();
        } catch (Throwable unavailable) {
            Assumptions.abort("LWJGL natives unavailable: " + unavailable);
            return;
        }
        String raw = report(80_000);
        List<String> copied = new ArrayList<>();
        DebugReportClipboard.copy(raw, copied::add, gameDir, CLOCK);

        int pointer = stack.getPointer();
        try {
            assertThrows(OutOfMemoryError.class, () -> stack.nUTF8(raw, true));
        } finally {
            stack.setPointer(pointer);
        }
        try {
            stack.nUTF8(copied.getFirst(), true);
        } finally {
            stack.setPointer(pointer);
        }
    }

    private static String report(int approximateBytes) {
        StringBuilder report = new StringBuilder("== Troubleshooting Report ==\n");
        for (int i = 0; report.length() < approximateBytes; i++) {
            report.append("  Waypoint ").append(i).append(": x=").append(i * 3).append(" y=64 z=").append(-i).append('\n');
        }
        return report.toString();
    }
}
