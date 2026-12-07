package com.babbur.waypointer.util;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncSaverTest {

    @Test
    void markingDirtyDoesNotWaitForAWriteInProgress() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondWrite = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        AsyncSaver saver = new AsyncSaver("test", () -> {
            if (writes.incrementAndGet() == 1) {
                writing.countDown();
                await(release);
            } else {
                secondWrite.countDown();
            }
        }, 1);

        saver.markDirty();
        assertTrue(writing.await(5, TimeUnit.SECONDS));
        // The write is held until release: a markDirty that waited for it would never return.
        assertTimeoutPreemptively(Duration.ofSeconds(10), saver::markDirty, "markDirty waited for the disk");
        release.countDown();

        assertTrue(secondWrite.await(5, TimeUnit.SECONDS), "a change made during a write is written afterwards");
    }

    @Test
    void flushWritesPendingChangesOnceAndKeepsThemAfterAFailure() {
        AtomicInteger writes = new AtomicInteger();
        boolean[] fail = {true};
        AsyncSaver saver = new AsyncSaver("test", () -> {
            writes.incrementAndGet();
            if (fail[0]) throw new IllegalStateException("disk full");
        }, 60_000);

        saver.flush();
        assertEquals(0, writes.get(), "nothing to write");

        saver.markDirty();
        assertThrows(IllegalStateException.class, saver::flush);
        fail[0] = false;
        saver.flush();
        saver.flush();
        assertEquals(2, writes.get(), "the failed write is retried once, then nothing is left");
    }

    @Test
    void changesThatKeepComingAreStillWritten() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger writes = new AtomicInteger();
        AsyncSaver saver = new AsyncSaver("test", writes::incrementAndGet, 400, scheduler, scheduler::now);

        for (int i = 0; i < 2_000 && writes.get() == 0; i++) {
            saver.markDirty();
            scheduler.advance(300);
        }

        assertTrue(writes.get() > 0, "a change every 300 ms postponed the save indefinitely");
    }

    @Test
    void aFailedBackgroundWriteIsRetriedLaterEachTimeWithoutAnotherChange() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger writes = new AtomicInteger();
        AsyncSaver saver = new AsyncSaver("test", () -> {
            if (writes.incrementAndGet() <= 2) throw new IllegalStateException("file busy");
        }, 400, scheduler, scheduler::now);

        saver.markDirty();
        scheduler.runNext();
        assertEquals(1, writes.get());
        long firstRetryDelay = scheduler.delayOfNext();
        scheduler.runNext();
        assertEquals(2, writes.get());
        long secondRetryDelay = scheduler.delayOfNext();
        scheduler.runNext();

        assertEquals(3, writes.get(), "the write that finally works");
        assertTrue(secondRetryDelay > firstRetryDelay, firstRetryDelay + " then " + secondRetryDelay);
        assertTrue(scheduler.idle(), "nothing is left to retry after a successful write");
    }

    @Test
    void retriesStopWhileTheWriteKeepsFailingAndStartAgainWithTheNextChange() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger writes = new AtomicInteger();
        boolean[] fail = {true};
        AsyncSaver saver = new AsyncSaver("test", () -> {
            writes.incrementAndGet();
            if (fail[0]) throw new IllegalStateException("disk full");
        }, 400, scheduler, scheduler::now);

        saver.markDirty();
        int steps = 0;
        while (!scheduler.idle() && steps < 1_000) {
            scheduler.runNext();
            steps++;
        }
        assertTrue(scheduler.idle(), "a write that never works was retried without end");
        assertTrue(writes.get() > 1, "the failed write was retried");

        int failedWrites = writes.get();
        fail[0] = false;
        saver.markDirty();
        scheduler.runNext();
        assertEquals(failedWrites + 1, writes.get());
        assertTrue(scheduler.idle());
    }

    @Test
    void aWriteDiscardedWhileItRunsIsNotRetriedWhenItFails() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger writes = new AtomicInteger();
        AsyncSaver[] saver = new AsyncSaver[1];
        saver[0] = new AsyncSaver("test", () -> {
            writes.incrementAndGet();
            saver[0].discard();
            throw new IllegalStateException("file busy");
        }, 400, scheduler, scheduler::now);

        saver[0].markDirty();
        scheduler.runNext();

        assertEquals(1, writes.get());
        assertTrue(scheduler.idle(), "the discarded write was scheduled again");
        saver[0].flush();
        assertEquals(1, writes.get(), "nothing is left to write");
    }

    @Test
    void flushWritesAtOnceAndLeavesNothingForThePendingRetry() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger writes = new AtomicInteger();
        boolean[] fail = {true};
        AsyncSaver saver = new AsyncSaver("test", () -> {
            writes.incrementAndGet();
            if (fail[0]) throw new IllegalStateException("file busy");
        }, 400, scheduler, scheduler::now);

        saver.markDirty();
        scheduler.runNext();
        assertFalse(scheduler.idle(), "a retry is pending");

        fail[0] = false;
        saver.flush();
        assertEquals(2, writes.get());
        scheduler.advance(600_000);
        assertEquals(2, writes.get(), "the flushed change is not written again");
    }

    /** Runs scheduled work on the test thread, in due order, against a clock the test moves. */
    private static final class ManualScheduler implements AsyncSaver.Scheduler {
        private final List<Entry> queue = new ArrayList<>();
        private long nowMs;

        long now() {
            return nowMs;
        }

        boolean idle() {
            return queue.isEmpty();
        }

        long delayOfNext() {
            return next(Long.MAX_VALUE).dueMs - nowMs;
        }

        @Override
        public Runnable schedule(Runnable task, long delayMs) {
            Entry entry = new Entry(task, nowMs + delayMs);
            queue.add(entry);
            return () -> queue.remove(entry);
        }

        void runNext() {
            Entry entry = next(Long.MAX_VALUE);
            queue.remove(entry);
            nowMs = Math.max(nowMs, entry.dueMs);
            entry.task.run();
        }

        void advance(long millis) {
            long target = nowMs + millis;
            for (Entry entry = next(target); entry != null; entry = next(target)) {
                queue.remove(entry);
                nowMs = Math.max(nowMs, entry.dueMs);
                entry.task.run();
            }
            nowMs = target;
        }

        private Entry next(long dueByMs) {
            Entry next = null;
            for (Entry entry : queue) {
                if (entry.dueMs <= dueByMs && (next == null || entry.dueMs < next.dueMs)) next = entry;
            }
            return next;
        }

        private static final class Entry {
            final Runnable task;
            final long dueMs;

            Entry(Runnable task, long dueMs) {
                this.task = task;
                this.dueMs = dueMs;
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
