package com.babbur.waypointer.screen;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WaypointerZoneDropdownFamiliesTest {

    private static final String MINESHAFTS = WaypointerZoneDropdown.FAMILY_ROW_PREFIX + "mineshaft";
    private static final String CATACOMBS = WaypointerZoneDropdown.FAMILY_ROW_PREFIX + "catacombs";

    private static final List<String> IDS = List.of("crystal_hollows", "dungeon_f6", "dungeon_f7", "garden",
            "mineshaft_amber_1", "mineshaft_jasper", "dungeon_m7", "hub");

    @Test
    void familiesFoldIntoOneClosedRowWhereTheirFirstZoneWas() {
        assertEquals(List.of("crystal_hollows", CATACOMBS, "garden", MINESHAFTS, "dungeon_m7", "hub"),
                WaypointerZoneDropdown.foldFamilies(IDS, Set.of(), null, null));
    }

    @Test
    void anOpenFamilyListsItsZonesUnderItsRow() {
        assertEquals(List.of("crystal_hollows", CATACOMBS, "garden", MINESHAFTS, "mineshaft_amber_1",
                        "mineshaft_jasper", "dungeon_m7", "hub"),
                WaypointerZoneDropdown.foldFamilies(IDS, Set.of("mineshaft"), null, null));
    }

    @Test
    void onlyZonesUnderAnOpenFamilyRowAreNested() {
        List<String> rows = WaypointerZoneDropdown.foldFamilies(IDS, Set.of("mineshaft"), null, null);
        assertEquals(Set.of("mineshaft_amber_1", "mineshaft_jasper"), WaypointerZoneDropdown.nestedRows(rows));
        assertEquals(Set.of(), WaypointerZoneDropdown.nestedRows(
                WaypointerZoneDropdown.foldFamilies(IDS, Set.of("mineshaft"), "mineshaft_jasper", null))
                .stream().filter(id -> id.equals("mineshaft_jasper")).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void theSelectedAndCurrentZonesStayOutOfTheirFamily() {
        assertEquals(List.of("crystal_hollows", "dungeon_f6", "dungeon_f7", "garden", "mineshaft_amber_1",
                        "mineshaft_jasper", "dungeon_m7", "hub"),
                WaypointerZoneDropdown.foldFamilies(IDS, Set.of(), "dungeon_f7", "mineshaft_jasper"));
    }
}
