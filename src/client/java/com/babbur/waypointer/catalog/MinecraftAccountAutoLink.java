package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;

/**
 * Verifies the signed-in Minecraft account with the catalog in the background, so a player never
 * has to do it by hand: at startup for players who already publish (their routes and name move to
 * the account without opening anything), and whenever a publishing screen opens.
 */
public final class MinecraftAccountAutoLink {
    public enum State { IDLE, RUNNING, LINKED, ACCOUNT_REQUIRED, FAILED }

    private static volatile State state = State.IDLE;
    private static CompletableFuture<Void> running;
    private static boolean runningForPublishing;
    private static boolean publishingQueued;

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
        if (running != null && !running.isDone()) {
            // The startup check skips players who have not published; a publishing screen that
            // opens while it runs still gets its own check afterwards.
            if (publishing && !runningForPublishing) publishingQueued = true;
            return;
        }
        runningForPublishing = publishing;
        // Nothing here waits on the link: the worker threads stay free for the link's own steps.
        running = CompletableFuture.supplyAsync(() -> begin(publishing), CatalogWorker.executor())
                .thenCompose(link -> link)
                .handle((ignored, failure) -> {
                    if (failure != null) {
                        MinecraftLinkException cause = MinecraftAccountLinker.translate(failure);
                        state = stateFor(cause.reason());
                        Waypointer.LOGGER.info("Minecraft account verification did not complete: {}",
                                cause.reason());
                    }
                    return null;
                });
        running.thenRun(MinecraftAccountAutoLink::startQueued);
    }

    private static synchronized void startQueued() {
        if (!publishingQueued) return;
        publishingQueued = false;
        start(true);
    }

    /** Starts a link if one is wanted; the returned future completes when it is done. */
    private static CompletableFuture<Void> begin(boolean publishing) {
        PublisherIdentityStore store = PublisherIdentityStore.defaultLocation();
        boolean exists = Files.isRegularFile(store.file());
        if (!publishing && !exists) return CompletableFuture.completedFuture(null);
        PublisherIdentity identity = exists ? store.load() : store.loadOrCreate();
        if (!wanted(publishing, identity)) return CompletableFuture.completedFuture(null);
        MinecraftAccountLinker linker = MinecraftAccountLinker.production(
                RouteCatalogClient.production(), store, CatalogPublicationRegistry.defaultLocation());
        if (!linker.needsLink(identity)) {
            state = State.LINKED;
            return CompletableFuture.completedFuture(null);
        }
        state = State.RUNNING;
        return linker.link(identity, null).thenAccept(linked -> state = State.LINKED);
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
