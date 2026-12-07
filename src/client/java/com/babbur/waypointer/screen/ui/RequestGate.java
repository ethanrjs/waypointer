package com.babbur.waypointer.screen.ui;

/**
 * The one way screens guard asynchronous results.
 *
 * <p>A request takes a ticket before it starts. When the result arrives on the client thread, it updates
 * the screen only if {@link #accepts(long)} still holds: the screen is shown and nothing newer superseded
 * the request. Data that outlives the screen (a model, a cache) may be updated regardless; only widget and
 * status updates go through the gate. A screen with several independent kinds of request keeps one gate
 * per kind, so a new search does not cancel an install.
 */
public final class RequestGate {
    private long generation;
    private boolean active;

    /** Called from {@code init()}. Keeps outstanding tickets valid so a resize does not drop results. */
    public void activate() {
        active = true;
    }

    /** Called from {@code removed()}. Invalidates every outstanding ticket. */
    public void deactivate() {
        active = false;
        generation++;
    }

    public boolean active() {
        return active;
    }

    /** Starts a request that supersedes every earlier one. */
    public long next() {
        return ++generation;
    }

    /** The ticket for a request that should not supersede earlier ones. */
    public long current() {
        return generation;
    }

    /** Supersedes every outstanding ticket without starting a request. */
    public void invalidate() {
        generation++;
    }

    public boolean accepts(long ticket) {
        return active && ticket == generation;
    }
}
