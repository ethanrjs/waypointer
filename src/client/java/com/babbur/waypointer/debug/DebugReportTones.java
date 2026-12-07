package com.babbur.waypointer.debug;

import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.crystal.SocketAuthentication;
import com.babbur.waypointer.crystal.SocketStatus;
import com.babbur.waypointer.debug.DebugReport.Tone;

/** Maps the states other classes report onto report tones, in one place. */
final class DebugReportTones {
    private DebugReportTones() {
    }

    record Labelled(String label, Tone tone) {}

    static Tone socket(SocketStatus status) {
        return switch (status) {
            case CONNECTED, SUBSCRIBED, ALLOWED -> Tone.GOOD;
            case DISABLED, IDLE, NOT_INSTALLED, DEFERRED_TO_SKYBLOCKER -> Tone.DIM;
            case CONNECTING, SUBSCRIBING, AUTHENTICATING, BACKOFF -> Tone.WARN;
            case REMOTELY_DISABLED, POLICY_UNAVAILABLE, POLICY_EXPIRED, DENIED, DISCONNECTED -> Tone.BAD;
        };
    }

    static Tone authentication(SocketAuthentication authentication) {
        return authentication == SocketAuthentication.READY ? Tone.GOOD : Tone.WARN;
    }

    static Tone timingQuality(ServerTickEstimator.Quality quality) {
        return switch (quality) {
            case STABLE -> Tone.GOOD;
            case UNAVAILABLE, STALE -> Tone.BAD;
            case FROZEN, WARMING_UP, UNCERTAIN, PROVISIONAL -> Tone.WARN;
        };
    }

    /** An identity file without a valid key. */
    static Tone identityState(PublisherIdentityStore.FileState state) {
        return state == PublisherIdentityStore.FileState.UNREADABLE ? Tone.BAD : Tone.WARN;
    }

    static Labelled identityComparison(PublisherIdentityStore.Comparison comparison) {
        return switch (comparison) {
            case DIFFERENT_KEYS -> new Labelled("Identity mismatch", Tone.BAD);
            case SAME_KEY_DIFFERENT_NAMES -> new Labelled("Same key; different names", Tone.WARN);
            case MATCH -> new Labelled("Match", Tone.GOOD);
            case UNAVAILABLE -> new Labelled("Unavailable", Tone.WARN);
        };
    }
}
