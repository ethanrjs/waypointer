package com.babbur.waypointer;

import com.babbur.waypointer.api.WaypointerApi;
import com.babbur.waypointer.chat.ChatImportDetector;
import com.babbur.waypointer.config.Storage;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.crystal.CrystalHollowsTracker;
import com.babbur.waypointer.crystal.WishingCompassController;
import com.babbur.waypointer.dungeon.DungeonStateTracker;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.input.WaypointRepositionMode;
import com.babbur.waypointer.input.WaypointerKeybinds;

/**
 * The client's long-lived objects, built once by {@link WaypointerClient} and handed to the
 * commands and screens that need more than a manager and a config.
 */
public record ClientServices(WaypointerConfig config, DungeonConfig dungeonConfig, ActiveGroupManager manager,
                             Storage storage, WaypointerApi api, DungeonStateTracker dungeonTracker,
                             CrystalHollowsTracker crystalHollowsTracker,
                             WishingCompassController crystalHollowsCompass,
                             WaypointRepositionMode repositionMode, WaypointerKeybinds keybinds,
                             ChatImportDetector chatImportDetector) {

    /** The same services editing another route list (game tests use scratch managers). */
    public ClientServices withManager(ActiveGroupManager otherManager) {
        return new ClientServices(config, dungeonConfig, otherManager, storage, api, dungeonTracker,
                crystalHollowsTracker, crystalHollowsCompass, repositionMode, keybinds, chatImportDetector);
    }

    /** The same services with another config (game tests use scratch configs). */
    public ClientServices withConfig(WaypointerConfig otherConfig) {
        return new ClientServices(otherConfig, dungeonConfig, manager, storage, api, dungeonTracker,
                crystalHollowsTracker, crystalHollowsCompass, repositionMode, keybinds, chatImportDetector);
    }
}
