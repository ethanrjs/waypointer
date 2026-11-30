package com.babbur.waypointer.input;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.SequenceVisibility;
import net.minecraft.network.chat.Component;

/** Changes how many sequence waypoints show without opening settings (issue #200). */
public final class SequenceVisibilityControls {

    private SequenceVisibilityControls() {}

    /** Steps the next count through 0-32 then All, and returns what to tell the player. */
    static Component stepNext(WaypointerConfig config, int step) {
        int count = Math.clamp(config.sequenceNextWaypointCount() + step, 0, SequenceVisibility.ALL);
        config.setSequenceNextWaypointCount(count);
        return message(true, count);
    }

    public static Component message(boolean next, int count) {
        Component shown = count == SequenceVisibility.ALL
                ? Component.translatable("waypointer.settings.value.all")
                : Component.literal(Integer.toString(count));
        return Component.translatable(next
                ? "waypointer.visible.next" : "waypointer.visible.previous", shown);
    }
}
