package com.babbur.waypointer;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.dungeon.config.DungeonConfig;

/** Client services for unit tests: a manager and configs, nothing that needs a running game. */
public final class TestServices {
    private TestServices() {}

    public static ClientServices of(ActiveGroupManager manager, WaypointerConfig config) {
        return new ClientServices(config, new DungeonConfig(), manager, null, null, null, null, null, null, null, null);
    }
}
