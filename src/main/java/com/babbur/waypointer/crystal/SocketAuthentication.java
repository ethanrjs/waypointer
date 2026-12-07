package com.babbur.waypointer.crystal;

import java.util.Locale;

/** How far a structure-sharing socket got with signing in, for the debug report. */
public enum SocketAuthentication {
    /** The socket needs no sign-in (the Waypointer relay). */
    NOT_REQUIRED,
    NONE,
    PENDING,
    COMPLETED,
    READY,
    REFRESH_DUE;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
