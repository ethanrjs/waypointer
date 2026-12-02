package com.babbur.waypointer.debug;

import com.babbur.waypointer.compat.SafeClipboard;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Copies a troubleshooting report in a form that is practical to paste and send.
 *
 * <p>Reports over {@link #MAX_CLIPBOARD_BYTES} are written in full to {@link #DIRECTORY_NAME} in the
 * game directory and only a shortened copy goes to the clipboard: a report that size is sent as a
 * file anyway, and the cap keeps it under the limit of vanilla 26.3's stack-encoded clipboard call
 * should the text ever reach it. The caller supplies the writer ({@link SafeClipboard#write}).
 */
public final class DebugReportClipboard {

    /** UTF-8 bytes, excluding the terminator. */
    public static final int MAX_CLIPBOARD_BYTES = SafeClipboard.VANILLA_SAFE_BYTES;
    public static final String DIRECTORY_NAME = "waypointer-reports";
    static final int MAX_SAVED_REPORTS = 20;
    private static final String FILE_PREFIX = "report-";
    private static final String FILE_SUFFIX = ".txt";
    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

    @FunctionalInterface
    public interface ClipboardWriter {
        void write(String text) throws Exception;
    }

    public enum Status { COPIED, COPIED_SHORTENED, FAILED }

    /**
     * @param savedFile    absolute path of the saved full report, or {@code null} when none was saved
     * @param displayPath  {@code savedFile} relative to the game directory, safe to show and to paste
     */
    public record Result(Status status, Path savedFile, String displayPath, Throwable failure) {
        public boolean saved() {
            return savedFile != null;
        }
    }

    private DebugReportClipboard() {
    }

    public static Result copy(String report, ClipboardWriter clipboard) {
        Path gameDir = FabricLoader.getInstance().getGameDir();
        return copy(report, clipboard, gameDir, LocalDateTime::now);
    }

    static Result copy(String report, ClipboardWriter clipboard, Path gameDir,
                       Supplier<LocalDateTime> clock) {
        String full = Objects.requireNonNullElse(report, "");
        Saved saved = null;
        Status success;
        try {
            String payload = clipboardSafe(full);
            int bytes = utf8Length(payload);
            if (bytes <= MAX_CLIPBOARD_BYTES) {
                success = Status.COPIED;
            } else {
                saved = save(full, gameDir, clock);
                payload = shorten(payload, shortenedNotice(bytes, saved), MAX_CLIPBOARD_BYTES);
                success = Status.COPIED_SHORTENED;
            }
            clipboard.write(payload);
        } catch (Throwable t) {
            if (saved == null) saved = save(full, gameDir, clock);
            return result(Status.FAILED, saved, t);
        }
        return result(success, saved, null);
    }

    private static Result result(Status status, Saved saved, Throwable failure) {
        return new Result(status, saved == null ? null : saved.file(),
                saved == null ? null : saved.displayPath(), failure);
    }

    static String clipboardSafe(String text) {
        return SafeClipboard.sanitize(text);
    }

    static int utf8Length(CharSequence text) {
        return SafeClipboard.utf8Length(text);
    }

    /**
     * Keeps whole lines from the start of {@code report} after {@code notice}, within {@code maxBytes};
     * only a first line that alone exceeds the budget is cut (at a code point boundary).
     */
    static String shorten(String report, String notice, int maxBytes) {
        StringBuilder out = new StringBuilder(Math.min(report.length(), maxBytes) + notice.length());
        out.append(notice);
        int budget = maxBytes - utf8Length(notice);
        if (budget <= 0) return truncateToBytes(notice, maxBytes);
        int lineStart = 0;
        while (lineStart < report.length()) {
            int newline = report.indexOf('\n', lineStart);
            int lineEnd = newline < 0 ? report.length() : newline + 1;
            String line = report.substring(lineStart, lineEnd);
            int lineBytes = utf8Length(line);
            if (lineBytes > budget) {
                if (lineStart == 0) out.append(truncateToBytes(line, budget));
                break;
            }
            out.append(line);
            budget -= lineBytes;
            lineStart = lineEnd;
        }
        return out.toString();
    }

    private static String truncateToBytes(String text, int maxBytes) {
        int bytes = 0;
        int end = 0;
        while (end < text.length()) {
            int cp = text.codePointAt(end);
            int size = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes + size > maxBytes) break;
            bytes += size;
            end += Character.charCount(cp);
        }
        return text.substring(0, end);
    }

    static String shortenedNotice(int totalBytes, Saved saved) {
        String where = saved == null
                ? "The full report could not be saved; send latest.log from the logs folder as well."
                : "The full report was saved as " + saved.displayPath()
                        + " in the Minecraft folder. Please attach that file.";
        return "== Report Shortened ==\n"
                + "  This report is " + totalBytes + " bytes, more than the "
                + MAX_CLIPBOARD_BYTES + "-byte clipboard limit, so only the beginning was copied.\n"
                + "  " + where + "\n\n";
    }

    record Saved(Path file, String displayPath) {
    }

    static Saved save(String report, Path gameDir, Supplier<LocalDateTime> clock) {
        if (gameDir == null) return null;
        try {
            Path dir = gameDir.resolve(DIRECTORY_NAME);
            Files.createDirectories(dir);
            String stamp = FILE_TIME.format(clock.get());
            for (int attempt = 0; attempt < 100; attempt++) {
                String name = FILE_PREFIX + stamp + (attempt == 0 ? "" : "-" + attempt) + FILE_SUFFIX;
                Path file = dir.resolve(name);
                try {
                    Files.writeString(file, report, StandardCharsets.UTF_8,
                            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                } catch (FileAlreadyExistsException taken) {
                    continue;
                }
                pruneOldReports(dir, file);
                return new Saved(file.toAbsolutePath(), DIRECTORY_NAME + "/" + name);
            }
        } catch (Throwable ignored) {
            // The caller reports that nothing was saved.
        }
        return null;
    }

    private static void pruneOldReports(Path dir, Path keep) {
        List<Path> reports = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, FILE_PREFIX + "*" + FILE_SUFFIX)) {
            for (Path path : stream) reports.add(path);
        } catch (IOException | RuntimeException ignored) {
            return;
        }
        if (reports.size() <= MAX_SAVED_REPORTS) return;
        reports.sort(Comparator.comparing((Path path) -> path.getFileName().toString()).reversed());
        for (Path old : reports.subList(MAX_SAVED_REPORTS, reports.size())) {
            if (old.equals(keep)) continue;
            try {
                Files.deleteIfExists(old);
            } catch (IOException | RuntimeException ignored) {
                // Best effort; an extra old report is harmless.
            }
        }
    }
}
