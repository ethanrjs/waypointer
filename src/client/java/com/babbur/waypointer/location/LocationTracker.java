package com.babbur.waypointer.location;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Zone;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

/**
 * Feeds the zone the player is in to the route manager: Hypixel's location packets, refined and
 * backed up by the sidebar and tab list, and the private-world zone in singleplayer.
 */
public final class LocationTracker {
    private static LocationTracker installed;
    /** The zone a singleplayer world counts as; a benchmark may stand in another one. */
    private static volatile Zone singleplayerZone = Zone.PRIVATE_WORLD;

    private final ActiveGroupManager manager;
    private HypixelApiZoneSource source;

    public LocationTracker(ActiveGroupManager manager) {
        this.manager = manager;
    }

    public void install() {
        installed = this;
        source = new HypixelApiZoneSource();
        Waypointer.LOGGER.info("Location: using Hypixel Mod API with scoreboard fallback");
        source.register(manager::onZoneChanged);
        ClientTickEvents.END_CLIENT_TICK.register(this::detectPrivateWorld);
    }

    /** Makes singleplayer worlds count as {@code zone}, so a local benchmark sees that zone's routes. */
    public static void overrideSingleplayerZone(Zone zone) {
        singleplayerZone = zone == null ? Zone.PRIVATE_WORLD : zone;
    }

    private void detectPrivateWorld(Minecraft minecraft) {
        Zone current = manager.locationZone();
        manager.onZoneChanged(zoneAfterPrivateWorldCheck(
                current, minecraft.level != null, minecraft.getCurrentServer() != null,
                source.isAwaitingWorld()));
    }

    static Zone zoneAfterPrivateWorldCheck(Zone current, boolean worldLoaded, boolean remoteServer) {
        return zoneAfterPrivateWorldCheck(current, worldLoaded, remoteServer, false);
    }

    /**
     * {@code awaitingWorld}: a location packet arrived before the world it describes loaded. Its
     * zone is kept meanwhile, since the source reports it only once.
     */
    static Zone zoneAfterPrivateWorldCheck(Zone current, boolean worldLoaded, boolean remoteServer,
                                           boolean awaitingWorld) {
        if (!worldLoaded) return remoteServer && awaitingWorld ? current : null;
        if (!remoteServer) return singleplayerZone;
        return Zone.PRIVATE_WORLD.equals(current) ? null : current;
    }

    public static String debugLine() {
        if (installed == null || installed.source == null) return "not installed";
        return installed.source.detectionState();
    }
}
