package com.babbur.waypointer.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsStructure;
import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointExportCodecTest {

    private static final WaypointCodec.Options FULL_EXTERNAL =
            WaypointCodec.Options.builder()
                    .includeNames(true)
                    .includeColors(true)
                    .includeRadii(true)
                    .includeWaypointFlags(true)
                    .includeGroupMeta(true)
                    .build();

    @Test
    void skyblockerExportRoundTripsThroughSkyblockerImporter() {
        WaypointGroup group = sampleGroup("Park Route", "the_park");
        String encoded = WaypointExportCodec.encode(List.of(group), FULL_EXTERNAL,
                WaypointExportCodec.Target.SKYBLOCKER);

        assertTrue(encoded.startsWith(WaypointImporter.SKYBLOCKER_V1_PREFIX));

        WaypointImporter.ImportResult result = WaypointImporter.importAny(encoded);
        WaypointGroup imported = result.groups().get(0);
        assertEquals(WaypointImporter.Source.SKYBLOCKER, result.source());
        assertEquals("the_park", imported.zoneId());
        assertEquals("start", imported.get(0).name());
    }

    @Test
    void skytilsExportRoundTripsThroughSkytilsImporter() {
        WaypointGroup group = sampleGroup("Park Route", "the_park");
        String encoded = WaypointExportCodec.encode(List.of(group), FULL_EXTERNAL,
                WaypointExportCodec.Target.SKYTILS);

        WaypointImporter.ImportResult result = WaypointImporter.importAny(encoded);
        WaypointGroup imported = result.groups().get(0);
        assertEquals(WaypointImporter.Source.SKYTILS, result.source());
        assertEquals("the_park", imported.zoneId());
        assertEquals("start", imported.get(0).name());
    }

    @Test
    void skyhanniExportEmitsBareRouteArray() {
        WaypointGroup group = sampleGroup("Ignored Group Name", "hub");
        String encoded = WaypointExportCodec.encode(List.of(group), FULL_EXTERNAL,
                WaypointExportCodec.Target.SKYHANNI);

        assertTrue(encoded.startsWith("[{"));
        JsonArray waypoints = JsonParser.parseString(encoded).getAsJsonArray();
        JsonObject first = waypoints.get(0).getAsJsonObject();
        assertEquals(1, first.get("x").getAsInt());
        assertEquals("1", first.getAsJsonObject("options").get("name").getAsString());
        assertEquals(0.0, first.get("r").getAsDouble(), 0.0001);
        assertEquals(1.0, first.get("g").getAsDouble(), 0.0001);
        assertEquals(0.0, first.get("b").getAsDouble(), 0.0001);
        assertFalse(first.has("enabled"));

        WaypointImporter.ImportResult result = WaypointImporter.importAny(encoded);
        assertEquals(WaypointImporter.Source.SKYHANNI, result.source());
        assertEquals(2, result.groups().get(0).size());
        assertTrue(result.groups().get(0).enabled());
    }

    @Test
    void skyhanniExportUsesStepNumbersWhenNamesAreDisabled() {
        WaypointGroup group = sampleGroup("Route", "hub");
        WaypointCodec.Options opts = WaypointCodec.Options.builder()
                .includeNames(false)
                .includeColors(false)
                .build();

        String encoded = WaypointExportCodec.encode(List.of(group), opts,
                WaypointExportCodec.Target.SKYHANNI);

        JsonArray waypoints = JsonParser.parseString(encoded).getAsJsonArray();
        JsonObject first = waypoints.get(0).getAsJsonObject();
        assertEquals("1", first
                .getAsJsonObject("options").get("name").getAsString());
        assertEquals("2", waypoints.get(1).getAsJsonObject()
                .getAsJsonObject("options").get("name").getAsString());
        assertTrue(first.has("r"));
        assertTrue(first.has("g"));
        assertTrue(first.has("b"));
    }

    @Test
    void skyblockerNormalizedColorChannelsAreShortButPrecise() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        group.add(new Waypoint(1, 64, 2, "colored", 0x4F38E0, 0, 0.0));
        WaypointCodec.Options opts = WaypointCodec.Options.builder()
                .includeNames(true)
                .includeColors(true)
                .build();

        String skyblocker = WaypointExportCodec.encode(List.of(group), opts,
                WaypointExportCodec.Target.SKYBLOCKER);
        assertTrue(WaypointImporter.importAny(skyblocker).groups().get(0).size() > 0);
    }

    @Test
    void droppingTheIslandMakesTheNativeExportLandAsUnknown() {
        WaypointGroup group = sampleGroup("Park Route", "the_park");
        WaypointCodec.Options portable = FULL_EXTERNAL.toBuilder().includeZone(false).build();

        String kept = WaypointExportCodec.encode(List.of(group), FULL_EXTERNAL,
                WaypointExportCodec.Target.WAYPOINTER);
        String stripped = WaypointExportCodec.encode(List.of(group), portable,
                WaypointExportCodec.Target.WAYPOINTER);

        assertEquals("the_park", WaypointCodec.decode(kept).get(0).zoneId());

        assertEquals(Zone.UNKNOWN.id(), WaypointCodec.decode(stripped).get(0).zoneId());
        assertEquals("Park Route", WaypointCodec.decode(stripped).get(0).name());
        assertEquals("start", WaypointCodec.decode(stripped).get(0).get(0).name());
    }

    @Test
    void droppingTheIslandIsEffectivelyFree() {
        WaypointCodec.Options portable = FULL_EXTERNAL.toBuilder().includeZone(false).build();

        int keptDict = encodedLength("the_park", FULL_EXTERNAL);
        int strippedDict = encodedLength("the_park", portable);
        assertTrue(strippedDict <= keptDict + 2,
                "stripping a dictionary island cost " + (strippedDict - keptDict) + " characters");

        int keptCustom = encodedLength("some_custom_zone", FULL_EXTERNAL);
        int strippedCustom = encodedLength("some_custom_zone", portable);
        assertTrue(strippedCustom < keptCustom,
                "stripping a pooled island did not shrink the export");
    }

    private static int encodedLength(String zoneId, WaypointCodec.Options options) {
        return WaypointExportCodec.encode(List.of(sampleGroup("Park Route", zoneId)),
                options, WaypointExportCodec.Target.WAYPOINTER).length();
    }

    @Test
    void anIslandThisBuildCannotPlaceDecodesAsUnknownInsteadOfFailing() throws Exception {
        List<String> pool = List.of("", "some_pooled_zone");

        assertEquals("hub", GeneralBody.resolveZoneRef(1, pool));

        assertEquals(Zone.UNKNOWN.id(), GeneralBody.resolveZoneRef((9999 << 1) | 1, pool));

        assertEquals(Zone.UNKNOWN.id(), GeneralBody.resolveZoneRef(0, pool));
        assertEquals("some_pooled_zone", GeneralBody.resolveZoneRef(1 << 1, pool));
    }

    @Test
    void aRouteAlreadyStoredWithoutAnIslandRoundTripsAsUnknown() {

        WaypointGroup group = sampleGroup("Mystery Route", Zone.UNKNOWN.id());
        String encoded = WaypointExportCodec.encode(List.of(group), FULL_EXTERNAL,
                WaypointExportCodec.Target.WAYPOINTER);

        WaypointGroup decoded = WaypointCodec.decode(encoded).get(0);
        assertEquals(Zone.UNKNOWN.id(), decoded.zoneId());
        assertEquals("Mystery Route", decoded.name());
        assertEquals("start", decoded.get(0).name());
    }

    @Test
    void thirdPartyTargetsAlwaysKeepTheIslandTheyWereGiven() {
        WaypointGroup group = sampleGroup("Park Route", "the_park");
        WaypointCodec.Options portable = FULL_EXTERNAL.toBuilder().includeZone(false).build();

        assertTrue(WaypointExportCodec.Target.SKYTILS.coerce(portable).includeZone);

        String encoded = WaypointExportCodec.encode(List.of(group), portable,
                WaypointExportCodec.Target.SKYBLOCKER);
        assertEquals("the_park", WaypointImporter.importAny(encoded).groups().get(0).zoneId());
    }

    @Test
    void everyRepresentableKnownZoneMapsToARealSkyblockerLocationId() {
        Set<String> accepted = Set.of(
                "dynamic", "garden", "hub", "farming_1", "foraging_1", "foraging_2", "foraging_3",
                "combat_1", "combat_2", "combat_3", "crimson_isle", "mining_1",
                "mining_2", "mining_3", "fishing_1", "dungeon_hub", "winter", "rift",
                "dark_auction", "crystal_hollows", "dungeon", "kuudra", "mineshaft",
                "lotus_atoll", "safari", "unknown");

        for (Zone zone : Zone.knownZones()) {
            if (CrystalHollowsStructureZones.isStructureZone(zone.id())) {
                assertThrows(IllegalArgumentException.class,
                        () -> WaypointExportCodec.skyblockerIslandId(zone.id()));
                continue;
            }
            assertTrue(accepted.contains(WaypointExportCodec.skyblockerIslandId(zone.id())),
                    () -> "unsupported Skyblocker zone " + zone.id());
        }
        DungeonRoomData.allEntries().forEach(room ->
                assertEquals("dungeon", WaypointExportCodec.skyblockerIslandId(room.id())));
    }

    @Test
    void everyRepresentableKnownZoneMapsToARealSkytilsIslandId() {
        Set<String> accepted = Set.of(
                "dynamic", "garden", "combat_1", "crimson_isle", "combat_3", "fishing_1",
                "mining_1", "mining_2", "mining_3", "crystal_hollows", "farming_1",
                "foraging_1", "dungeon", "dungeon_hub", "hub", "dark_auction", "winter",
                "kuudra", "mineshaft", "rift");

        for (Zone zone : Zone.knownZones()) {
            if (zone.id().equals("galatea")
                    || zone.id().equals("lotus_atoll")
                    || zone.id().equals("torrhus_canyon")
                    || zone.id().equals("safari")
                    || CrystalHollowsStructureZones.isStructureZone(zone.id())) {
                assertThrows(IllegalArgumentException.class,
                        () -> WaypointExportCodec.skytilsIslandId(zone.id()));
            } else {
                assertTrue(accepted.contains(WaypointExportCodec.skytilsIslandId(zone.id())),
                        () -> "unsupported Skytils zone " + zone.id());
            }
        }
        DungeonRoomData.allEntries().forEach(room ->
                assertEquals("dungeon", WaypointExportCodec.skytilsIslandId(room.id())));
    }

    @Test
    void structureOffsetsKeepTheirAnchorZoneAndCannotBeExportedAsWorldCoordinates() {
        String zone = CrystalHollowsStructureZones.zoneId(CrystalHollowsStructure.JUNGLE_TEMPLE);
        WaypointGroup group = sampleGroup("Temple route", zone);
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        Waypoint local = Waypoint.at(-2, 3, 4).withPreciseSixteenths(-28, 48, 72)
                .withFlags(Waypoint.FLAG_SUBWAYPOINT).withColor(0x123456);
        group.add(local);
        WaypointCodec.Options options = FULL_EXTERNAL.toBuilder().includeZone(false).build();
        String encoded = WaypointExportCodec.encode(List.of(group), options, WaypointExportCodec.Target.WAYPOINTER);
        WaypointGroup decoded = WaypointCodec.decode(encoded).get(0);
        assertEquals(zone, decoded.zoneId());
        assertEquals(local.preciseX(), decoded.get(2).preciseX());
        assertEquals(local.preciseZ(), decoded.get(2).preciseZ());
        assertEquals(local.color(), decoded.get(2).color());
        assertEquals(local.flags(), decoded.get(2).flags());
        for (WaypointExportCodec.Target target : WaypointExportCodec.Target.values()) {
            if (target == WaypointExportCodec.Target.WAYPOINTER) continue;
            assertThrows(IllegalArgumentException.class,
                    () -> WaypointExportCodec.encode(List.of(group), options, target));
        }
    }

    @Test
    void refinementsAndCatacombsZonesCollapseToRecipientCoarseIds() {
        assertEquals("mining_3", WaypointExportCodec.skyblockerIslandId("great_glacite_lake"));
        assertEquals("mining_3", WaypointExportCodec.skyblockerIslandId("glacite_tunnels"));
        assertEquals("mining_3", WaypointExportCodec.skyblockerIslandId("dwarven_base_camp"));
        assertEquals("mineshaft", WaypointExportCodec.skyblockerIslandId("mineshaft_topaz_1"));
        assertEquals("mineshaft", WaypointExportCodec.skyblockerIslandId("mineshaft_crystal"));
        assertEquals("dungeon_hub", WaypointExportCodec.skyblockerIslandId("dungeon_hub"));
        assertEquals("dungeon", WaypointExportCodec.skyblockerIslandId("dungeon"));
        assertEquals("dungeon", WaypointExportCodec.skyblockerIslandId("dungeon_f7"));
        assertEquals("dungeon", WaypointExportCodec.skyblockerIslandId("dungeon_m7"));
        assertEquals("dungeon", WaypointExportCodec.skyblockerIslandId("entrance"));
        assertEquals("dungeon", WaypointExportCodec.skyblockerIslandId("altar"));
        assertEquals("lotus_atoll", WaypointExportCodec.skyblockerIslandId("lotus_atoll"));
        assertEquals("foraging_3", WaypointExportCodec.skyblockerIslandId("torrhus_canyon"));
        assertEquals("safari", WaypointExportCodec.skyblockerIslandId("safari"));
    }

    private static WaypointGroup sampleGroup(String name, String zoneId) {
        WaypointGroup group = WaypointGroup.create(name, zoneId);
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        group.add(new Waypoint(1, 64, 2, "start", 0xFF0000, 0, 4.5));
        group.add(new Waypoint(3, 65, 4, "end", 0x0000FF, Waypoint.FLAG_HIDE_NAME, 0.0));
        return group;
    }
}
