package com.babbur.waypointer.i18n;

import com.babbur.waypointer.Waypointer;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public final class RemoteLocales {
    private static final RemoteLocaleManifest MANIFEST;
    private static final RemoteLocaleCache CACHE;
    private static final RemoteLocaleDownloader DOWNLOADER = new RemoteLocaleDownloader();
    private static final RemoteLocaleState STATE = new RemoteLocaleState();
    /**
     * The language the tick has nothing left to do for: every file it uses is applied or refused
     * for good, or it uses none. Both are final for a session, so the tick stops there.
     */
    private static volatile String settledLanguage;

    static {
        RemoteLocaleManifest manifest = null;
        RemoteLocaleCache cache = null;
        try {
            manifest = RemoteLocaleManifest.load();
            TranslationCatalogValidator validator = new TranslationCatalogValidator();
            Path cacheRoot = FabricLoader.getInstance().getConfigDir()
                    .resolve(Waypointer.MOD_ID).resolve("languages");
            cache = new RemoteLocaleCache(cacheRoot, validator);
        } catch (IOException | RuntimeException failure) {
            Waypointer.LOGGER.warn("Remote language files are disabled because their trust data is invalid", failure);
        }
        MANIFEST = manifest;
        CACHE = cache;
    }

    /** The count keys a language's downloaded files translate, as of {@code loadedFiles} loaded files. */
    private record OwnCountKeys(String locale, int loadedFiles, Set<String> keys) {}

    private static volatile OwnCountKeys ownCountKeys;

    private RemoteLocales() {}

    /**
     * Whether {@code locale}'s downloaded files (its own or its parent's) translate the count key
     * {@code key}. The English text underneath every language does not count.
     */
    public static boolean translates(String locale, String key) {
        if (locale == null || !isEnabled()) return false;
        int loadedFiles = STATE.overlays.size();
        OwnCountKeys known = ownCountKeys;
        if (known == null || known.loadedFiles() != loadedFiles || !known.locale().equals(locale)) {
            List<byte[]> loaded = new ArrayList<>(2);
            for (String file : files(locale)) {
                byte[] bytes = STATE.overlays.get(file);
                if (bytes != null) loaded.add(bytes);
            }
            known = new OwnCountKeys(locale, loadedFiles, countKeys(loaded));
            ownCountKeys = known;
        }
        return known.keys().contains(key);
    }

    /** The {@code waypointer.count.} keys in language files; a file that is not a JSON object has none. */
    static Set<String> countKeys(List<byte[]> files) {
        Set<String> keys = new HashSet<>();
        for (byte[] file : files) {
            try {
                JsonElement root = JsonParser.parseString(new String(file, StandardCharsets.UTF_8));
                if (!root.isJsonObject()) continue;
                for (String key : root.getAsJsonObject().keySet()) {
                    if (key.startsWith("waypointer.count.")) keys.add(key);
                }
            } catch (RuntimeException unreadable) {
                // Validated before it was loaded; an unreadable file simply translates nothing.
            }
        }
        return Set.copyOf(keys);
    }

    public static DebugSnapshot debugSnapshot(String locale) {
        locale = Objects.requireNonNullElse(locale, "");
        RemoteLocaleManifest.Entry entry = MANIFEST == null ? null : MANIFEST.entry(locale);
        return new DebugSnapshot(MANIFEST != null, isEnabled(),
                MANIFEST == null ? "" : MANIFEST.commit(),
                MANIFEST == null ? 0 : MANIFEST.locales().size(), entry != null,
                STATE.overlays.containsKey(locale),
                entry != null && STATE.reloads.applied(token(locale, entry)),
                STATE.inFlight.containsKey(locale),
                TimeUnit.NANOSECONDS.toMillis(STATE.retries.remainingNanos(locale, System.nanoTime())));
    }

    public record DebugSnapshot(boolean manifestValid, boolean enabled, String commit,
                                int trustedLocales, boolean selectedSupported, boolean overlayLoaded,
                                boolean reloadApplied, boolean downloading, long retryInMillis) {}

    public static void install() {
        if (!isEnabled()) {
            Waypointer.LOGGER.debug("Remote language files are disabled for this build");
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(RemoteLocales::checkSelectedLocale);
        checkSelectedLocale(Minecraft.getInstance());
    }

    /**
     * The downloaded files that make up {@code locale} for the language loader, the one to load first
     * first: a regional locale's parent (see {@link LocaleParents}), then its own file. Being asked
     * means the files are part of the language being loaded now, so they need no extra reload afterwards.
     */
    static List<byte[]> overlays(String locale) {
        List<byte[]> out = new ArrayList<>(2);
        for (String file : files(locale)) {
            byte[] bytes = overlay(file);
            if (bytes != null) out.add(bytes);
        }
        return out;
    }

    /** The locale files {@code locale} is made of that this build can download, the one to load first first. */
    private static List<String> files(String locale) {
        return LocaleParents.chain(locale).stream().filter(RemoteLocales::isSupported).toList();
    }

    private static byte[] overlay(String locale) {
        byte[] loaded = loadedOverlay(locale);
        if (loaded == null) return null;
        STATE.reloads.served(token(locale, MANIFEST.entry(locale)));
        return Arrays.copyOf(loaded, loaded.length);
    }

    /** The shared array itself, for callers that only ask whether there is one. */
    private static byte[] loadedOverlay(String locale) {
        if (!isSupported(locale)) return null;
        byte[] loaded = STATE.overlays.get(locale);
        if (loaded != null) return loaded;
        if (STATE.cacheChecked.add(locale)) {
            RemoteLocaleManifest.Entry entry = MANIFEST.entry(locale);
            CACHE.load(MANIFEST.commit(), locale, entry).ifPresent(bytes -> STATE.overlays.put(locale, bytes));
        }
        return STATE.overlays.get(locale);
    }

    private static void checkSelectedLocale(Minecraft minecraft) {
        if (!isEnabled() || minecraft == null || minecraft.getLanguageManager() == null) return;
        String selected = minecraft.getLanguageManager().getSelected();
        if (selected == null || selected.equals(settledLanguage)) return;
        boolean settled = true;
        for (String file : files(selected)) {
            checkLocaleFile(minecraft, selected, file);
            settled &= STATE.rejected.contains(file)
                    || STATE.reloads.applied(token(file, MANIFEST.entry(file)));
        }
        if (settled) settledLanguage = selected;
    }

    /** Loads, downloads or reloads {@code locale}'s file, one of the files the {@code selected} language uses. */
    private static void checkLocaleFile(Minecraft minecraft, String selected, String locale) {
        if (STATE.retries.waiting(locale, System.nanoTime())) return;

        RemoteLocaleManifest.Entry entry = MANIFEST.entry(locale);
        String token = token(locale, entry);
        if (loadedOverlay(locale) != null) {
            requestReload(minecraft, selected, locale, token);
            return;
        }
        if (STATE.rejected.contains(locale)) return;

        SharedOperation<byte[]> shared = shareOperation(
                STATE.inFlight, locale, () -> downloadAndCache(locale, entry));
        if (!shared.started()) return;
        CompletableFuture<byte[]> operation = shared.future();
        operation.whenComplete((bytes, failure) -> finishDownload(
                minecraft, selected, locale, token, operation, bytes, failure));
    }

    private static String token(String locale, RemoteLocaleManifest.Entry entry) {
        return locale + ":" + entry.sha256();
    }

    private static CompletableFuture<byte[]> downloadAndCache(
            String locale, RemoteLocaleManifest.Entry entry) {
        return cacheDownload(DOWNLOADER.download(MANIFEST.uri(locale)), bytes ->
                CACHE.store(MANIFEST.commit(), locale, entry, bytes));
    }

    static CompletableFuture<byte[]> cacheDownload(
            CompletableFuture<byte[]> download, OverlayStore store) {
        Objects.requireNonNull(download, "download");
        Objects.requireNonNull(store, "store");
        return download.thenApply(bytes -> {
            try {
                store.store(bytes);
                return bytes;
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        });
    }

    private static void finishDownload(
            Minecraft minecraft, String selected, String locale, String token,
            CompletableFuture<byte[]> operation, byte[] bytes, Throwable failure) {
        RemoteLocaleState.DownloadCompletion completion =
                STATE.finishDownload(locale, operation, bytes, failure, System.nanoTime());
        if (completion == RemoteLocaleState.DownloadCompletion.FAILED && permanent(failure)) {
            STATE.reject(locale);
            Waypointer.LOGGER.warn(
                    "The {} language file does not match this build's manifest; English remains active",
                    locale, failure);
        } else if (completion == RemoteLocaleState.DownloadCompletion.FAILED) {
            Waypointer.LOGGER.debug(
                    "Could not download the selected language file; English remains active",
                    failure);
        } else if (completion == RemoteLocaleState.DownloadCompletion.STORED) {
            requestReload(minecraft, selected, locale, token);
        }
    }

    /** Whether the same download would fail the same way again: the pinned bytes were rejected. */
    static boolean permanent(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof RemoteLocaleCache.RejectedException) return true;
        }
        return false;
    }

    static <T> SharedOperation<T> shareOperation(
            ConcurrentHashMap<String, CompletableFuture<T>> operations,
            String key, Supplier<CompletableFuture<T>> starter) {
        Objects.requireNonNull(operations, "operations");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(starter, "starter");
        AtomicReference<CompletableFuture<T>> created = new AtomicReference<>();
        CompletableFuture<T> operation = operations.computeIfAbsent(key, ignored -> {
            CompletableFuture<T> next = Objects.requireNonNull(
                    starter.get(), "started operation");
            created.set(next);
            return next;
        });
        return new SharedOperation<>(operation, operation == created.get());
    }

    record SharedOperation<T>(CompletableFuture<T> future, boolean started) {
    }

    /** Reloads the {@code selected} language so it picks up {@code locale}'s file (its own or its parent's). */
    private static void requestReload(Minecraft minecraft, String selected, String locale, String token) {
        if (!STATE.reloads.begin(token)) return;
        minecraft.execute(() -> {
            if (minecraft.getLanguageManager() == null
                    || !selected.equals(minecraft.getLanguageManager().getSelected())) {
                STATE.reloads.finish(token, false);
                return;
            }
            try {
                minecraft.reloadResourcePacks().whenComplete((ignored, failure) ->
                        finishReload(minecraft, selected, locale, token, failure));
            } catch (RuntimeException failure) {
                finishReload(minecraft, selected, locale, token, failure);
            }
        });
    }

    private static void finishReload(
            Minecraft minecraft, String selected, String locale, String token, Throwable failure) {
        String selectedNow = minecraft == null || minecraft.getLanguageManager() == null
                ? null : minecraft.getLanguageManager().getSelected();
        RemoteLocaleState.ReloadCompletion completion =
                STATE.finishReload(locale, selected, token, selectedNow, failure, System.nanoTime());
        if (completion.retryScheduled()) {
            Waypointer.LOGGER.debug("Could not reload the downloaded language file", failure);
        }
    }

    private static boolean isEnabled() {
        return MANIFEST != null && CACHE != null && MANIFEST.enabled();
    }

    private static boolean isSupported(String locale) {
        return isEnabled() && locale != null && !"en_us".equals(locale) && MANIFEST.entry(locale) != null;
    }

    @FunctionalInterface
    interface OverlayStore {
        void store(byte[] bytes) throws IOException;
    }
}
