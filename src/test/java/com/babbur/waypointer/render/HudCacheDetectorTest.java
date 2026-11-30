package com.babbur.waypointer.render;

import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudCacheDetectorTest {

    private long now;

    @Test
    void findsACachedHudAtAnyUsualFrameRate() {
        for (int fps : new int[]{40, 60, 144, 300}) {
            for (int hudFps : new int[]{10, 20, 30}) {
                HudCacheDetector detector = new HudCacheDetector();
                int f = fps, h = hudFps;
                run(detector, fps, 5, frame -> (long) frame * h / f != (long) (frame - 1) * h / f);
                assertTrue(detector.detected(), fps + " fps, HUD " + hudFps);
            }
        }
    }

    @Test
    void ordinaryHudsAreNotCaching() {
        HudCacheDetector everyFrame = new HudCacheDetector();
        run(everyFrame, 144, 30, frame -> true);
        assertFalse(everyFrame.detected());

        HudCacheDetector toggledOff = new HudCacheDetector();
        run(toggledOff, 144, 30, frame -> (frame / 100) % 2 == 0);
        assertFalse(toggledOff.detected(), "F1 pressed over and over");

        HudCacheDetector neverDrawn = new HudCacheDetector();
        run(neverDrawn, 144, 30, frame -> false);
        assertFalse(neverDrawn.detected(), "HUD hidden");

        HudCacheDetector rareHitch = new HudCacheDetector();
        run(rareHitch, 144, 30, frame -> frame % 29 != 0);
        assertFalse(rareHitch.detected());
    }

    @Test
    void clearsOnlyAfterALongUncachedStretch() {
        HudCacheDetector detector = new HudCacheDetector();
        run(detector, 144, 5, frame -> frame % 7 == 0);
        assertTrue(detector.detected());
        run(detector, 144, 5, frame -> true);
        assertTrue(detector.detected());
        run(detector, 144, 30, frame -> false);
        assertTrue(detector.detected(), "a hidden HUD says nothing");
        run(detector, 144, 25, frame -> true);
        assertFalse(detector.detected());
    }

    private void run(HudCacheDetector detector, int fps, int seconds, IntPredicate redrew) {
        for (int frame = 1; frame <= fps * seconds; frame++) {
            now += 1_000_000_000L / fps;
            detector.frame(now, redrew.test(frame));
        }
    }
}
