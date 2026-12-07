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
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
    /** A corpse farther than this is not identified even in plain view (no long-range scanning). */
    private static final double MAX_SIGHT_DISTANCE = 48.0;
    private static final int POSSIBLE_COLOR = 0x9A9A9A;
    private static final int LAPIS_COLOR = 0x3D8BFF;
    /** Used until the tab list shows the type's own colour. */
    private static final int TUNGSTEN_COLOR = 0xAAAAAA;
    private static final int UMBER_COLOR = 0xFFAA00;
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
    // Reading a helmet's SkyBlock id copies its NBT: each stand's answer is kept until its helmet
    // data changes.
    private Map<Integer, Helmet> helmets = new HashMap<>();
    private int ticks;
    private Map<FrozenCorpseTracker.Type, Integer> typeColors = Map.of();

    private record Helmet(CustomData data, FrozenCorpseTracker.Type type) {}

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
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            onClicked(world, entity);
            return InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            onClicked(world, entity);
            return InteractionResult.PASS;
        });
    }

    /** Clicking a corpse (to loot it) removes its marker. Only reads the click; never changes it. */
    private void onClicked(Level world, Entity entity) {
        if (!world.isClientSide() || tracker.layout() == null) return;
        if (!(entity instanceof ArmorStand stand)) return;
        FrozenCorpseTracker.Type type = FrozenCorpseTracker.Type.fromHelmet(DungeonItemIdentity.skyBlockId(
                DungeonItemIdentity.customDataOf(stand.getItemBySlot(EquipmentSlot.HEAD))));
        if (type == null) return;
        if (tracker.looted(new FrozenCorpseTracker.Sighting(stand.getX(), stand.getY(), stand.getZ(), type))) {
            show(tracker.markers());
        }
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
            helmets = new HashMap<>();
            ticks = 0;
            show(tracker.markers());
        }
        if (++ticks % SCAN_INTERVAL_TICKS != 0) return;
        Vec3 eye = client.player.getEyePosition();
        boolean changed = tracker.tick(client.player.getX(), client.player.getEyeY(), client.player.getZ(),
                SCAN_INTERVAL_TICKS, sightings(client, eye), spawned(client),
                (x, y, z) -> canSeeSpot(client, eye, x, y, z));
        Map<FrozenCorpseTracker.Type, Integer> colors = tabColors(client);
        if (!colors.equals(typeColors)) {
            typeColors = colors;
            changed = true;
            shown = List.of();
        }
        if (changed) show(tracker.markers());
    }

    /**
     * Corpses the player can actually see. The server sends corpse entities through walls, so
     * a corpse only counts once a straight line from the eye reaches it without crossing a
     * block; anything else would reveal hidden corpses.
     */
    private List<FrozenCorpseTracker.Sighting> sightings(Minecraft client, Vec3 eye) {
        List<FrozenCorpseTracker.Sighting> out = new ArrayList<>();
        Map<Integer, Helmet> seen = new HashMap<>();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand stand) || stand.isInvisible()) continue;
            CustomData data = DungeonItemIdentity.customDataOf(stand.getItemBySlot(EquipmentSlot.HEAD));
            if (data == null) continue;
            Helmet helmet = helmets.get(stand.getId());
            if (helmet == null || helmet.data() != data) {
                helmet = new Helmet(data, FrozenCorpseTracker.Type.fromHelmet(DungeonItemIdentity.skyBlockId(data)));
            }
            seen.put(stand.getId(), helmet);
            if (helmet.type() == null || !inSight(client, eye, stand)) continue;
            out.add(new FrozenCorpseTracker.Sighting(stand.getX(), stand.getY(), stand.getZ(), helmet.type()));
        }
        helmets = seen;
        return out;
    }

    /** Whether any of the stand's head, middle or feet is in direct line of sight. */
    private static boolean inSight(Minecraft client, Vec3 eye, ArmorStand stand) {
        if (eye.distanceToSqr(stand.position()) > MAX_SIGHT_DISTANCE * MAX_SIGHT_DISTANCE) return false;
        double height = stand.getBbHeight();
        return clear(client, eye, new Vec3(stand.getX(), stand.getY() + height * 0.9, stand.getZ()))
                || clear(client, eye, new Vec3(stand.getX(), stand.getY() + height * 0.5, stand.getZ()))
                || clear(client, eye, new Vec3(stand.getX(), stand.getY() + 0.1, stand.getZ()));
    }

    /** Whether the player can see into a spot's block or the one above it (where a corpse stands). */
    private static boolean canSeeSpot(Minecraft client, Vec3 eye, int x, int y, int z) {
        return clear(client, eye, new Vec3(x + 0.5, y + 0.5, z + 0.5))
                || clear(client, eye, new Vec3(x + 0.5, y + 1.5, z + 0.5));
    }

    /**
     * Whether a straight line between two points crosses no block the player can't see through.
     * Glass, ice, panes and bars are see-through (you can see a corpse behind them); every other
     * block blocks the line wherever its shape is.
     */
    private static boolean clear(Minecraft client, Vec3 from, Vec3 to) {
        ClientLevel world = client.level;
        Boolean blocked = BlockGetter.traverseBlocks(from, to, world, (level, pos) -> {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || seeThrough(state)) return null;
            VoxelShape shape = state.getCollisionShape(level, pos, CollisionContext.empty());
            return shape.isEmpty() || shape.clip(from, to, pos) == null ? null : Boolean.TRUE;
        }, level -> Boolean.FALSE);
        return !blocked;
    }

    private static boolean seeThrough(BlockState state) {
        Block block = state.getBlock();
        return block instanceof HalfTransparentBlock || block instanceof IronBarsBlock;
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
        manager.replaceGroupsAtomically(List.of(GROUP_ID), List.of(group(zoneId, markers, typeColors)));
    }

    /** Tungsten and Umber take their tab list colour; Lapis keeps its own blue. */
    private static Map<FrozenCorpseTracker.Type, Integer> tabColors(Minecraft client) {
        Map<String, Integer> byName = TabListTexts.frozenCorpseColors(client);
        if (byName.isEmpty()) return Map.of();
        Map<FrozenCorpseTracker.Type, Integer> colors = new EnumMap<>(FrozenCorpseTracker.Type.class);
        for (FrozenCorpseTracker.Type type : FrozenCorpseTracker.Type.values()) {
            if (type == FrozenCorpseTracker.Type.LAPIS) continue;
            Integer color = byName.get(type.tabName.toLowerCase(Locale.ROOT));
            // White is the tab list's default, not the type's colour.
            if (color != null && (color & 0xFFFFFF) != 0xFFFFFF) colors.put(type, color & 0xFFFFFF);
        }
        return colors;
    }

    static int foundColor(FrozenCorpseTracker.Type type, Map<FrozenCorpseTracker.Type, Integer> tabColors) {
        Integer fromTab = tabColors.get(type);
        if (fromTab != null) return fromTab;
        return switch (type) {
            case LAPIS -> LAPIS_COLOR;
            case TUNGSTEN -> TUNGSTEN_COLOR;
            case UMBER -> UMBER_COLOR;
        };
    }

    static WaypointGroup group(String zoneId, List<FrozenCorpseTracker.Marker> markers) {
        return group(zoneId, markers, Map.of());
    }

    static WaypointGroup group(String zoneId, List<FrozenCorpseTracker.Marker> markers,
                               Map<FrozenCorpseTracker.Type, Integer> tabColors) {
        WaypointGroup group = new WaypointGroup(GROUP_ID,
                Component.translatable("waypointer.mineshaft.corpses.group").getString(), zoneId);
        group.setRuntimeOnly(true);
        group.setEnabled(true);
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);
        group.setSkipAheadEnabled(false);
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        group.setPaintEnabled(false);
        String possible = Component.translatable("waypointer.mineshaft.corpses.possible").getString();
        for (FrozenCorpseTracker.Marker marker : markers) {
            boolean found = marker.state() == FrozenCorpseTracker.State.FOUND;
            Waypoint waypoint = Waypoint.at(marker.x(), marker.y(), marker.z())
                    .withName(found ? Component.translatable(
                            "waypointer.mineshaft.corpses.found." + marker.type().id()).getString() : possible)
                    .withColor(found ? foundColor(marker.type(), tabColors) : POSSIBLE_COLOR)
                    .withFlags(Waypoint.FLAG_THROUGH_WALL | Waypoint.FLAG_LOCKED_COLOR);
            group.add(found ? waypoint : waypoint.withStyleOverride(POSSIBLE_STYLE));
        }
        return group;
    }

    private void clear() {
        tracker.clear();
        typeColors = Map.of();
        helmets = new HashMap<>();
        level = null;
        zoneId = null;
        ticks = 0;
        if (!shown.isEmpty()) {
            shown = List.of();
            manager.replaceGroupsAtomically(List.of(GROUP_ID), List.of());
        }
    }
}
