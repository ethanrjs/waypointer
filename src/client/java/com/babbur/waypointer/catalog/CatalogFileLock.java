package com.babbur.waypointer.catalog;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A lock file shared with other game instances on this computer. Waiting is bounded: another
 * instance that hangs while holding it makes this one fail instead of blocking a worker forever.
 *
 * <p>Threads of this game take turns before any of them opens the file. On POSIX systems a
 * process's locks on a file all end when it closes any channel to that file, so a second thread
 * that opened the lock file, waited and gave up would release the first thread's lock with it.
 */
final class CatalogFileLock {
    static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final long RETRY_MILLIS = 50;
    private static final Map<Path, ReentrantLock> IN_THIS_GAME = new ConcurrentHashMap<>();

    @FunctionalInterface
    interface Action<T> {
        T run() throws IOException;
    }

    private CatalogFileLock() {
    }

    static <T> T with(Path lockFile, Action<T> action) throws IOException {
        return with(lockFile, TIMEOUT, action);
    }

    static <T> T with(Path lockFile, Duration timeout, Action<T> action) throws IOException {
        ReentrantLock turn = IN_THIS_GAME.computeIfAbsent(
                lockFile.toAbsolutePath().normalize(), ignored -> new ReentrantLock());
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            if (!turn.tryLock(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new IOException("Another thread is holding " + lockFile);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for " + lockFile);
        }
        try {
            // Already inside this lock on this thread: the file lock is held further up the stack.
            if (turn.getHoldCount() > 1) return action.run();
            try (FileChannel channel = FileChannel.open(lockFile,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                 FileLock ignored = acquire(channel, lockFile, deadline)) {
                return action.run();
            }
        } finally {
            turn.unlock();
        }
    }

    private static FileLock acquire(FileChannel channel, Path lockFile, long deadline)
            throws IOException {
        while (true) {
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException heldInThisGame) {
                lock = null;
            }
            if (lock != null) return lock;
            if (System.nanoTime() - deadline >= 0) {
                throw new IOException("Another game instance is holding " + lockFile);
            }
            try {
                Thread.sleep(RETRY_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted while waiting for " + lockFile);
            }
        }
    }
}
