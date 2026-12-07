package com.babbur.waypointer.util;

import com.babbur.waypointer.Waypointer;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

public final class AsyncSaver {

    /** Longest a change waits for its write while newer changes keep restarting the debounce. */
    private static final long MAX_WAIT_MS = 5_000L;
    private static final long RETRY_BASE_MS = 1_000L;
    private static final int MAX_RETRIES = 6;

    private static final ScheduledExecutorService EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "waypointer-saver");
        t.setDaemon(true);
        return t;
    });

    /** Runs a task after a delay; the returned handle cancels it if it has not started. */
    interface Scheduler {
        Runnable schedule(Runnable task, long delayMs);
    }

    private final Runnable writer;
    private final long delayMs;
    private final String name;
    private final Scheduler scheduler;
    private final LongSupplier clockMs;

    private final Object lock = new Object();

    private final Object writeLock = new Object();
    private Runnable cancelPending;
    private long pendingId;
    private boolean dirty;
    private long dirtySinceMs;
    private int retries;
    /** Goes up with each {@link #discard}, so a write that began before one is not retried after it. */
    private long discards;

    public AsyncSaver(String name, Runnable writer, long delayMs) {
        this(name, writer, delayMs, AsyncSaver::scheduleOnExecutor,
                () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
    }

    AsyncSaver(String name, Runnable writer, long delayMs, Scheduler scheduler, LongSupplier clockMs) {
        this.name = name;
        this.writer = writer;
        this.delayMs = delayMs;
        this.scheduler = scheduler;
        this.clockMs = clockMs;
    }

    private static Runnable scheduleOnExecutor(Runnable task, long delayMs) {
        ScheduledFuture<?> future = EXEC.schedule(task, delayMs, TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    public void markDirty() {
        synchronized (lock) {
            long now = clockMs.getAsLong();
            if (!dirty) {
                dirty = true;
                dirtySinceMs = now;
            }
            retries = 0;
            long untilMaxWait = dirtySinceMs + Math.max(delayMs, MAX_WAIT_MS) - now;
            scheduleLocked(MathUtil.clampLowWins(untilMaxWait, 0L, delayMs));
        }
    }

    public void flush() {
        synchronized (writeLock) {
            synchronized (lock) {
                cancelPendingLocked();
                retries = 0;
            }
            try {
                writeIfDirty();
            } catch (RuntimeException failure) {
                retryLater();
                throw failure;
            }
        }
    }

    /**
     * Drops the change waiting to be written. A write already under way finishes, but if it fails
     * it is not tried again.
     */
    public void discard() {
        synchronized (lock) {
            cancelPendingLocked();
            dirty = false;
            discards++;
        }
    }

    private void runScheduled(long id) {
        synchronized (writeLock) {
            synchronized (lock) {
                if (pendingId == id) cancelPending = null;
            }
            try {
                writeIfDirty();
            } catch (RuntimeException t) {
                Waypointer.LOGGER.error("AsyncSaver[{}] write failed", name, t);
                retryLater();
            }
        }
    }

    private void writeIfDirty() {
        long discardsBefore;
        synchronized (lock) {
            if (!dirty) return;
            dirty = false;
            discardsBefore = discards;
        }
        try {
            writer.run();
        } catch (RuntimeException failure) {
            synchronized (lock) {
                // Discarded while it was being written: there is nothing left to retry.
                if (discards == discardsBefore) {
                    dirty = true;
                    // The max wait starts over, or every later change would trigger an immediate write.
                    dirtySinceMs = clockMs.getAsLong();
                }
            }
            throw failure;
        }
        synchronized (lock) { retries = 0; }
    }

    private void retryLater() {
        synchronized (lock) {
            // Nothing to do if the change was discarded or a newer one already scheduled a write.
            if (!dirty || cancelPending != null) return;
            if (retries >= MAX_RETRIES) {
                Waypointer.LOGGER.error(
                        "AsyncSaver[{}] still failing after {} retries; waiting for the next change",
                        name, MAX_RETRIES);
                return;
            }
            scheduleLocked(RETRY_BASE_MS << retries++);
        }
    }

    private void scheduleLocked(long delay) {
        cancelPendingLocked();
        long id = ++pendingId;
        cancelPending = scheduler.schedule(() -> runScheduled(id), delay);
    }

    private void cancelPendingLocked() {
        if (cancelPending != null) {
            cancelPending.run();
            cancelPending = null;
        }
    }
}
