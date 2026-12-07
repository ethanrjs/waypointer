package com.babbur.waypointer.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteLocalesLifecycleTest {
    @Test
    void debugSnapshotDoesNotStartDownloadOrLoadUnknownLocale() {
        var snapshot = RemoteLocales.debugSnapshot("not_a_supported_locale");
        assertFalse(snapshot.selectedSupported());
        assertFalse(snapshot.overlayLoaded());
        assertFalse(snapshot.reloadApplied());
        assertFalse(snapshot.downloading());
        assertEquals(0, snapshot.retryInMillis());
    }

    @Test
    void onlyCountKeysALanguageFileActuallyHasCountAsItsOwn() {
        byte[] parent = "{\"waypointer.count.route.one\":\"a\",\"waypointer.screen.title\":\"b\"}"
                .getBytes(StandardCharsets.UTF_8);
        byte[] regional = "{\"waypointer.count.route.few\":\"c\"}".getBytes(StandardCharsets.UTF_8);
        byte[] damaged = "[".getBytes(StandardCharsets.UTF_8);

        assertEquals(Set.of("waypointer.count.route.one", "waypointer.count.route.few"),
                RemoteLocales.countKeys(List.of(parent, regional, damaged)));
        assertTrue(RemoteLocales.countKeys(List.of()).isEmpty());
    }

    @Test
    void sharedPendingDownloadRunsAndStoresOnlyOnce() {
        ConcurrentHashMap<String, CompletableFuture<byte[]>> operations =
                new ConcurrentHashMap<>();
        CompletableFuture<byte[]> transport = new CompletableFuture<>();
        AtomicInteger starts = new AtomicInteger();
        AtomicInteger stores = new AtomicInteger();

        RemoteLocales.SharedOperation<byte[]> first = RemoteLocales.shareOperation(
                operations, "fr_fr", () -> {
                    starts.incrementAndGet();
                    return RemoteLocales.cacheDownload(transport, ignored -> stores.incrementAndGet());
                });
        RemoteLocales.SharedOperation<byte[]> repeated = RemoteLocales.shareOperation(
                operations, "fr_fr", () -> {
                    starts.incrementAndGet();
                    return CompletableFuture.completedFuture(new byte[] {9});
                });

        assertTrue(first.started());
        assertFalse(repeated.started());
        assertSame(first.future(), repeated.future());
        assertFalse(first.future().isDone());
        assertEquals(1, starts.get());
        assertEquals(0, stores.get());

        byte[] downloaded = {1, 2, 3};
        transport.complete(downloaded);

        assertArrayEquals(downloaded, first.future().join());
        assertEquals(1, stores.get());
    }

    @Test
    void transportFailureSkipsTheCacheAndStaysExceptional() {
        CompletableFuture<byte[]> transport = new CompletableFuture<>();
        AtomicInteger stores = new AtomicInteger();
        CompletableFuture<byte[]> cached = RemoteLocales.cacheDownload(
                transport, ignored -> stores.incrementAndGet());
        IOException failure = new IOException("offline");

        transport.completeExceptionally(failure);

        CompletionException thrown = assertThrows(CompletionException.class, cached::join);
        assertSame(failure, thrown.getCause());
        assertEquals(0, stores.get());
    }

    @Test
    void cacheFailureTurnsTheCompletedDownloadIntoAnExceptionalOperation() {
        IOException failure = new IOException("disk full");
        CompletableFuture<byte[]> cached = RemoteLocales.cacheDownload(
                CompletableFuture.completedFuture(new byte[] {1, 2, 3}),
                ignored -> {
                    throw failure;
                });

        CompletionException thrown = assertThrows(CompletionException.class, cached::join);

        assertSame(failure, thrown.getCause());
    }

    @Test
    void onlyBytesTheManifestRejectsMakeADownloadFailureFinal() {
        CompletableFuture<byte[]> rejected = RemoteLocales.cacheDownload(
                CompletableFuture.completedFuture(new byte[] {1, 2, 3}),
                ignored -> {
                    throw new RemoteLocaleCache.RejectedException(new IOException("wrong digest"));
                });
        CompletableFuture<byte[]> offline = RemoteLocales.cacheDownload(
                CompletableFuture.failedFuture(new IOException("offline")), ignored -> { });
        CompletableFuture<byte[]> diskFull = RemoteLocales.cacheDownload(
                CompletableFuture.completedFuture(new byte[] {1, 2, 3}),
                ignored -> {
                    throw new IOException("disk full");
                });

        assertTrue(RemoteLocales.permanent(assertThrows(CompletionException.class, rejected::join)));
        assertFalse(RemoteLocales.permanent(assertThrows(CompletionException.class, offline::join)));
        assertFalse(RemoteLocales.permanent(assertThrows(CompletionException.class, diskFull::join)));
    }

    @Test
    void successfulDownloadReplacesRetryStateAndClearsItsOperation() {
        RemoteLocaleState state = new RemoteLocaleState();
        CompletableFuture<byte[]> operation = new CompletableFuture<>();
        state.inFlight.put("fr_fr", operation);
        state.retries.schedule("fr_fr", 0L);
        byte[] downloaded = {4, 5, 6};

        RemoteLocaleState.DownloadCompletion completion =
                state.finishDownload("fr_fr", operation, downloaded, null, 10L);

        assertEquals(RemoteLocaleState.DownloadCompletion.STORED, completion);
        assertSame(downloaded, state.overlays.get("fr_fr"));
        assertFalse(state.retries.scheduled("fr_fr"));
        assertFalse(state.inFlight.containsKey("fr_fr"));
    }

    @Test
    void failedDownloadSchedulesRetryAndClearsItsOperation() {
        RemoteLocaleState state = new RemoteLocaleState();
        CompletableFuture<byte[]> operation = new CompletableFuture<>();
        state.inFlight.put("fr_fr", operation);

        RemoteLocaleState.DownloadCompletion completion = state.finishDownload(
                "fr_fr", operation, null, new IOException("offline"), 10L);

        assertEquals(RemoteLocaleState.DownloadCompletion.FAILED, completion);
        assertTrue(state.retries.waiting("fr_fr", 10L + RemoteLocaleRetries.BASE_DELAY_NANOS - 1));
        assertFalse(state.retries.waiting("fr_fr", 10L + RemoteLocaleRetries.BASE_DELAY_NANOS));
        assertFalse(state.overlays.containsKey("fr_fr"));
        assertFalse(state.inFlight.containsKey("fr_fr"));
    }

    @Test
    void repeatedFailuresWaitLongerEachTimeUpToAnHour() {
        RemoteLocaleRetries retries = new RemoteLocaleRetries();
        long first = retries.schedule("fr_fr", 0L);
        long second = retries.schedule("fr_fr", first) - first;
        long third = retries.schedule("fr_fr", first + second) - first - second;

        assertEquals(RemoteLocaleRetries.BASE_DELAY_NANOS, first);
        assertEquals(2 * first, second);
        assertEquals(4 * first, third);
        for (int failure = 0; failure < 40; failure++) retries.schedule("fr_fr", 0L);
        assertEquals(RemoteLocaleRetries.MAX_DELAY_NANOS, retries.remainingNanos("fr_fr", 0L));
        retries.clear("fr_fr");
        assertFalse(retries.waiting("fr_fr", 0L));
    }

    @Test
    void aRejectedFileIsNeverRetried() {
        RemoteLocaleState state = new RemoteLocaleState();
        state.retries.schedule("fr_fr", 0L);

        state.reject("fr_fr");

        assertTrue(state.rejected.contains("fr_fr"));
        assertFalse(state.retries.scheduled("fr_fr"));
    }

    @Test
    void staleDownloadCompletionCannotReplaceANewerOperation() {
        RemoteLocaleState state = new RemoteLocaleState();
        CompletableFuture<byte[]> stale = new CompletableFuture<>();
        CompletableFuture<byte[]> current = new CompletableFuture<>();
        state.inFlight.put("fr_fr", current);

        RemoteLocaleState.DownloadCompletion completion =
                state.finishDownload("fr_fr", stale, new byte[] {1}, null, 10L);

        assertEquals(RemoteLocaleState.DownloadCompletion.STALE, completion);
        assertSame(current, state.inFlight.get("fr_fr"));
        assertFalse(state.retries.scheduled("fr_fr"));
        assertTrue(state.overlays.isEmpty());
    }

    @Test
    void anOverlayServedToTheLanguageLoadNeedsNoReloadOfItsOwn() {
        RemoteLocaleReloadState reloads = new RemoteLocaleReloadState();

        reloads.served("fr_fr:abc");

        assertTrue(reloads.applied("fr_fr:abc"));
        assertFalse(reloads.begin("fr_fr:abc"), "the tick handler does not reload again");
    }

    @Test
    void successfulReloadAppliesAndClearsAPreviousRetry() {
        RemoteLocaleState state = new RemoteLocaleState();
        String token = "fr_fr:abc";
        assertTrue(state.reloads.begin(token));
        state.retries.schedule("fr_fr", 0L);

        RemoteLocaleState.ReloadCompletion completion =
                state.finishReload("fr_fr", token, "fr_fr", null, 10L);

        assertTrue(completion.applied());
        assertFalse(completion.retryScheduled());
        assertTrue(state.reloads.applied(token));
        assertFalse(state.retries.scheduled("fr_fr"));
    }

    @Test
    void reloadFailureForSelectedLocaleSchedulesRetryAndReopensState() {
        RemoteLocaleState state = new RemoteLocaleState();
        String token = "fr_fr:abc";
        assertTrue(state.reloads.begin(token));

        RemoteLocaleState.ReloadCompletion completion = state.finishReload(
                "fr_fr", token, "fr_fr", new IOException("reload failed"), 10L);

        assertFalse(completion.applied());
        assertTrue(completion.retryScheduled());
        assertTrue(state.retries.waiting("fr_fr", 10L));
        assertTrue(state.reloads.begin(token));
    }

    @Test
    void localeChangeDuringReloadClearsPendingStateWithoutAStaleRetry() {
        RemoteLocaleState state = new RemoteLocaleState();
        String token = "fr_fr:abc";
        assertTrue(state.reloads.begin(token));
        state.retries.schedule("fr_fr", 0L);

        RemoteLocaleState.ReloadCompletion completion = state.finishReload(
                "fr_fr", token, "de_de", new IOException("stale reload failure"), 10L);

        assertFalse(completion.applied());
        assertFalse(completion.retryScheduled());
        assertFalse(state.retries.scheduled("fr_fr"));
        assertTrue(state.reloads.begin(token));
    }

    @Test
    void parentFileReloadAppliesWhileTheRegionalLanguageIsSelected() {
        RemoteLocaleState state = new RemoteLocaleState();
        String token = "es_es:abc";
        assertTrue(state.reloads.begin(token));

        RemoteLocaleState.ReloadCompletion completion =
                state.finishReload("es_es", "es_mx", token, "es_mx", new IOException("reload failed"), 10L);

        assertFalse(completion.applied());
        assertTrue(completion.retryScheduled());
        assertTrue(state.retries.waiting("es_es", 10L));

        assertTrue(state.reloads.begin(token));
        assertTrue(state.finishReload("es_es", "es_mx", token, "es_mx", null, 20L).applied());
        assertFalse(state.retries.scheduled("es_es"));
    }
}
