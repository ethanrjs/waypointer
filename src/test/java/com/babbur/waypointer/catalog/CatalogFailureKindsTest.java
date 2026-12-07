package com.babbur.waypointer.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CatalogFailureKindsTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void bothNotFoundCodesAndEitherFormOfRateLimitMeanTheSameThing() {
        assertEquals(CatalogApiException.Kind.NOT_FOUND, new CatalogApiException(404, "not_found", "").kind());
        assertEquals(CatalogApiException.Kind.NOT_FOUND,
                new CatalogApiException(404, "route_not_found", "").kind());
        assertEquals(CatalogApiException.Kind.RATE_LIMITED, new CatalogApiException(429, "unknown", "").kind());
        assertEquals(CatalogApiException.Kind.RATE_LIMITED,
                new CatalogApiException(400, "rate_limited", "").kind());
        assertEquals(CatalogApiException.Kind.TOO_LARGE, new CatalogApiException(413, "unknown", "").kind());
        assertEquals(CatalogApiException.Kind.ACCOUNT_LINK,
                new CatalogApiException(401, "minecraft_link_expired", "").kind());
        assertEquals(CatalogApiException.Kind.OTHER, new CatalogApiException(400, "title_taken", "").kind());
        assertEquals(MinecraftLinkException.Reason.RATE_LIMITED,
                MinecraftLinkException.reasonFor(new CatalogApiException(400, "rate_limited", "")));
    }

    @Test
    void unwrapReachesTheFailureBehindEveryFutureWrapper() {
        IOException cause = new IOException("offline");
        assertSame(cause, CatalogErrors.unwrap(new CompletionException(new ExecutionException(cause))));
        assertSame(cause, CatalogErrors.unwrap(cause));
        CompletableFuture<Void> failed = CompletableFuture.failedFuture(cause);
        CompletionException joined = assertThrows(CompletionException.class, failed::join);
        assertSame(cause, CatalogErrors.unwrap(joined));
    }

    @Test
    void aLockAnotherInstanceHoldsFailsAfterTheTimeoutInsteadOfWaitingForever() throws IOException {
        Path lockFile = temporaryDirectory.resolve("identity.lock");
        try (FileChannel holder = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = holder.lock()) {
            assertThrows(IOException.class,
                    () -> CatalogFileLock.with(lockFile, Duration.ofMillis(200), () -> "never"));
        }
        assertEquals("free", CatalogFileLock.with(lockFile, Duration.ofMillis(200), () -> "free"));
    }

    @Test
    void aLockTakenAgainInsideItselfRunsInsteadOfWaitingOnItsOwnHolder() throws IOException {
        Path lockFile = temporaryDirectory.resolve("identity.lock");

        assertEquals("inner", CatalogFileLock.with(lockFile, Duration.ofMillis(200),
                () -> CatalogFileLock.with(lockFile, Duration.ofMillis(200), () -> "inner")));
        assertEquals("free", CatalogFileLock.with(lockFile, Duration.ofMillis(200), () -> "free"));
    }

    @Test
    void aSecondThreadGivesUpAfterItsTimeoutWhileTheFirstKeepsWorking() throws Exception {
        Path lockFile = temporaryDirectory.resolve("identity.lock");
        CompletableFuture<Void> held = new CompletableFuture<>();
        CompletableFuture<Void> release = new CompletableFuture<>();
        CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> {
            try {
                return CatalogFileLock.with(lockFile, Duration.ofSeconds(5), () -> {
                    held.complete(null);
                    release.join();
                    return "first";
                });
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        });
        held.join();

        assertThrows(IOException.class,
                () -> CatalogFileLock.with(lockFile, Duration.ofMillis(100), () -> "never"));
        release.complete(null);
        assertEquals("first", first.join());
        assertEquals("free", CatalogFileLock.with(lockFile, Duration.ofMillis(200), () -> "free"));
    }
}
