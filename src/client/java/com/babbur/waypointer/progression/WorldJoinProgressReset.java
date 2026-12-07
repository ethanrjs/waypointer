package com.babbur.waypointer.progression;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

public final class WorldJoinProgressReset {

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;

    public WorldJoinProgressReset(ActiveGroupManager manager, WaypointerConfig config) {
        this.manager = manager;
        this.config = config;
    }

    public void install() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            boolean resetProgress = config.resetProgressOnWorldJoin();
            boolean savedProgressMoved = resetForWorldJoin(manager, resetProgress);
            if (!resetProgress) return;
            // Only a saved route that actually moved is worth writing the route file for.
            if (savedProgressMoved) manager.fireDataChanged();
            else manager.fireTransientDataChanged();
        });
    }

    /** Resets every route's progress; returns whether the saved position of a saved route changed. */
    static boolean resetForWorldJoin(ActiveGroupManager manager, boolean resetProgress) {
        if (!resetProgress) return false;
        boolean savedProgressMoved = false;
        for (WaypointGroup group : manager.allGroups()) {
            int before = group.currentIndex();
            group.resetProgress();
            if (group.currentIndex() != before && !group.temp() && !group.runtimeOnly()) {
                savedProgressMoved = true;
            }
        }
        return savedProgressMoved;
    }
}
