package com.babbur.waypointer.progression;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.SequenceVisibility;

/**
 * The settings that decide how a route moves on when the player reaches, interacts with or mines
 * a waypoint.
 *
 * @param restartWhenComplete   a finished route starts over (never a dungeon room route)
 * @param skipAhead             reaching a later waypoint moves the route to it; for a whole route
 *                              this is the global setting and the route's own must agree
 * @param skipOnlyVisible       skip ahead only to waypoints that are shown
 * @param hideReachedStatic     static routes hide reached waypoints until every one is reached
 * @param visibility            which sequence waypoints are shown
 * @param allowBackwardProgress stepping back onto an earlier waypoint moves the route back
 */
public record ProgressRules(boolean restartWhenComplete,
                            boolean skipAhead,
                            boolean skipOnlyVisible,
                            boolean hideReachedStatic,
                            SequenceVisibility visibility,
                            boolean allowBackwardProgress) {

    /** No restart, skip ahead on, no step back: what a route does with no settings applied. */
    public static final ProgressRules DEFAULT = new ProgressRules(
            false, true, false, false, SequenceVisibility.DEFAULT, false);

    public ProgressRules {
        if (visibility == null) visibility = SequenceVisibility.DEFAULT;
    }

    static ProgressRules of(WaypointerConfig config) {
        return new ProgressRules(
                config.restartRouteWhenComplete(),
                config.skipAheadMechanicEnabled(),
                config.skipAheadOnlyVisibleWaypoints(),
                config.hideReachedStaticWaypointsUntilCycleComplete(),
                config.sequenceVisibility(),
                config.allowBackwardProgress());
    }

    public ProgressRules withRestartWhenComplete(boolean on) {
        return new ProgressRules(on, skipAhead, skipOnlyVisible, hideReachedStatic, visibility, allowBackwardProgress);
    }

    public ProgressRules withSkipAhead(boolean on) {
        return new ProgressRules(restartWhenComplete, on, skipOnlyVisible, hideReachedStatic, visibility, allowBackwardProgress);
    }

    public ProgressRules withSkipOnlyVisible(boolean on) {
        return new ProgressRules(restartWhenComplete, skipAhead, on, hideReachedStatic, visibility, allowBackwardProgress);
    }

    public ProgressRules withHideReachedStatic(boolean on) {
        return new ProgressRules(restartWhenComplete, skipAhead, skipOnlyVisible, on, visibility, allowBackwardProgress);
    }

    public ProgressRules withVisibility(SequenceVisibility shown) {
        return new ProgressRules(restartWhenComplete, skipAhead, skipOnlyVisible, hideReachedStatic, shown, allowBackwardProgress);
    }

    public ProgressRules withAllowBackwardProgress(boolean on) {
        return new ProgressRules(restartWhenComplete, skipAhead, skipOnlyVisible, hideReachedStatic, visibility, on);
    }
}
