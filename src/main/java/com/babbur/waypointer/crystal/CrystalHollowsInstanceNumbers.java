package com.babbur.waypointer.crystal;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Stable numbers for the instances of a multi-instance structure in one lobby. An instance keeps
 * its number while it is seen within {@link CrystalHollowsDetectionPolicy#INSTANCE_DISTANCE} of
 * where it was last numbered, however the sightings list is reordered or shrinks; a new instance
 * takes the lowest number no current instance holds. Single-instance structures are always 1.
 */
public final class CrystalHollowsInstanceNumbers {

    private record Slot(CrystalHollowsStructure structure, CrystalHollowsPosition position, int number) {}

    private List<Slot> slots = List.of();

    /** Numbers for {@code sightings}, index for index. */
    public int[] assign(List<StructureSighting> sightings) {
        int[] numbers = new int[sightings.size()];
        boolean[] claimed = new boolean[slots.size()];
        Map<CrystalHollowsStructure, BitSet> taken = new EnumMap<>(CrystalHollowsStructure.class);
        for (int index = 0; index < sightings.size(); index++) {
            StructureSighting sighting = sightings.get(index);
            if (!sighting.structure().multiInstance()) {
                numbers[index] = 1;
                continue;
            }
            int nearest = -1;
            double nearestDistance = CrystalHollowsDetectionPolicy.INSTANCE_DISTANCE_SQUARED;
            for (int slot = 0; slot < slots.size(); slot++) {
                Slot candidate = slots.get(slot);
                if (claimed[slot] || candidate.structure() != sighting.structure()) continue;
                double distance = candidate.position().distanceSquared(sighting.position());
                if (distance <= nearestDistance) {
                    nearest = slot;
                    nearestDistance = distance;
                }
            }
            if (nearest < 0) continue;
            claimed[nearest] = true;
            numbers[index] = slots.get(nearest).number();
            taken.computeIfAbsent(sighting.structure(), ignored -> new BitSet()).set(numbers[index]);
        }
        List<Slot> next = new ArrayList<>();
        for (int index = 0; index < sightings.size(); index++) {
            StructureSighting sighting = sightings.get(index);
            if (!sighting.structure().multiInstance()) continue;
            if (numbers[index] == 0) {
                BitSet used = taken.computeIfAbsent(sighting.structure(), ignored -> new BitSet());
                numbers[index] = used.nextClearBit(1);
                used.set(numbers[index]);
            }
            next.add(new Slot(sighting.structure(), sighting.position(), numbers[index]));
        }
        slots = List.copyOf(next);
        return numbers;
    }

    public void clear() {
        slots = List.of();
    }
}
