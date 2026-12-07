package com.babbur.waypointer.catalog;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Where catalog work that blocks runs: signing, the Mojang profile and key fetches, and the
 * publisher files with their cross-instance locks. Each of those has its own timeout; keeping
 * them here keeps them off {@code ForkJoinPool.commonPool()}, which the game and other mods share.
 */
public final class CatalogWorker {
    private static final int THREADS = 2;
    private static final long IDLE_SECONDS = 30;
    private static final Executor EXECUTOR = create();

    private CatalogWorker() {
    }

    public static Executor executor() {
        return EXECUTOR;
    }

    private static Executor create() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(THREADS, THREADS, IDLE_SECONDS, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "Waypointer catalog");
                    thread.setDaemon(true);
                    return thread;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
