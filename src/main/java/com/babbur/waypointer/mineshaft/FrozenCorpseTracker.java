package com.babbur.waypointer.mineshaft;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Where a mineshaft's Frozen Corpses may be and which are known (issue #204). Every possible
 * spot starts faint; a corpse seen near a spot marks it found; a spot the player has looked at
 * from close by without a corpse showing up is ruled out, and once every corpse the tab list
 * reports has been seen the rest are ruled out too. Nothing is learned through walls: only
 * corpses and spots in line of sight count. Plain Java so it can be tested without a game.
 */
public final class FrozenCorpseTracker {

    /** A corpse closer than this to a listed spot is that spot's corpse. */
    static final double MATCH_RADIUS = 4.0;
    /** Two sightings this close are one corpse (armour stands don't move; this absorbs jitter). */
    static final double SAME_CORPSE_RADIUS = 0.75;
    /**
     * A spot in view this close is checked: the server has sent any corpse standing there by
     * now (servers send armour stands from about 32 blocks; this keeps a margin), so an empty
     * spot is empty.
     */
    static final double EXPLORE_RADIUS = 28.0;
    /** How long in total (in ticks, over any number of looks) a spot must be in view and empty to be ruled out. */
    static final int EXPLORE_TICKS = 10;

    public enum Type {
        LAPIS("LAPIS_ARMOR_HELMET", "Lapis"),
        TUNGSTEN("MINERAL_HELMET", "Tungsten"),
        UMBER("ARMOR_OF_YOG_HELMET", "Umber");

        final String helmetId;
        final String tabName;

        Type(String helmetId, String tabName) {
            this.helmetId = helmetId;
            this.tabName = tabName;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The corpse type wearing this helmet, or null (Vanguard corpses are not tracked). */
        public static Type fromHelmet(String skyBlockId) {
            for (Type type : values()) if (type.helmetId.equals(skyBlockId)) return type;
            return null;
        }

        /** The corpse type a tab list line such as {@code Lapis: NOT LOOTED} names, or null. */
        public static Type fromTabName(String name) {
            for (Type type : values()) if (type.tabName.equalsIgnoreCase(name)) return type;
            return null;
        }
    }

    /** LOOTED is a corpse the player clicked: no longer drawn, and never found again. */
    public enum State { POSSIBLE, FOUND, RULED_OUT, LOOTED }

    /** A click this close to a corpse is a click on that corpse. */
    static final double CLICK_RADIUS = 2.0;

    /**
     * A corpse the player can actually see. Callers only pass corpses in line of sight: a
     * corpse known only because its entity was sent through a wall must not be revealed.
     */
    public record Sighting(double x, double y, double z, Type type) {}

    /** Whether the player can see a spot right now, so an empty spot may count as looked at. */
    @FunctionalInterface
    public interface SpotSight {
        boolean canSee(int x, int y, int z);
    }

    public record Marker(int x, int y, int z, State state, Type type) {}

    private static final class Slot {
        final int x, y, z;
        State state = State.POSSIBLE;
        Type type;
        /** Where the corpse that made this slot FOUND stands; corpses never move. */
        double corpseX, corpseY, corpseZ;
        int exploredTicks;

