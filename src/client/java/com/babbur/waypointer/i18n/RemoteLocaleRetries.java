package com.babbur.waypointer.i18n;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * When to try a locale's download or reload again. Each failure in a row doubles the wait, up to
 * an hour, so a file that keeps failing is not fetched every minute for the whole session.
 */
final class RemoteLocaleRetries {
    static final long BASE_DELAY_NANOS = TimeUnit.SECONDS.toNanos(60);
    static final long MAX_DELAY_NANOS = TimeUnit.HOURS.toNanos(1);

    private record Entry(int failures, long retryAtNanos) {
    }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

    /** Records one more failure and returns when the next attempt may start. */
    long schedule(String locale, long nowNanos) {
        Entry next = entries.compute(locale, (key, previous) -> {
            int failures = previous == null ? 1 : previous.failures() + 1;
            return new Entry(failures, nowNanos + delayAfter(failures));
        });
        return next.retryAtNanos();
    }

    static long delayAfter(int failures) {
        int doublings = Math.min(Math.max(failures - 1, 0), 30);
        return Math.min(BASE_DELAY_NANOS << doublings, MAX_DELAY_NANOS);
    }

    void clear(String locale) {
        entries.remove(locale);
    }

    boolean waiting(String locale, long nowNanos) {
        return remainingNanos(locale, nowNanos) > 0;
    }

    long remainingNanos(String locale, long nowNanos) {
        Entry entry = entries.get(locale);
        return entry == null ? 0 : Math.max(0, entry.retryAtNanos() - nowNanos);
    }

    boolean scheduled(String locale) {
        return entries.containsKey(locale);
    }
}
