package com.babbur.waypointer;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;

/** The running client's services, optionally pointed at a scratch manager or config. */
public final class GameTestServices {
    private GameTestServices() {}

    public static ClientServices live() {
        return WaypointerClient.services();
    }

    public static ClientServices of(WaypointerConfig config) {
        return live().withConfig(config);
    }

    public static ClientServices of(ActiveGroupManager manager, WaypointerConfig config) {
        return live().withManager(manager).withConfig(config);
    }
}
