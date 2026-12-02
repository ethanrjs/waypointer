package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.MinecraftAccountLinker;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * One update of an already published route (new details, new waypoints or both). It goes
 * through the same upload and catalog review as a first publish, so it reports the same phases;
 * a retry gets a new attempt token so a late signal from an earlier request cannot move it.
 */
final class CatalogUpdateSession {
    @FunctionalInterface
    interface Operation {
        CompletableFuture<CatalogPublication> run(MinecraftAccountLinker.Progress progress, Runnable bodySent);
    }

    record State(CatalogPublishSession.Phase phase, boolean bodySent, Throwable failure,
                 CatalogPublication result, long attempt) {
        boolean busy() {
            return phase.busy();
        }
    }

    private final Operation operation;
    private Consumer<State> listener = ignored -> { };
    private CatalogPublishSession.Phase phase = CatalogPublishSession.Phase.IDLE;
    private boolean bodySent;
    private Throwable failure;
    private CatalogPublication result;
    private long attempt;

    CatalogUpdateSession(Operation operation) {
        this.operation = Objects.requireNonNull(operation, "operation");
    }

    void setListener(Consumer<State> listener) {
        this.listener = listener == null ? ignored -> { } : listener;
    }

    synchronized State state() {
        return new State(phase, bodySent, failure, result, attempt);
    }

    /** Starts (or retries) the update; ignored while one is running or after it succeeded. */
    void start() {
        long token;
        synchronized (this) {
            if (phase.busy() || phase == CatalogPublishSession.Phase.SUCCEEDED) return;
            token = ++attempt;
            phase = CatalogPublishSession.Phase.PUBLISHING;
            bodySent = false;
            failure = null;
            result = null;
        }
        notifyListener();
        CompletableFuture<CatalogPublication> running;
        try {
            running = operation.run(active -> verifying(token, active), () -> sent(token));
        } catch (RuntimeException thrown) {
            running = CompletableFuture.failedFuture(thrown);
        }
        running.whenComplete((updated, thrown) -> finish(token, updated, thrown));
    }

    private void verifying(long token, boolean active) {
        synchronized (this) {
            if (token != attempt || !phase.busy()) return;
            if (active) {
                phase = CatalogPublishSession.Phase.VERIFYING_ACCOUNT;
                bodySent = false;
            } else if (phase == CatalogPublishSession.Phase.VERIFYING_ACCOUNT) {
                phase = CatalogPublishSession.Phase.PUBLISHING;
            } else {
                return;
            }
        }
        notifyListener();
    }

    private void sent(long token) {
        synchronized (this) {
            if (token != attempt || phase != CatalogPublishSession.Phase.PUBLISHING) return;
            bodySent = true;
            phase = CatalogPublishSession.Phase.AWAITING_REVIEW;
        }
        notifyListener();
    }

    private void finish(long token, CatalogPublication updated, Throwable thrown) {
        synchronized (this) {
            if (token != attempt || !phase.busy()) return;
            if (thrown != null) {
                phase = CatalogPublishSession.Phase.FAILED;
                failure = thrown;
            } else {
                phase = CatalogPublishSession.Phase.SUCCEEDED;
                result = updated;
            }
        }
        notifyListener();
    }

    /** The progress page's main button, chosen the same way as after a first publish. */
    static RoutePublishFlow.Primary primary(State state) {
        if (state == null || state.phase() == CatalogPublishSession.Phase.IDLE) {
            return RoutePublishFlow.Primary.PUBLISH;
        }
        if (state.busy()) return RoutePublishFlow.Primary.BUSY;
        if (state.phase() == CatalogPublishSession.Phase.SUCCEEDED) return RoutePublishFlow.Primary.DONE;
        return switch (RoutePublishFlow.recovery(state.failure())) {
            case RETRY -> RoutePublishFlow.Primary.RETRY;
            case EDIT_DETAILS -> RoutePublishFlow.Primary.EDIT_DETAILS;
            case CHANGE_VISIBILITY -> RoutePublishFlow.Primary.CHANGE_VISIBILITY;
            case NONE -> RoutePublishFlow.Primary.DONE;
        };
    }

    /** Going back is blocked mid-request, and pointless once the new version exists. */
    static boolean canGoBack(State state) {
        return state == null || (!state.busy() && state.phase() != CatalogPublishSession.Phase.SUCCEEDED);
    }

    private void notifyListener() {
        listener.accept(state());
    }
}