        Slot(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        double distanceSq(double px, double py, double pz) {
            double dx = x + 0.5 - px, dy = y + 0.5 - py, dz = z + 0.5 - pz;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private String layout;
    private final List<Slot> slots = new ArrayList<>();

    /** Starts over for a layout (a new mineshaft, even one with the same layout). */
    public void reset(String layoutCode, List<FrozenCorpseSpots.Spot> spots) {
        layout = Objects.requireNonNull(layoutCode, "layoutCode");
        slots.clear();
        if (spots != null) for (FrozenCorpseSpots.Spot spot : spots) {
            slots.add(new Slot(spot.x(), spot.y(), spot.z()));
        }
    }

    public void clear() {
        layout = null;
        slots.clear();
    }

    public String layout() {
        return layout;
    }

    /**
     * One step of watching. {@code sightings} are the corpses in view; {@code spawned} is how
     * many corpses of each type the tab list says spawned, or null when it says nothing. A
     * nearby spot only counts towards being ruled out while {@code sight} says it is in view,
     * so an empty spot behind a wall stays possible. Returns whether any marker changed.
     */
    public boolean tick(double px, double py, double pz, int ticks, List<Sighting> sightings,
                        Map<Type, Integer> spawned, SpotSight sight) {
        Objects.requireNonNull(sight, "sight");
        if (layout == null) return false;
        boolean changed = false;
        for (Sighting sighting : sightings == null ? List.<Sighting>of() : sightings) {
            changed |= record(sighting);
        }
        double explore = EXPLORE_RADIUS * EXPLORE_RADIUS;
        for (Slot slot : slots) {
            if (slot.state != State.POSSIBLE) continue;
            if (slot.distanceSq(px, py, pz) > explore) continue;
            if (!sight.canSee(slot.x, slot.y, slot.z)) continue;
            slot.exploredTicks += Math.max(1, ticks);
            if (slot.exploredTicks >= EXPLORE_TICKS) {
                slot.state = State.RULED_OUT;
                changed = true;
            }
        }
        if (allSpawnedFound(spawned)) {
            for (Slot slot : slots) {
                if (slot.state != State.POSSIBLE) continue;
                slot.state = State.RULED_OUT;
                changed = true;
            }
        }
        return changed;
    }

    /**
     * The player clicked a corpse (to loot it): its marker goes away for good. The corpse is
     * recorded first if it had not been seen yet. Returns whether any marker changed.
     */
    public boolean looted(Sighting corpse) {
        if (layout == null || corpse == null || corpse.type() == null) return false;
        Slot slot = owner(corpse.x(), corpse.y(), corpse.z(), CLICK_RADIUS);
        if (slot == null) {
            record(corpse);
            slot = owner(corpse.x(), corpse.y(), corpse.z(), SAME_CORPSE_RADIUS);
        }
        if (slot == null || slot.state == State.LOOTED) return false;
        slot.state = State.LOOTED;
        return true;
    }

    /** The found or looted slot whose corpse stands within {@code radius} of a point, or null. */
    private Slot owner(double x, double y, double z, double radius) {
        for (Slot slot : slots) {
            if (slot.state != State.FOUND && slot.state != State.LOOTED) continue;
            double dx = slot.corpseX - x, dy = slot.corpseY - y, dz = slot.corpseZ - z;
            if (dx * dx + dy * dy + dz * dz <= radius * radius) return slot;
        }
        return null;
    }

    private boolean record(Sighting sighting) {
        if (sighting == null || sighting.type() == null) return false;
        double sx = sighting.x(), sy = sighting.y(), sz = sighting.z();
        // The same corpse is seen again every scan: it already owns a slot (looted ones too).
        if (owner(sx, sy, sz, SAME_CORPSE_RADIUS) != null) return false;
        // A new corpse takes the nearest listed spot no other corpse has taken yet...
        Slot nearest = null;
        double best = MATCH_RADIUS * MATCH_RADIUS;
        for (Slot slot : slots) {
            if (slot.state == State.FOUND || slot.state == State.LOOTED) continue;
            double d = slot.distanceSq(sx, sy, sz);
            if (d <= best) {
                best = d;
                nearest = slot;
            }
        }
        if (nearest == null) {
            // ...or, off the list (it can be incomplete), becomes its own found marker.
            nearest = new Slot((int) Math.floor(sx), (int) Math.floor(sy), (int) Math.floor(sz));
            slots.add(nearest);
        }
        nearest.state = State.FOUND;
        nearest.type = sighting.type();
        nearest.corpseX = sx;
        nearest.corpseY = sy;
        nearest.corpseZ = sz;
        return true;
    }

    private boolean allSpawnedFound(Map<Type, Integer> spawned) {
        if (spawned == null || spawned.isEmpty()) return false;
        Map<Type, Integer> found = new EnumMap<>(Type.class);
        for (Slot slot : slots) {
            if (slot.state == State.FOUND || slot.state == State.LOOTED) found.merge(slot.type, 1, Integer::sum);
        }
        for (Map.Entry<Type, Integer> entry : spawned.entrySet()) {
            if (found.getOrDefault(entry.getKey(), 0) < entry.getValue()) return false;
        }
        return true;
    }

    /** Markers still worth drawing: possible and found spots; ruled-out and looted ones dropped. */
    public List<Marker> markers() {
        List<Marker> out = new ArrayList<>();
        for (Slot slot : slots) {
            if (slot.state == State.RULED_OUT || slot.state == State.LOOTED) continue;
            out.add(new Marker(slot.x, slot.y, slot.z, slot.state, slot.type));
        }
        return List.copyOf(out);
    }
}
