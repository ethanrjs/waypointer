package com.babbur.waypointer.crystal;

import java.util.Locale;

/** Where a structure-sharing socket (the Waypointer relay or Skyblocker's) stands, for the debug report. */
public enum SocketStatus {
    NOT_INSTALLED,
    DISABLED,
    DEFERRED_TO_SKYBLOCKER,
    /** The Skyblocker socket policy lets the socket run. */
    ALLOWED,
    REMOTELY_DISABLED,
    POLICY_UNAVAILABLE,
    POLICY_EXPIRED,
    DENIED,
    IDLE,
    AUTHENTICATING,
    CONNECTING,
    CONNECTED,
    SUBSCRIBING,
    SUBSCRIBED,
    BACKOFF,
    DISCONNECTED;

    /** The status as the report and logs spell it, such as {@code policy_expired}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
