package com.babbur.waypointer.mineshaft;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.DungeonItemIdentity;
import com.babbur.waypointer.location.TabListTexts;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Frozen Corpse waypoints in Glacite Mineshafts (issue #204): faint markers on every spot a
 * Lapis, Tungsten or Umber corpse can spawn, blue ones on corpses that are actually there. The
 * markers are a runtime-only static group: shown, never saved, shared or progressed.
 */
public final class FrozenCorpseController {

    public static final String GROUP_ID = "mineshaft:frozen_corpses";
    private static final int SCAN_INTERVAL_TICKS = 5;
    private static final int POSSIBLE_COLOR = 0x9A9A9A;
    private static final int FOUND_COLOR = 0x3D8BFF;
    /** Faint enough that a mineshaft full of maybes does not flood the screen. */
    static final WaypointStyle POSSIBLE_STYLE = WaypointStyle.EMPTY
            .with("beaconOpacity", 0.18)
            .with("waypointOutlineOpacity", 0.3)
            .with("labelOpacity", 0.35)
            .with("showTracer", false)
            .with("showWaypointDistances", false);

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final FrozenCorpseTracker tracker = new FrozenCorpseTracker();
    private Object level;
    private String zoneId;
    private List<FrozenCorpseTracker.Marker> shown = List.of();
    private int ticks;

    public FrozenCorpseController(ActiveGroupManager manager, WaypointerConfig config) {
        this.manager = manager;
        this.config = config;
    }

    public static boolean isCorpseGroup(WaypointGroup group) {
        return group != null && group.runtimeOnly() && GROUP_ID.equals(group.id());
    }

    public void install() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> clear());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft client) {
        Zone zone = manager.currentZone();
        String layout = zone == null ? null : Zone.mineshaftLayoutCode(zone.id());
        if (!config.mineshaftCorpseWaypoints() || client.player == null || client.level == null
                || layout == null) {
            if (tracker.layout() != null || !shown.isEmpty()) clear();
            return;
        }
        // Every mineshaft is a fresh instance, even one with the same layout as the last.
        if (client.level != level || !Objects.equals(zoneId, zone.id())) {
            level = client.level;
            zoneId = zone.id();
            tracker.reset(layout, FrozenCorpseSpots.forLayout(layout));
            ticks = 0;
            show(tracker.markers());
        }
        if (++ticks % SCAN_INTERVAL_TICKS != 0) return;
        boolean changed = tracker.tick(client.player.getX(), client.player.getEyeY(), client.player.getZ(),
                SCAN_INTERVAL_TICKS, sightings(client), spawned(client));
        if (changed) show(tracker.markers());
    }

    private static List<FrozenCorpseTracker.Sighting> sightings(Minecraft client) {
        List<FrozenCorpseTracker.Sighting> out = new ArrayList<>();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand stand) || stand.isInvisible()) continue;
            FrozenCorpseTracker.Type type = FrozenCorpseTracker.Type.fromHelmet(
                    DungeonItemIdentity.skyBlockId(stand.getItemBySlot(EquipmentSlot.HEAD)));
            if (type != null) out.add(new FrozenCorpseTracker.Sighting(
                    stand.getX(), stand.getY(), stand.getZ(), type));
        }
        return out;
    }

    private static Map<FrozenCorpseTracker.Type, Integer> spawned(Minecraft client) {
        List<String> names = TabListTexts.frozenCorpseNames(client);
        if (names.isEmpty()) return null;
        Map<FrozenCorpseTracker.Type, Integer> counts = new EnumMap<>(FrozenCorpseTracker.Type.class);
        for (String name : names) {
            FrozenCorpseTracker.Type type = FrozenCorpseTracker.Type.fromTabName(name);
            if (type != null) counts.merge(type, 1, Integer::sum);
        }
        return counts;
    }

    private void show(List<FrozenCorpseTracker.Marker> markers) {
        if (markers.equals(shown)) return;
        shown = markers;
        if (markers.isEmpty() || zoneId == null) {
            manager.replaceGroupsAtomically(List.of(GROUP_ID), List.of());
            return;
        }
        manager.replaceGroupsAtomically(List.of(GROUP_ID), List.of(group(zoneId, markers)));
    }

    static WaypointGroup group(String zoneId, List<FrozenCorpseTracker.Marker> markers) {
        WaypointGroup group = new WaypointGroup(GROUP_ID,
                Component.translatable("waypointer.mineshaft.corpses.group").getString(), zoneId);
        group.setRuntimeOnly(true);
        group.setEnabled(true);
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);
        group.setSkipAheadEnabled(false);
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        String possible = Component.translatable("waypointer.mineshaft.corpses.possible").getString();
        for (FrozenCorpseTracker.Marker marker : markers) {
            boolean found = marker.state() == FrozenCorpseTracker.State.FOUND;
            Waypoint waypoint = Waypoint.at(marker.x(), marker.y(), marker.z())
                    .withName(found ? Component.translatable(
                            "waypointer.mineshaft.corpses.found." + marker.type().id()).getString() : possible)
                    .withColor(found ? FOUND_COLOR : POSSIBLE_COLOR)
                    .withFlags(Waypoint.FLAG_THROUGH_WALL | Waypoint.FLAG_LOCKED_COLOR);
            group.add(found ? waypoint : waypoint.withStyleOverride(POSSIBLE_STYLE));
        }
        return group;
    }

    private void clear() {
        tracker.clear();
        level = null;
        zoneId = null;
        ticks = 0;
        if (!shown.isEmpty()) {
            shown = List.of();
            manager.replaceGroupsAtomically(List.of(GROUP_ID), List.of());
        }
    }
}
