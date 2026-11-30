package com.babbur.waypointer.catalog;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** Recent community route failures for the debug report (/wp debug). Never holds route contents. */
public final class CatalogFailures {

    public record Recent(long atMillis, int count, String action, String subject, String detail) {}

    private static final int MAX_RECENT = 12;
    private static final int MAX_DETAIL = 900;
    private static final Deque<Entry> RECENT = new ArrayDeque<>();

    private static final class Entry {
        long atMillis;
        int count = 1;
        String action;
        String subject;
        String detail;
        WeakReference<Throwable> cause;
    }

    /** Describes the code a failure was about, attached to it so that one entry has both. */
    private static final class PayloadDetails extends RuntimeException {
        PayloadDetails(String message) {
            super(message, null, false, false);
        }
    }

    private CatalogFailures() {}

    /**
     * Records a failure. The same failure reported again, first by the request and then by the
     * screen that made it, updates its entry; a repeat of the newest one only counts up.
     */
    public static void record(String action, String subject, Throwable failure) {
        Throwable cause = unwrap(failure);
        if (cause == null || cause instanceof CancellationException) return;
        String what = clean(subject == null ? "(none)" : subject, 120);
        String detail = describe(cause);
        synchronized (RECENT) {
            for (Entry entry : RECENT) {
                if (entry.cause.get() != cause) continue;
                entry.action = action;
                entry.subject = what;
                entry.detail = detail;
                return;
            }
            Entry newest = RECENT.peekFirst();
            if (newest != null && newest.action.equals(action) && newest.subject.equals(what)
                    && newest.detail.equals(detail)) {
                newest.count++;
                newest.atMillis = System.currentTimeMillis();
                newest.cause = new WeakReference<>(cause);
                return;
            }
            Entry entry = new Entry();
            entry.atMillis = System.currentTimeMillis();
            entry.action = action;
            entry.subject = what;
            entry.detail = detail;
            entry.cause = new WeakReference<>(cause);
            RECENT.addFirst(entry);
            while (RECENT.size() > MAX_RECENT) RECENT.removeLast();
        }
    }

    /** Adds what the failed route's code looks like, without the code itself. */
    static void attachPayload(RuntimeException failure, CatalogRouteDetails details) {
        String payload = details.payload() == null ? "" : details.payload();
        CatalogRouteSummary summary = details.summary();
        failure.addSuppressed(new PayloadDetails("route v" + (summary == null ? "?" : summary.version())
                + ", codec v" + (summary == null ? "?" : summary.codecVersion())
                + ", code " + payload.length() + " chars, sha256 " + shortHash(payload)));
    }

    /** The newest failures first. */
    public static List<Recent> recent() {
        synchronized (RECENT) {
            return RECENT.stream().map(entry -> new Recent(entry.atMillis, entry.count,
                    entry.action, entry.subject, entry.detail)).toList();
        }
    }

    public static void clearRecent() {
        synchronized (RECENT) {
            RECENT.clear();
        }
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static String describe(Throwable failure) {
        StringBuilder out = new StringBuilder();
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 5; depth++, cause = cause.getCause()) {
            if (depth > 0) out.append(" <- ");
            out.append(cause.getClass().getSimpleName());
            if (cause instanceof CatalogApiException api) {
                out.append(" (HTTP ").append(api.status()).append(", ").append(api.code()).append(')');
            }
            if (cause.getMessage() != null) out.append(": ").append(cause.getMessage());
            for (Throwable extra : cause.getSuppressed()) {
                if (extra instanceof PayloadDetails) out.append(" [").append(extra.getMessage()).append(']');
            }
        }
        for (StackTraceElement frame : failure.getStackTrace()) {
            if (!frame.getClassName().startsWith("com.babbur.waypointer")) continue;
            out.append(" at ").append(frame.getFileName()).append(':').append(frame.getLineNumber());
            break;
        }
        return clean(out.toString(), MAX_DETAIL);
    }

    private static String clean(String value, int limit) {
        String flat = value.replaceAll("\\p{Cntrl}", " ").strip();
        return flat.length() <= limit ? flat : flat.substring(0, limit) + "...";
    }

    private static String shortHash(String payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(payload.getBytes(StandardCharsets.UTF_8)), 0, 6);
        } catch (NoSuchAlgorithmException unavailable) {
            return "unavailable";
        }
    }
}
