package com.babbur.waypointer.i18n;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** What {@link RemoteLocales} knows about each locale's file: loaded, downloading, waiting, refused. */
final class RemoteLocaleState {
    final ConcurrentHashMap<String, byte[]> overlays = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, CompletableFuture<byte[]>> inFlight = new ConcurrentHashMap<>();
    final Set<String> cacheChecked = ConcurrentHashMap.newKeySet();
    /** Locales whose pinned file this build's manifest rejects: fetching it again cannot help. */
    final Set<String> rejected = ConcurrentHashMap.newKeySet();
    final RemoteLocaleRetries retries = new RemoteLocaleRetries();
    final RemoteLocaleReloadState reloads = new RemoteLocaleReloadState();

    enum DownloadCompletion {
        STALE,
        FAILED,
        STORED
    }

    record ReloadCompletion(boolean applied, boolean retryScheduled) {
    }

    /** Settles {@code operation}; a completion for an operation that is no longer current is ignored. */
    DownloadCompletion finishDownload(String locale, CompletableFuture<byte[]> operation,
                                      byte[] bytes, Throwable failure, long nowNanos) {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(operation, "operation");
        if (inFlight.get(locale) != operation) return DownloadCompletion.STALE;
        try {
            if (failure != null) {
                retries.schedule(locale, nowNanos);
                return DownloadCompletion.FAILED;
            }
            retries.clear(locale);
            overlays.put(locale, Objects.requireNonNull(bytes, "downloaded bytes"));
            return DownloadCompletion.STORED;
        } finally {
            inFlight.remove(locale, operation);
        }
    }

    /** A rejected file is not retried; only a newer build with a new manifest can fix it. */
    void reject(String locale) {
        rejected.add(locale);
        retries.clear(locale);
    }

    ReloadCompletion finishReload(String locale, String token, String selectedLocale,
                                  Throwable failure, long nowNanos) {
        return finishReload(locale, locale, token, selectedLocale, failure, nowNanos);
    }

    /**
     * Settles a reload that {@code language} asked for to pick up {@code locale}'s file, which is the
     * language's own file or the file of the locale it builds on (see {@link LocaleParents}).
     */
    ReloadCompletion finishReload(String locale, String language, String token, String selectedLocale,
                                  Throwable failure, long nowNanos) {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(token, "token");
        boolean stillSelected = Objects.equals(language, selectedLocale);
        boolean applied = reloads.finishSelected(token, language, selectedLocale, failure == null);
        if (stillSelected && failure != null) {
            retries.schedule(locale, nowNanos);
            return new ReloadCompletion(applied, true);
        }
        retries.clear(locale);
        return new ReloadCompletion(applied, false);
    }
}
