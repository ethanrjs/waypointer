package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;

/**
 * Verifies the signed-in Minecraft account with the catalog in the background, so a player never
 * has to do it by hand: at startup for players who already publish (their routes and name move to
 * the account without opening anything), and whenever a publishing screen opens.
 */
public final class MinecraftAccountAutoLink {
    public enum State { IDLE, RUNNING, LINKED, ACCOUNT_REQUIRED, FAILED }

    private static volatile State state = State.IDLE;
    private static CompletableFuture<Void> running;

    private MinecraftAccountAutoLink() {
    }

    /** Startup: only players who have published from this installation. */
    public static void onClientStarted() {
        start(false);
    }

    /** A publishing screen opened: verify now so publishing itself has nothing left to do. */
    public static void onPublishingScreenOpened() {
        start(true);
    }

    public static State state() {
        return state;
    }

    private static synchronized void start(boolean publishing) {
        // Development and test runs have no real account and must not call the live catalog.
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        if (running != null && !running.isDone()) return;
        running = CompletableFuture.runAsync(() -> run(publishing), ForkJoinPool.commonPool());
    }

    private static void run(boolean publishing) {
        try {
            PublisherIdentityStore store = PublisherIdentityStore.defaultLocation();
            boolean exists = Files.isRegularFile(store.file());
            if (!publishing && !exists) return;
            PublisherIdentity identity = exists ? store.load() : store.loadOrCreate();
            if (!wanted(publishing, identity)) return;
            MinecraftAccountLinker linker = MinecraftAccountLinker.production(
                    RouteCatalogClient.production(), store, CatalogPublicationRegistry.defaultLocation());
            if (!linker.needsLink(identity)) {
                state = State.LINKED;
                return;
            }
            state = State.RUNNING;
            linker.link(identity, null).join();
            state = State.LINKED;
        } catch (Throwable failure) {
            MinecraftLinkException cause = MinecraftAccountLinker.translate(failure);
            state = stateFor(cause.reason());
            Waypointer.LOGGER.info("Minecraft account verification did not complete: {}", cause.reason());
        }
    }

    /**
     * Whether to verify without being asked: always when the player is about to publish, and at
     * startup only for an installation that has published before or is already linked.
     */
    static boolean wanted(boolean publishing, PublisherIdentity identity) {
        if (identity == null) return false;
        return publishing || identity.publisherName() != null || identity.minecraftLink() != null;
    }

    static State stateFor(MinecraftLinkException.Reason reason) {
        return reason == MinecraftLinkException.Reason.ACCOUNT_REQUIRED ? State.ACCOUNT_REQUIRED : State.FAILED;
    }
}
