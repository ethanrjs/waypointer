package com.babbur.waypointer.render;

/**
 * Tells from frame timing whether something redraws the HUD less often than the world (issue #195).
 * A cached HUD skips frames over and over, so its redraws are separated by many short gaps; a HUD
 * that was merely hidden for a moment leaves one long gap, and one that is off leaves no redraws.
 */
final class HudCacheDetector {

    private static final long WINDOW_NANOS = 1_000_000_000L;
    private static final int MIN_FRAMES = 12;
    private static final int MIN_REDRAWS = 3;
    private static final int MIN_GAPS = 5;
    private static final double MIN_SKIPPED = 0.15;
    private static final double MAX_SKIPPED_WHEN_CLEAR = 0.02;
    private static final int WINDOWS_TO_DETECT = 3;
    private static final int WINDOWS_TO_CLEAR = 20;

    private long windowStart;
    private int frames;
    private int redraws;
    private int gaps;
    private boolean lastFrameRedrew = true;
    private int cachedWindows;
    private int clearWindows;
    private boolean detected;
    private int lastFrames = -1;
    private int lastRedraws = -1;

    /** One frame that drew the world, and whether it also redrew the HUD. */
    void frame(long nowNanos, boolean redrew) {
        if (frames == 0) windowStart = nowNanos;
        frames++;
        if (redrew) {
            redraws++;
            if (!lastFrameRedrew) gaps++;
        }
        lastFrameRedrew = redrew;
        if (nowNanos - windowStart >= WINDOW_NANOS) endWindow();
    }

    private void endWindow() {
        lastFrames = frames;
        lastRedraws = redraws;
        double skipped = 1.0 - redraws / (double) frames;
        if (frames >= MIN_FRAMES && redraws >= MIN_REDRAWS) {
            if (gaps >= MIN_GAPS && skipped >= MIN_SKIPPED) {
                clearWindows = 0;
                if (++cachedWindows >= WINDOWS_TO_DETECT) detected = true;
            } else {
                cachedWindows = 0;
                clearWindows = skipped <= MAX_SKIPPED_WHEN_CLEAR ? clearWindows + 1 : 0;
                if (clearWindows >= WINDOWS_TO_CLEAR) detected = false;
            }
        }
        frames = 0;
        redraws = 0;
        gaps = 0;
    }

    boolean detected() {
        return detected;
    }

    /** Redraws and frames of the last full window, for the log. */
    String lastWindow() {
        return lastFrames < 0 ? "not measured yet" : lastRedraws + " redraws in " + lastFrames + " frames";
    }

    /** The last full window, for the debug report; {@code frames} is negative before the first. */
    HudCaching.Window lastWindowCounts() {
        return new HudCaching.Window(lastRedraws, lastFrames);
    }
}
