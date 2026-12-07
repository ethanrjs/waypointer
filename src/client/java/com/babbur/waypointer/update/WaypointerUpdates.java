package com.babbur.waypointer.update;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.util.BoundedBody;
import com.babbur.waypointer.util.Futures;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The one-click update on the settings page: finds the newest release for this game version,
 * downloads and verifies its jar, and stages it for the installer that runs when the game exits.
 * All of its state is one immutable {@link State}; every change goes through {@link #update}.
 */
public final class WaypointerUpdates {

    public enum Phase { READY, UNAVAILABLE, DOWNLOADING, STAGED, FAILED }

    /** {@code failure} is already translated for the selected language. */
    public record Snapshot(Phase phase, String installedVersion, String latestVersion,
                           Instant latestPublishedAt, int versionsBehind, List<String> changelog,
                           float progress, String failure) {
    }

    static final URI MODRINTH_API = URI.create("https://api.modrinth.com/v2/project/"
            + ModrinthVersionIndex.PROJECT_ID + "/version");
    static final String GITHUB_RELEASE_BY_TAG =
            "https://api.github.com/repos/ethanrjs/waypointer/releases/tags/v";
    private static final int MAX_LISTING_BYTES = 4 * 1024 * 1024;
    private static final int MAX_METADATA_BYTES = 64 * 1024;
    private static final int DOWNLOAD_BUFFER_BYTES = 64 * 1024;
    private static final Duration LISTING_TIMEOUT = Duration.ofSeconds(10);
    /** Until the jar's response headers arrive; the body is then watched by {@link #STALL_NANOS}. */
    private static final Duration DOWNLOAD_HEADERS_TIMEOUT = Duration.ofSeconds(60);
    private static final long STALL_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final long WATCH_PERIOD_SECONDS = 1;
    /** How long a failed release lookup waits before the settings page may start another. */
    private static final long LOOKUP_RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);

    static final String FAILURE_OFFLINE = "waypointer.update.failure.offline";
    static final String FAILURE_UNREACHABLE = "waypointer.update.failure.unreachable";
    static final String FAILURE_TIMED_OUT = "waypointer.update.failure.timed_out";
    static final String FAILURE_VERIFICATION = "waypointer.update.failure.verification";
    static final String FAILURE_OTHER = "waypointer.update.failure.other";

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Waypointer updater");
        thread.setDaemon(true);
        return thread;
    });
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Waypointer update watchdog");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Everything the page shows and the installer needs. {@code downloading} is the download in
     * progress, if any; a finished download whose guard is no longer here was cancelled.
     */
    private record State(String installedVersion, boolean preview,
                         AvailableUpdate available, UpdateRelease release,
                         boolean lookupStarted, boolean lookupDone,
                         Phase phase, float progress, String failureKey,
                         StagedUpdate staged, DownloadGuard downloading) {
        static final State INITIAL = new State("", false, null, null, false, false,
                Phase.READY, 0, null, null, null);

        State installed(String version) {
            return new State(version, preview, available, release, lookupStarted, lookupDone,
                    phase, progress, failureKey, staged, downloading);
        }

        State offered(AvailableUpdate update) {
            return new State(installedVersion, preview, update, release, lookupStarted,
                    lookupDone, phase, progress, failureKey, staged, downloading);
        }

        State lookingUp() {
            return new State(installedVersion, preview, available, release, true,
                    lookupDone, phase, progress, failureKey, staged, downloading);
        }

        /** A staged update confirmed at startup; the listing that confirmed it is kept for the page. */
        State resumed(StagedUpdate pending, UpdateRelease listed) {
            boolean known = release != null;
            return new State(installedVersion, preview, available, known ? release : listed,
                    known ? lookupStarted : true, known ? lookupDone : true,
                    Phase.STAGED, 1, null, pending, null);
        }

        State listed(UpdateRelease found, boolean done) {
            return new State(installedVersion, preview, available, found, done,
                    done, phase, progress, failureKey, staged, downloading);
        }

        State phase(Phase next, float nextProgress, String nextFailure,
                    StagedUpdate nextStaged, DownloadGuard nextDownload) {
            return new State(installedVersion, preview, available, release, lookupStarted,
                    lookupDone, next, nextProgress, nextFailure, nextStaged, nextDownload);
        }

        State progressed(float value) {
            return phase(phase, value, failureKey, staged, downloading);
        }
    }

    private static final Object LOCK = new Object();
    private static volatile State state = State.INITIAL;
    /** Guarded by {@link #LOCK}. */
    private static long lastLookupNanos;

    private WaypointerUpdates() {
    }

    /** Changes the state atomically and returns the new one. */
    private static State update(UnaryOperator<State> change) {
        synchronized (LOCK) {
            State next = change.apply(state);
            state = next;
            return next;
        }
    }

    /**
     * Startup: remembers the running version and picks up an update an earlier session staged,
     * once the release listing confirms it.
     */
    static void resumeStagedUpdate(String currentVersion) {
        update(current -> current.installed(currentVersion));
        try {
            StagedUpdate.resumeOrClean(stagingDir(), currentVersion, currentJar()).ifPresent(pending ->
                    CompletableFuture.runAsync(() -> confirmResumed(pending), WORKER));
        } catch (RuntimeException unavailable) {
            Waypointer.LOGGER.debug("Could not check for a staged Waypointer update", unavailable);
        }
    }

    /** Arms an update staged by an earlier session only once the release listing vouches for it. */
    private static void confirmResumed(StagedUpdate pending) {
        Optional<UpdateRelease> listed;
        try {
            listed = lookupRelease(state.installedVersion());
        } catch (RuntimeException offline) {
            Waypointer.LOGGER.debug("Could not confirm the staged Waypointer update; leaving it for later",
                    offline);
            return;
        }
        UpdateRelease release = listed.orElse(null);
        try {
            if (release != null && pending.isRelease(release.version(), release.sha512())) {
                Optional<String> githubSha256;
                try {
                    // The same second opinion a fresh download gets.
                    githubSha256 = GitHubReleaseIndex.assetSha256(
                            getText(URI.create(GITHUB_RELEASE_BY_TAG + release.version()), null),
                            release.version(), release.fileName(), release.size());
                } catch (IOException | RuntimeException offline) {
                    Waypointer.LOGGER.debug("Could not confirm the staged Waypointer update with GitHub; "
                            + "leaving it for later", offline);
                    return;
                }
                if (githubSha256.isPresent() && pending.hasSha256(githubSha256.get())) {
                    verifyModMetadata(pending.jar, pending.version);
                    synchronized (LOCK) {
                        // A download started meanwhile replaces these files; it owns the page now.
                        if (state.downloading() != null || state.staged() != null) return;
                        pending.armOnExit();
                        state = state.resumed(pending, release);
                    }
                    return;
                }
            }
        } catch (IOException unreadable) {
            Waypointer.LOGGER.debug("Could not read the staged Waypointer update", unreadable);
        }
        synchronized (LOCK) {
            if (state.downloading() != null || state.staged() != null) return;
            Waypointer.LOGGER.warn("Discarding a staged Waypointer update that is not the listed release");
            pending.discard();
        }
    }

    static void offer(AvailableUpdate update) {
        update(current -> current.offered(update));
        lookUpRelease(false);
    }

    /**
     * Finds the release to install, once. A lookup that failed is not done: the settings page
     * starts another when it next asks, no more often than {@link #LOOKUP_RETRY_NANOS}.
     */
    private static void lookUpRelease(boolean retry) {
        String installed;
        synchronized (LOCK) {
            State before = state;
            if (before.available() == null || before.lookupStarted() || before.release() != null) return;
            long now = System.nanoTime();
            if (retry && now - lastLookupNanos < LOOKUP_RETRY_NANOS) return;
            lastLookupNanos = now;
            state = before.lookingUp();
            installed = before.installedVersion();
        }
        CompletableFuture.supplyAsync(() -> lookupRelease(installed), WORKER).whenComplete((found, error) -> {
            if (error != null) {
                Waypointer.LOGGER.debug("Could not read Waypointer releases from Modrinth", error);
                update(current -> current.listed(current.release(), false));
            } else {
                update(current -> current.listed(found.orElse(null), true));
            }
        });
    }

    public static Optional<Snapshot> snapshot() {
        State current = state;
        if (current.available() != null && current.release() == null && !current.lookupStarted()) {
            lookUpRelease(true);
        }
        AvailableUpdate update = current.available();
        StagedUpdate pending = current.staged();
        if (update == null && pending == null) return Optional.empty();
        UpdateRelease target = current.release();
        String latest = pending != null ? pending.version
                : target != null ? target.version() : update.latestVersion();
        Phase phase = current.phase();
        if (phase == Phase.READY && (target == null || !current.preview() && currentJar() == null)) {
            phase = current.lookupDone() || target != null ? Phase.UNAVAILABLE : Phase.READY;
        }
        String failure = current.failureKey() == null ? null
                : Component.translatable(current.failureKey()).getString();
        return Optional.of(new Snapshot(phase, current.installedVersion(), latest,
                update == null ? null : update.latestPublishedAt(),
                update == null ? 0 : update.versionsBehind(),
                target == null ? List.of() : target.changelog(),
                current.progress(), failure));
    }

    public static URI releasePage() {
        return UpdateNotificationMessage.MODRINTH_VERSIONS;
    }

    public static boolean canInstall() {
        return canInstall(state);
    }

    private static boolean canInstall(State current) {
        return current.phase() != Phase.DOWNLOADING && current.phase() != Phase.STAGED
                && current.release() != null && (current.preview() || currentJar() != null);
    }

    /** Shows the page in a given phase without any network or files, for screenshots. */
    public static void preview(String installed, String latest, List<String> changelog, Phase shown) {
        AvailableUpdate update = new AvailableUpdate(installed, Instant.EPOCH, latest, Instant.EPOCH, 1);
        UpdateRelease release = new UpdateRelease(latest, "waypointer-" + latest + ".jar",
                URI.create("https://cdn.modrinth.com/"), 1, "", List.copyOf(changelog));
        update(current -> new State(installed, true, update, release, true, true,
                shown, 0.42f, null, null, null));
    }

    public static void startInstall() {
        Path current = currentJar();
        DownloadGuard guard = new DownloadGuard(System::nanoTime, STALL_NANOS);
        UpdateRelease target;
        synchronized (LOCK) {
            State before = state;
            target = before.release();
            if (before.preview() || !canInstall(before) || target == null || current == null) return;
            state = before.phase(Phase.DOWNLOADING, 0, null, null, guard);
        }
        UpdateRelease release = target;
        CompletableFuture.supplyAsync(() -> {
            try {
                return download(release, current, guard);
            } catch (IOException error) {
                throw new DownloadFailure(error);
            }
        }, WORKER).whenComplete((result, error) -> finishInstall(guard, result, error));
    }

    private static void finishInstall(DownloadGuard guard, StagedUpdate result, Throwable error) {
        synchronized (LOCK) {
            State current = state;
            if (current.downloading() != guard) {
                // Cancelled: cancelInstall already put the page back.
                if (result != null) result.discard();
                return;
            }
            if (error != null) {
                Throwable cause = Futures.unwrap(error);
                if (cause instanceof DownloadFailure failure) cause = failure.getCause();
                Waypointer.LOGGER.warn("Waypointer update download failed", cause);
                state = current.phase(Phase.FAILED, current.progress(), failureKey(cause), null, null);
                return;
            }
            result.armOnExit();
            state = current.phase(Phase.STAGED, 1, null, result, null);
        }
    }

    public static void cancelInstall() {
        synchronized (LOCK) {
            State current = state;
            DownloadGuard active = current.downloading();
            if (active != null) {
                active.cancel();
                state = current.phase(Phase.READY, 0, null, null, null);
                return;
            }
            StagedUpdate pending = current.staged();
            if (pending == null) return;
            pending.discard();
            state = current.phase(Phase.READY, 0, null, null, null);
        }
    }

    /** The translation key that explains {@code error} to the player; never the exception's own text. */
    static String failureKey(Throwable error) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 8; depth++, cause = cause.getCause()) {
            if (cause instanceof UnknownHostException) return FAILURE_OFFLINE;
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) {
                return FAILURE_TIMED_OUT;
            }
            if (cause instanceof SocketException) return FAILURE_UNREACHABLE;
            if (cause instanceof VerificationException) return FAILURE_VERIFICATION;
        }
        return FAILURE_OTHER;
    }

    private static Optional<UpdateRelease> lookupRelease(String installedVersion) {
        try {
            String gameVersion = SharedConstants.getCurrentVersion().name();
            URI uri = URI.create(MODRINTH_API + "?loaders=" + encode("[\"fabric\"]")
                    + "&game_versions=" + encode("[\"" + gameVersion + "\"]"));
            String body = getText(uri, null);
            return ModrinthVersionIndex.newest(body, installedVersion, gameVersion);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static StagedUpdate download(UpdateRelease target, Path current, DownloadGuard guard)
            throws IOException {
        guard.requireActive();
        String expectedSha256 = GitHubReleaseIndex.assetSha256(
                        getText(URI.create(GITHUB_RELEASE_BY_TAG + target.version()), guard),
                        target.version(), target.fileName(), target.size())
                .orElseThrow(() -> new VerificationException("GitHub has no matching release file"));
        guard.requireActive();

        Path dir = stagingDir();
        Files.createDirectories(dir);
        Path partial = dir.resolve("download.part");
        HttpRequest request = HttpRequest.newBuilder(target.url())
                .timeout(DOWNLOAD_HEADERS_TIMEOUT)
                .header("User-Agent", WaypointerUserAgent.value())
                .GET().build();
        CompletableFuture<HttpResponse<InputStream>> exchange =
                UpdateHttp.CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        guard.watchExchange(exchange);
        HttpResponse<InputStream> response = await(exchange, guard);
        MessageDigest sha512 = digest("SHA-512");
        MessageDigest sha256 = digest("SHA-256");
        long written = 0;
        ScheduledFuture<?> watch = WATCHDOG.scheduleWithFixedDelay(
                guard::check, WATCH_PERIOD_SECONDS, WATCH_PERIOD_SECONDS, TimeUnit.SECONDS);
        try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(partial)) {
            guard.watch(in);
            if (response.statusCode() != 200) throw new IOException("Modrinth returned HTTP " + response.statusCode());
            byte[] buffer = new byte[DOWNLOAD_BUFFER_BYTES];
            int read;
            while ((read = in.read(buffer)) > 0) {
                guard.progressed();
                written += read;
                if (written > target.size()) throw new VerificationException("download is larger than expected");
                sha512.update(buffer, 0, read);
                sha256.update(buffer, 0, read);
                out.write(buffer, 0, read);
                float fraction = (float) written / target.size();
                update(now -> now.downloading() == guard ? now.progressed(fraction) : now);
            }
        } catch (IOException error) {
            Files.deleteIfExists(partial);
            throw guard.stalled() ? new HttpTimeoutException("download stalled") : error;
        } finally {
            watch.cancel(false);
        }
        try {
            if (written != target.size()) throw new IOException("download is incomplete");
            if (!HexFormat.of().formatHex(sha512.digest()).equals(target.sha512())) {
                throw new VerificationException("download does not match Modrinth's checksum");
            }
            if (!HexFormat.of().formatHex(sha256.digest()).equals(expectedSha256)) {
                throw new VerificationException("download does not match GitHub's checksum");
            }
            verifyModMetadata(partial, target.version());
            Path jar = dir.resolve(target.fileName());
            UpdateInstaller.move(partial, jar);
            StagedUpdate update = new StagedUpdate(dir, target.version(), jar, target.sha512(), current);
            update.save();
            return update;
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    private static <T> T await(Future<T> exchange, DownloadGuard guard) throws IOException {
        try {
            return exchange.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            exchange.cancel(true);
            throw new InterruptedIOException("update download interrupted");
        } catch (CancellationException cancelled) {
            if (guard != null) guard.requireActive();
            throw new IOException("download cancelled", cancelled);
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof IOException io) throw io;
            throw new IOException(cause);
        }
    }

    static void verifyModMetadata(Path jar, String expectedVersion) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry("fabric.mod.json");
            if (entry == null || entry.getSize() > MAX_METADATA_BYTES) {
                throw new VerificationException("not a Waypointer jar");
            }
            byte[] json;
            try (InputStream in = zip.getInputStream(entry)) {
                // The entry's declared size is only a claim; the read is what is bounded.
                json = in.readNBytes(MAX_METADATA_BYTES + 1);
            }
            if (json.length > MAX_METADATA_BYTES) throw new VerificationException("not a Waypointer jar");
            try {
                JsonElement root = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
                JsonObject metadata = root.isJsonObject() ? root.getAsJsonObject() : new JsonObject();
                if (!Waypointer.MOD_ID.equals(text(metadata, "id"))
                        || !expectedVersion.equals(text(metadata, "version"))) {
                    throw new VerificationException("jar is not Waypointer " + expectedVersion);
                }
            } catch (RuntimeException malformed) {
                throw new VerificationException("jar metadata is unreadable", malformed);
            }
        }
    }

    /** Looked up once: the running jar does not change during a session. */
    static Path currentJar() {
        return RunningJar.PATH.orElse(null);
    }

    private static final class RunningJar {
        private static final Optional<Path> PATH = Optional.ofNullable(locate());

        private static Path locate() {
            try {
                return FabricLoader.getInstance().getModContainer(Waypointer.MOD_ID)
                        .map(container -> container.getOrigin())
                        .filter(origin -> origin.getKind() == ModOrigin.Kind.PATH && origin.getPaths().size() == 1)
                        .map(origin -> origin.getPaths().getFirst())
                        .filter(path -> path.getFileName().toString().endsWith(".jar"))
                        .filter(Files::isRegularFile)
                        .filter(path -> Files.isWritable(path.toAbsolutePath().getParent()))
                        .orElse(null);
            } catch (RuntimeException unsupported) {
                return null;
            }
        }
    }

    /** {@code guard}, when there is one, lets cancelling the download stop this request too. */
    private static String getText(URI uri, DownloadGuard guard) throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(LISTING_TIMEOUT)
                .header("User-Agent", WaypointerUserAgent.value())
                .GET();
        if ("api.github.com".equals(uri.getHost())) UpdateHttp.githubHeaders(request);
        CompletableFuture<HttpResponse<byte[]>> exchange = UpdateHttp.CLIENT.sendAsync(request.build(),
                BoundedBody.handler(MAX_LISTING_BYTES, () -> new IllegalStateException("response is too large")));
        if (guard != null) guard.watchExchange(exchange);
        HttpResponse<byte[]> response = await(exchange, guard);
        if (response.statusCode() != 200) {
            throw new IOException(uri.getHost() + " returned HTTP " + response.statusCode());
        }
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    static Path stagingDir() {
        return FabricLoader.getInstance().getConfigDir().resolve(Waypointer.MOD_ID).resolve("update");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static MessageDigest digest(String algorithm) {
        try {
            return MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    /** The download is not the release it claims to be; trying the same file again cannot help. */
    static final class VerificationException extends IOException {
        VerificationException(String message) {
            super(message);
        }

        VerificationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Carries a download's {@link IOException} out of the worker without losing its type. */
    private static final class DownloadFailure extends RuntimeException {
        DownloadFailure(IOException cause) {
            super(cause);
        }
    }

    /** Lets a download be cancelled, and fails one whose reads stop making progress. */
    static final class DownloadGuard {
        private final LongSupplier nanoTime;
        private final long stallNanos;
        private volatile long lastProgress;
        private volatile Closeable body;
        private volatile Future<?> exchange;
        private volatile boolean cancelled;
        private volatile boolean stalled;

        DownloadGuard(LongSupplier nanoTime, long stallNanos) {
            this.nanoTime = nanoTime;
            this.stallNanos = stallNanos;
        }

        /** The request before its body arrives: cancelling stops it waiting for headers. */
        void watchExchange(Future<?> request) {
            exchange = request;
            if (cancelled) request.cancel(true);
        }

        void watch(Closeable stream) {
            lastProgress = nanoTime.getAsLong();
            body = stream;
            if (cancelled) close();
        }

        void progressed() {
            lastProgress = nanoTime.getAsLong();
        }

        /** Run on a timer. Closing the body is what fails a read that is blocked on it. */
        void check() {
            if (body == null || nanoTime.getAsLong() - lastProgress < stallNanos) return;
            stalled = true;
            close();
        }

        void cancel() {
            cancelled = true;
            Future<?> request = exchange;
            if (request != null) request.cancel(true);
            close();
        }

        boolean stalled() {
            return stalled;
        }

        void requireActive() throws IOException {
            if (cancelled) throw new IOException("download cancelled");
        }

        private void close() {
            Closeable stream = body;
            if (stream == null) return;
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }
    }
}
