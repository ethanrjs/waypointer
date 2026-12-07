package com.babbur.waypointer.codec;

/** The size limits every share format and importer enforces, so a share one build writes always imports. */
final class ShareLimits {

    /** Routes in one share or import. */
    static final int MAX_ROUTES = 256;
    /** Waypoints in one route. */
    static final int MAX_WAYPOINTS_PER_ROUTE = 20_000;
    /** Waypoints across every route of one share or import. */
    static final int MAX_TOTAL_WAYPOINTS = 50_000;

    private ShareLimits() {}
}
