package com.babbur.waypointer.chat;

import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Lines the mod puts in chat itself, so its chat detectors do not read them as player chat.
 * Every detector asks {@link #isSuppressed}; asking does not use the mark up, so the chat
 * coordinate detector and the Crystal Hollows tracker both skip the same line.
 */
public final class WaypointerChatFeedback {

    private static final Log SHARED = new Log(System::nanoTime);

    private WaypointerChatFeedback() {
    }

    /** Marks a message the mod is about to show; returns it unchanged. */
    public static Component suppress(Component message) {
        return SHARED.remember(message);
    }

    /** Whether a received line is one the mod showed in the last two seconds. */
    public static boolean isSuppressed(Component message) {
        return SHARED.isSuppressed(message);
    }

    /**
     * The marked lines. A line the mod shows reaches the chat events in the same call, as the same
     * object; the text is compared too in case another mod rebuilt the message on the way.
     */
    static final class Log {
        private static final int MAX_REMEMBERED = 32;
        private static final long TTL_NANOS = TimeUnit.SECONDS.toNanos(2);

        private final ArrayDeque<Entry> entries = new ArrayDeque<>();
        private final LongSupplier clock;

        Log(LongSupplier clock) {
            this.clock = clock;
        }

        synchronized Component remember(Component message) {
            if (message == null) return null;
            String text = message.getString();
            if (text.isEmpty()) return message;
            long now = clock.getAsLong();
            prune(now);
            if (entries.size() >= MAX_REMEMBERED) entries.removeFirst();
            entries.addLast(new Entry(message, text, now + TTL_NANOS));
            return message;
        }

        synchronized boolean isSuppressed(Component message) {
            if (message == null) return false;
            prune(clock.getAsLong());
            // Nearly every chat line arrives with nothing marked: no need to flatten it.
            if (entries.isEmpty()) return false;
            for (Entry entry : entries) {
                if (entry.message() == message) return true;
            }
            String text = message.getString();
            if (text.isEmpty()) return false;
            for (Entry entry : entries) {
                if (text.equals(entry.text())) return true;
            }
            return false;
        }

        private void prune(long now) {
            for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
                // Compared by difference: nanoTime values may wrap.
                if (it.next().expiresAtNanos() - now <= 0) it.remove();
            }
        }

        private record Entry(Component message, String text, long expiresAtNanos) {
        }
    }
}
