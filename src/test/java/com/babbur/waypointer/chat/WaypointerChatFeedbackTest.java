package com.babbur.waypointer.chat;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointerChatFeedbackTest {

    private final AtomicLong now = new AtomicLong();
    private final WaypointerChatFeedback.Log log = new WaypointerChatFeedback.Log(now::get);

    @Test
    void everyDetectorSkipsTheSameFeedbackLine() {
        Component feedback = Component.literal("Added waypoint 0 at 100, 64, 200");

        assertSame(feedback, log.remember(feedback));
        assertTrue(log.isSuppressed(feedback), "the chat coordinate detector");
        assertTrue(log.isSuppressed(feedback), "the Crystal Hollows tracker, asking second");
        assertTrue(log.isSuppressed(Component.literal("Added waypoint 0 at 100, 64, 200")),
                "a copy another mod rebuilt on the way");
    }

    @Test
    void theMarkRunsOutAfterTwoSeconds() {
        Component feedback = Component.literal("Focused 1, 2, 3");
        log.remember(feedback);

        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1_999));
        assertTrue(log.isSuppressed(feedback));
        now.addAndGet(TimeUnit.MILLISECONDS.toNanos(1));
        assertFalse(log.isSuppressed(feedback));
    }

    @Test
    void theMarkLastsItsTwoSecondsAcrossAClockWrap() {
        now.set(Long.MAX_VALUE - TimeUnit.SECONDS.toNanos(1));
        Component feedback = Component.literal("Focused 1, 2, 3");
        log.remember(feedback);

        assertTrue(log.isSuppressed(feedback));
        now.addAndGet(TimeUnit.SECONDS.toNanos(2));
        assertFalse(log.isSuppressed(feedback));
    }

    @Test
    void unrelatedLinesStillReachTheDetectors() {
        log.remember(Component.literal("Added waypoint 0 at 100, 64, 200"));

        assertFalse(log.isSuppressed(Component.literal("Player: meet at 100, 64, 200")));
        assertFalse(log.isSuppressed(Component.empty()));
        assertFalse(log.isSuppressed(null));
    }
}
