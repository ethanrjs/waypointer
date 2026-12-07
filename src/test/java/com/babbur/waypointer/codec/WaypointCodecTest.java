package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;

import static org.junit.jupiter.api.Assertions.*;

class WaypointCodecTest {

    /** Wire v1 (CJK base-16384): sampleGroup("legacy-v1", "dungeon_f7"), label "Codec V1". */
    private static final String LEGACY_V1_SAMPLE = "WP:\u5af9\u550c\u873d\u574d\u6382\u5136\u5f97\u6ecc\u4e66\u77d5\u80a5\u6966\u8001\u5ef4\u63cf\u6462\u7206\u60c4\u7300\u7119\u5466\u6d83\u6061\u537a\u5435\u6999\u6f63\u7258\u8b66\u5791\u75db\u8de7\u8cc7\u83a6\u8913\u4fcd\u8ab7\u8a08\u5244\u4e00\u4e01";
    /** Wire v3 (base-93): twelve waypoints of "legacy v3", vector packing. */
    private static final String LEGACY_V3_SAMPLE = "WP:X3M)vV)YA<xZSg@h2:L_aq>)FeC$iO!O)$!!";
    /** Wire v4 (base-92, comma in the alphabet): twelve waypoints of "legacy v4", vector packing. */
    private static final String LEGACY_V4_COMMA_SAMPLE = "WP:r$U)NWbY[<T[<iZfJ:,aTsF),gF$ZE+}?y3!!";
    /** Wire v5-v8 (base-91), sampleGroup("legacy-vN", "dungeon_f7"), vector packing. */
    private static final String LEGACY_V5_VECTOR_SAMPLE = "WP:<1^)'Y>[w=3]Tk2kd;?y2Q8/JE[7dX7/@AO$rcR-Ug0}/mx}p28'h\\[V?[I}7\"{3#!!";
    private static final String LEGACY_V6_VECTOR_SAMPLE = "WP:^)^)'Y>[w=3]Tkiid;?y2Q8/JE[7dX7/@AO$rcR-Ug0}/mx}p28'h\\[V?[I}7\"{3#!!";
    private static final String LEGACY_V7_VECTOR_SAMPLE = "WP:v6^)'Y>[w=3]TkWld;?y2Q8/JE[7dX7/@AO$rcR-Ug0}/mx}p28'h\\[V?[I}7\"{3#!!";
    private static final String LEGACY_V8_VECTOR_SAMPLE = "WP:[\"^)'Y>[w=3]Tk!hd;?y2Q8/JE[7dX7/@AO$rcR-Ug0}/mx}p28'h\\[V?[I}7\"{38oP1=$!!";

    private static final WaypointCodec.Options FULL_FIDELITY =
            WaypointCodec.Options.builder()
                    .includeNames(true)
                    .includeColors(true)
                    .includeRadii(true)
                    .includeWaypointFlags(true)
                    .includeGroupMeta(true)
                    .build();

    private static final String LEGACY_V2_SAMPLE = WaypointCodec.MAGIC
                + "9NEC)tXa-R&pB;-XZcYv:>OTCcUT%MWvWyNh(fK:V)48Ri7YNG^6nQBfSw-seuxx]y/9F^Ag[GiDd?zQ3QD8{XnSR33(3o6&>*5x"
                + "Ss+fZXP@uK?$}(JOQotG@(9POy-AwI?Ua}B>4s8MNZpP17$v}#?tb+!<*HK:K$0nhGeD!&Woi;Un$Pl[Tg!BeZRr!6*u-V)kNmS4"
                + "P==fW1elaHF[NI[ar%CokroUX{#MO}?Ga+>qBb6s24OyM1>!T%kT!GJn<T%P4B]#zlBAGup-X:9t0L;]1*aEq=}SZtBq}/zmR1nh"
                + "q[J2B(#;{O($s}N9%q]gy5QGfMPvfM{$>&lh$]yLQ&f1SvTU+g{vX#P?5boUf}oR3b=k83^Lntz7/}81Zo2oFAu[1o}v?(+/n7*i"
                + "k%fh{AR6/${wWuPY1g$R]7/#(z%!Pe[xw35-fE1hC1#F3N)}jkI)9IyA0;P{I3az4:Pi<yl/kFU<fUwGnQcVm5PR!kVCGM5:p(zV"
                + "i&<4H{0Ss^Jmdh/;$kHIO+D8=7^g*0C6#MrTx0Ich[@O}NoNq7ZI%7&+cfQ@BB:no+5u6Z{RMyOZJOMDO{kxy[z:2hjLs8#>JQKU"
                + "Yf9B$!lOUKDJ2N?tIx7C>A/Hp&nJXI2yHjPGl$nn}0*OYXoN4}M+29^DaA?JZzdQRd%EQ2^[W5V8(#f{vcahp}!aeU?p%MFTdBsH"
                + "gQt0$Io%SNxfn2i>EAHfJdNVU>cB42F)DVB(]t*:XK}fu3H)]Iftc;#r!X@ANCH]83x@4rOQXR6C*4<EUD}SoxD^$9+Pnm5+VVXx"
                + "O3qk^V=(z5WvJotkF!)04So1gc/#gM6aS$l9]N+sa%r4pN-D4yb1HZJKqGeGm3e(fwN;495>v-&&WvUGmU@>V7&=7A6xv1qvUf%)"
                + "RIF}}Hl%nZ688$IaQyT/lk6*5nWFZ12lj-73";

    private static final String LEGACY_V3_RELEASE_SAMPLE = WaypointCodec.MAGIC
                + "ETR'C/Me=pcE$YZ7GWFbB_}bQV~Zi+)W=MVG0Fk+{>z/=\\kNR,94i]D\\?A`|jb;2I9phNe@cBZiOd-db\\b30:t)0mW6\"/"
                + "VVy:MH&0R!^4tc~iFSII3LJwoI`=yE)bHV5v~+'@R(faf3dfoa,A&c!t|3,O{i&)~[u5CR&d|\"Mwqkd]k>|#o?C-jDxFEzA7DXu"
                + "_6i_@n'5KK:e2&U5%F5c3>:6KwMqXo_*clyIcAxF'qs)d'tiMW>Z_;J31*Tg=o_g&';HFj&X};'--JZ^v8<gA3ubT>(M+1Ig]_C6"
                + "vO&NCQ71?[+=W!bSmDs-MLteFwXwoqbf~[fkKP&g;`0C\"l!1uCJ*cqZ];2qFp`Y>/T__>|g`/NBB\\6J,e=~3\"J?~1[4<o;[O1"
                + ";?>RlM5\\Z6g@T`e`eY-4;*{{|>kSZsCoj36/@r$oj16&zLQ/]78,\\m,b;=?SZ9Q`0)?zSp-b\\]?`eEUh\\N@I'D?r\\oCb;E?"
                + "<]9Qa0ng]}TJM2/MKc?0&&$A+/?22LBX>=T_@Y*Wc9#?]%i6:PUWerR\\wIr%g[AC9*M-Iq<Py~8EboDuttvDOw9DDdev;d!y(op"
                + "K7o9nUHl[=]2A)eu($zkH(`t4]q\"8[\"e*b&v[$W%b0P1[4<o;[OjZXv]7zLG5/nJG11F/\\:p4,GyU=SS>MU%OC**GR@F*_QtA"
                + "&V@Fi_VEsbjf5ABJj(JG\\R:\\n,o<I\"u-C*>&0E/pQe4Di@d4a4/EbQ!3J1*-GW5J0E]:*RHq&R[_/>~Cww;WIG`b\"3sttM4g"
                + "C=p'dUJuyPL7^ED+SxV-H7)]aKtMq7!";

    private static final String LEGACY_V8_SAMPLE =
            "WP:[\"^)'Y>[w=3]Tk!hei-cq<[%?tw$1Blk^:nXj=PTeB;cXrPn07)!";

    private static final String LEGACY_V7_SUBWAYPOINT_SAMPLE =
            "WP:v6!*VBQK)(T5\\tX_LD2P28aWe3iMK_+[l@^4|Q7*M'E&yn5i+#{bF6~~X{'VVSwJYTT\"u@ia[$5}g{4\"!";

    @Test
    void magicPrefixIsEmitted() {
        String s = WaypointCodec.encode(List.of(sampleGroup("A", "hub")));
        assertTrue(s.startsWith(WaypointCodec.MAGIC), "missing " + WaypointCodec.MAGIC + " prefix: " + s);
    }

    @Test
    void roundTripSingleGroup() {
        WaypointGroup before = sampleGroup("Gold Run", "dungeon_f7");
        List<WaypointGroup> decoded = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), FULL_FIDELITY));
        assertEquals(1, decoded.size());
        assertGroupsEqual(before, decoded.get(0));
    }

    @Test
    void subwaypointStructureRoundTripsEvenWhenVisualFlagsAreExcluded() {
        WaypointGroup before = WaypointGroup.create("Subway", "dungeon_f7");
        before.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        before.add(Waypoint.at(0, 70, 0));
        before.add(Waypoint.at(5, 70, 0).withFlags(Waypoint.FLAG_HIDE_BEACON));
        before.toggleSubwaypoint(1);

        WaypointGroup decoded = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), WaypointCodec.Options.NO_NAMES)).get(0);

        assertFalse(decoded.isSubwaypoint(0));
        assertTrue(decoded.isSubwaypoint(1),
                "subwaypoint is route structure, so it survives minimal exports");
        assertFalse(decoded.get(1).hasFlag(Waypoint.FLAG_HIDE_BEACON),
                "visual flags should still be stripped by minimal exports");
    }

    @Test
    void optionalWaypointFlagsRoundTripOnlyWhenWaypointFlagsIncluded() {
        WaypointGroup before = WaypointGroup.create("Depth", "dungeon_f7");
        before.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        int optionalFlags = Waypoint.FLAG_DEPTH_CHECKED
                | Waypoint.FLAG_SKIP_ON_STAND
                | Waypoint.FLAG_SKIP_ON_INTERACT;
        before.add(Waypoint.at(0, 70, 0).withFlags(optionalFlags));

        WaypointGroup full = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), FULL_FIDELITY)).get(0);
        assertTrue(full.get(0).hasFlag(Waypoint.FLAG_DEPTH_CHECKED),
                "full-fidelity exports should preserve depth-check flags");
        assertTrue(full.get(0).hasFlag(Waypoint.FLAG_SKIP_ON_STAND),
                "full-fidelity exports should preserve stand-skip flags");
        assertTrue(full.get(0).hasFlag(Waypoint.FLAG_SKIP_ON_INTERACT),
                "full-fidelity exports should preserve interact-skip flags");

        WaypointGroup minimal = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), WaypointCodec.Options.NO_NAMES)).get(0);
        assertFalse(minimal.get(0).hasFlag(Waypoint.FLAG_DEPTH_CHECKED),
                "minimal exports should strip optional depth-check flags");
        assertFalse(minimal.get(0).hasFlag(Waypoint.FLAG_SKIP_ON_STAND),
                "minimal exports should strip optional stand-skip flags");
        assertFalse(minimal.get(0).hasFlag(Waypoint.FLAG_SKIP_ON_INTERACT),
                "minimal exports should strip optional interact-skip flags");
    }

    @Test
    void dungeonActionMetadataSurvivesRouteSharing() {
        WaypointGroup before = WaypointGroup.create("Dungeon actions", "dungeon_f7");
        int flags = Waypoint.DUNGEON_METADATA_FLAGS
                | Waypoint.FLAG_SKIP_ON_STAND
                | Waypoint.FLAG_SKIP_ON_INTERACT
                | Waypoint.FLAG_SKIP_ON_MINE;
        before.add(Waypoint.at(0, 70, 0).withFlags(flags));

        WaypointGroup full = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), FULL_FIDELITY)).get(0);
        assertEquals(flags, full.get(0).flags());

        WaypointGroup minimal = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), WaypointCodec.Options.NO_NAMES)).get(0);
        assertEquals(Waypoint.DUNGEON_METADATA_FLAGS,
                minimal.get(0).flags() & Waypoint.DUNGEON_METADATA_FLAGS);
        assertEquals(0, minimal.get(0).flags() & Waypoint.DUNGEON_COMPLETION_FLAGS,
                "minimal exports intentionally omit optional completion triggers");
    }

    @Test
    void subwaypointStyleAndPrecisePlacementRoundTripByDefault() {
        WaypointGroup before = WaypointGroup.create("Tiny Subway", "dungeon_f7");
        before.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        before.add(Waypoint.at(0, 70, 0));
        Waypoint child = Waypoint.at(5, 70, -2)
                .withFlags(Waypoint.FLAG_SUBWAYPOINT
                        | Waypoint.FLAG_SMALL_SUBWAYPOINT
                        | Waypoint.FLAG_FILLED_SUBWAYPOINT
                        | Waypoint.FLAG_HIDE_SUBWAYPOINT_WHEN_PARENT_REACHED
                        | Waypoint.FLAG_HIDE_BEACON)
                .withPreciseSixteenths(5 * Waypoint.PRECISE_SCALE + 3,
                        70 * Waypoint.PRECISE_SCALE + 12,
                        -2 * Waypoint.PRECISE_SCALE + 15);
        before.add(child);

        WaypointGroup decoded = WaypointCodec.decode(
                WaypointCodec.encode(List.of(before), WaypointCodec.Options.NO_NAMES)).get(0);
        Waypoint decodedChild = decoded.get(1);

        assertTrue(decodedChild.hasFlag(Waypoint.FLAG_SUBWAYPOINT),
                "subwaypoint structure must survive default exports");
        assertTrue(decodedChild.hasFlag(Waypoint.FLAG_SMALL_SUBWAYPOINT),
                "small subwaypoint style must survive default exports");
        assertTrue(decodedChild.hasFlag(Waypoint.FLAG_FILLED_SUBWAYPOINT),
                "filled subwaypoint style must survive default exports");
        assertTrue(decodedChild.hasFlag(Waypoint.FLAG_HIDE_SUBWAYPOINT_WHEN_PARENT_REACHED),
                "hide-after-parent subwaypoint setting must survive default exports");
        assertFalse(decodedChild.hasFlag(Waypoint.FLAG_HIDE_BEACON),
                "unrelated visual flags should still be stripped by default");
        assertEquals(child.preciseX(), decodedChild.preciseX(), "preciseX");
        assertEquals(child.preciseY(), decodedChild.preciseY(), "preciseY");
        assertEquals(child.preciseZ(), decodedChild.preciseZ(), "preciseZ");
    }

    @Test
    void minimalPlainRouteExportStaysBodylessWhenNoSubwaypointsExist() {
        WaypointGroup route = WaypointGroup.create("Plain", "dungeon_f7");
        route.add(Waypoint.at(0, 70, 0));
        route.add(Waypoint.at(5, 70, 0));
        route.add(Waypoint.at(10, 70, 0));

        WaypointCodec.Options generalNoNames = WaypointCodec.Options.NO_NAMES.toBuilder()
                .label("bodyless test")
                .build();
        String encoded = WaypointCodec.encode(List.of(route), generalNoNames);
        DecodeDebug.GroupDebug debug = WaypointCodec.debugDecode(encoded).groups().get(0);

        assertEquals(0, debug.bodyBlockBytes(),
                "plain minimal routes must keep the pre-subwaypoint bodyless encoding");
        assertTrue(debug.waypoints().stream().noneMatch(DecodeDebug.WaypointDebug::extended),
                "no subwaypoints means no per-waypoint extended flag records");
    }

    @Test
    void roundTripMultipleGroupsPreservesOrder() {
        WaypointGroup a = sampleGroup("A", "dwarven_mines");
        WaypointGroup b = sampleGroup("B", "crystal_hollows");
        b.setDefaultRadius(7.5);
        b.setGradientMode(WaypointGroup.GradientMode.MANUAL);

        List<WaypointGroup> decoded = WaypointCodec.decode(
                WaypointCodec.encode(List.of(a, b), FULL_FIDELITY));
        assertEquals(2, decoded.size());
        assertGroupsEqual(a, decoded.get(0));
        assertGroupsEqual(b, decoded.get(1));
    }

    @Test
    void decodesLegacyV1CjkExports() throws Exception {
        WaypointGroup group = sampleGroup("legacy-v1", "dungeon_f7");
        String legacy = LEGACY_V1_SAMPLE;

        String body = legacy.substring(WaypointCodec.MAGIC.length());
        assertTrue(body.chars().allMatch(c -> CjkBase16384.isAlphabetChar((char) c)),
                "legacy fixture must use the v1 CJK body alphabet");
        assertEquals("Codec V1", WaypointCodec.peekLabel(legacy).orElseThrow());

        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(legacy);
        DecodeDebug debug = WaypointCodec.debugDecode(legacy);

        assertEquals("Codec V1", decoded.label());
        assertEquals(1, decoded.groups().size());
        assertGroupsEqual(group, decoded.groups().get(0));
        assertEquals(1, debug.version());
        assertEquals("CJK base-16384", debug.textEncoding());
    }

    @Test
    void legacyCjkDecoderRejectsBodylessNonzeroPadding() {
        String invalid = String.valueOf((char) (CjkBase16384.ALPHABET_BASE + 1));

        assertThrows(IllegalArgumentException.class, () -> CjkBase16384.decode(invalid));
    }

    @Test
    void decodesLegacyV2Base85Exports() {
        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(LEGACY_V2_SAMPLE);
        assertEquals("Codec V2", decoded.label());
        assertEquals(4, decoded.groups().size());

        assertTrue(hasGroup(decoded.groups(), "hawcammang", "galatea", 14));
        assertTrue(hasGroup(decoded.groups(), "HideOnLeaf", "galatea", 50));

        WaypointGroup last = decoded.groups().get(3);
        assertEquals("HideOnLeaf", last.name());
        assertEquals("galatea", last.zoneId());
        assertEquals(50, last.size());

        DecodeDebug debug = WaypointCodec.debugDecode(LEGACY_V2_SAMPLE);
        assertEquals(2, debug.version());
        assertEquals("ASCII base-85", debug.textEncoding());
    }

    @Test
    void decodesLegacyV3Base93ExportFrom141Release() {
        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(LEGACY_V3_RELEASE_SAMPLE);
        assertEquals("Codec V3", decoded.label());
        assertEquals(4, decoded.groups().size());

        assertTrue(hasGroup(decoded.groups(), "hawcammang", "galatea", 14));
        assertTrue(hasGroup(decoded.groups(), "HideOnLeaf", "galatea", 50));

        DecodeDebug debug = WaypointCodec.debugDecode(LEGACY_V3_RELEASE_SAMPLE);
        assertEquals(3, debug.version());
        assertEquals("ASCII base-93 stream", debug.textEncoding());
    }

    @Test
    void decodesFixedLegacyV8CrcPayloadWithLegacyDictionary() {
        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(LEGACY_V8_SAMPLE);
        DecodeDebug debug = WaypointCodec.debugDecode(LEGACY_V8_SAMPLE);

        assertEquals(8, debug.version());
        assertEquals("ASCII base-91 stream + CRC-32", debug.textEncoding());
        assertEquals(1, decoded.groups().size());
        WaypointGroup group = decoded.groups().get(0);
        assertEquals("legacy-v8", group.name());
        assertEquals("mining_3", group.zoneId());
        assertEquals(2, group.size());
        assertEquals("1", group.get(0).name());
        assertEquals(0x123456, group.get(0).color());
        assertEquals(12, group.get(1).x());
        assertEquals(0xABCDEF, group.get(1).color());
    }

    @Test
    void decodesFixedLegacyV7SubwaypointPayload() {
        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(LEGACY_V7_SUBWAYPOINT_SAMPLE);
        DecodeDebug debug = WaypointCodec.debugDecode(LEGACY_V7_SUBWAYPOINT_SAMPLE);

        assertEquals(V9Wire.V7, debug.version());
        assertEquals(1, decoded.groups().size());
        WaypointGroup group = decoded.groups().get(0);
        assertEquals("v7 subway", group.name());
        assertEquals("legacy_v7_zone", group.zoneId());
        assertEquals(4.0, group.defaultRadius());
        assertEquals(2, group.size());
        Waypoint main = group.get(0);
        assertEquals(10, main.x());
        assertEquals(70, main.y());
        assertEquals(-20, main.z());
        assertEquals("main", main.name());
        assertEquals(0x112233, main.color());

        Waypoint child = group.get(1);
        assertEquals("child", child.name());
        assertEquals(0x445566, child.color());
        assertEquals(Waypoint.FLAG_SUBWAYPOINT
                | Waypoint.FLAG_SMALL_SUBWAYPOINT
                | Waypoint.FLAG_FILLED_SUBWAYPOINT, child.flags());
        assertEquals(5.0, child.customRadius());
        assertEquals(177, child.preciseX());
        assertEquals(1122, child.preciseY());
        assertEquals(-317, child.preciseZ());
    }

    @Test
    void rejectsUnboundedGroupCountPayloads() throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(raw);
        out.writeByte(V9Wire.V7);
        WireIO.writeVarint(out, 0);
        WireIO.writeVarint(out, ShareLimits.MAX_ROUTES + 1);
        out.flush();

        String encoded = WaypointCodec.MAGIC
                + HypixelEmoteEscape.escapeLegacy(AsciiStreamCodec.encode(deflateForTest(raw.toByteArray())));

        assertFalse(ShareCodes.decodesToWaypoints(encoded));
        try {
            WaypointCodec.decodeFull(encoded);
            fail("decodeFull should reject oversized group counts");
        } catch (IllegalArgumentException expected) {

        }
    }

    @Test
    void boundsUntrustedWireRadiusBeforeItReachesTheModel() throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(raw);
        out.writeByte(V9Wire.V7 | 0x40);
        WireIO.writeVarint(out, 0);
        WireIO.writeVarint(out, 3);
        out.writeBytes("hub");
        out.writeByte(0x01 | 0x08);
        WireIO.writeVarint(out, Integer.MAX_VALUE);
        WireIO.writeVarint(out, 0);
        out.flush();

        String encoded = WaypointCodec.MAGIC
                + HypixelEmoteEscape.escapeLegacy(AsciiStreamCodec.encode(deflateForTest(raw.toByteArray())));
        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(encoded);

        assertEquals(Waypoint.MAX_REACH_RADIUS, decoded.groups().get(0).defaultRadius());
        assertEquals(Waypoint.MAX_REACH_RADIUS,
                WaypointCodec.debugDecode(encoded).groups().get(0).defaultRadius());
    }

    @Test
    void rejectsVarintsThatOverflowSignedInts() {
        byte[] overflowing = {
                (byte) 0xFF,
                (byte) 0xFF,
                (byte) 0xFF,
                (byte) 0xFF,
                0x0F
        };

        try {
            WireIO.readVarint(new DataInputStream(new ByteArrayInputStream(overflowing)));
            fail("readVarint should reject overflowing five-byte values");
        } catch (IOException expected) {

        }
    }

    @Test
    void rejectsUnsafeGroupAndWaypointNamesInCurrentExports() {
        String groupName = "\u00A7cBad\nGroup";
        String waypointName = "\u00A7aBad\tPoint";
        WaypointGroup group = WaypointGroup.create(groupName, "hub");
        group.add(new Waypoint(1, 70, 2, waypointName, Waypoint.DEFAULT_COLOR, 0, 0));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.encode(List.of(group), FULL_FIDELITY));

        assertTrue(error.getMessage().contains("unsafe"));
    }

    @Test
    void currentExportsPreserveSafeNamesLongerThanTheLabelLimit() {
        String groupName = "group-" + "g".repeat(80);
        String waypointName = "waypoint-" + "w".repeat(80) + "-\uD83D\uDE80";
        WaypointGroup group = WaypointGroup.create(groupName, "hub");
        group.add(new Waypoint(1, 70, 2, waypointName, Waypoint.DEFAULT_COLOR, 0, 0));

        WaypointGroup decoded = WaypointCodec.decode(
                WaypointCodec.encode(List.of(group), FULL_FIDELITY)).get(0);

        assertEquals(groupName, decoded.name());
        assertEquals(waypointName, decoded.get(0).name());
    }

    @Test
    void rejectsMissingMagic() {
        assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode("not-a-waypointer-export"));
    }

    @Test
    void rejectsGarbledPayload() {
        assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode(WaypointCodec.MAGIC + "ZZZZZZZ"));
    }

    @Test
    void currentPayloadRejectsBinaryMutationWithoutAMatchingChecksum() throws Exception {
        String encoded = WaypointCodec.encodeV9(
                List.of(sampleGroup("checksum", "hub")), FULL_FIDELITY);
        byte[] framed = currentFramedBody(encoded);
        framed[1] ^= 1;

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode(encodeCompressedForTest(deflateV9ForTest(framed))));

        assertTrue(error.getMessage().contains("CRC-32 mismatch"));
    }

    @Test
    void currentPayloadRejectsASingleCharacterMutation() {
        String encoded = WaypointCodec.encode(List.of(sampleGroup("character-mutation", "hub")), FULL_FIDELITY);
        int index = encoded.length() / 2;
        char replacement = encoded.charAt(index) == '!' ? '"' : '!';
        String mutated = encoded.substring(0, index) + replacement + encoded.substring(index + 1);

        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.decode(mutated));
        assertFalse(ShareCodes.decodesToWaypoints(mutated));
    }

    @Test
    void currentPayloadRejectsTrailingCompressedBytes() throws Exception {
        String encoded = WaypointCodec.encodeV9(
                List.of(sampleGroup("compressed-tail", "hub")), FULL_FIDELITY);
        byte[] compressed = currentCompressedBody(encoded);
        byte[] withTail = Arrays.copyOf(compressed, compressed.length + 1);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode(encodeCompressedForTest(withTail)));

        assertTrue(error.getMessage().contains("trailing compressed bytes"));
    }

    @Test
    void currentPayloadRejectsTrailingBinaryBodyBytesEvenWithAValidChecksum() throws Exception {
        String encoded = WaypointCodec.encodeV9(
                List.of(sampleGroup("binary-tail", "hub")), FULL_FIDELITY);
        byte[] body = stripCurrentChecksum(currentFramedBody(encoded));
        byte[] withTail = Arrays.copyOf(body, body.length + 1);
        withTail[body.length] = 42;

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode(encodeCompressedForTest(
                        deflateV9ForTest(appendChecksumForTest(withTail)))));

        assertTrue(error.getMessage().contains("trailing binary body bytes"));
    }

    @Test
    void rejectsDeflatePayloadsOverTheInflatedSizeLimit() throws Exception {
        byte[] bomb = new byte[V9Wire.MAX_INFLATED_BYTES + 1];
        bomb[0] = (byte) V9Wire.V9;
        String encoded = encodeCompressedForTest(deflateV9ForTest(bomb));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode(encoded));

        assertTrue(error.getMessage().contains("inflated payload exceeds"));
    }

    @Test
    void peekLabelOnlyReadsABoundedPayloadPrefix() {
        String encoded = WaypointCodec.encode(List.of(sampleGroup("peek", "hub")),
                WaypointCodec.Options.builder().label("Trusted label").build());
        String hostileSuffix = "!".repeat(1_000_000);

        assertEquals("Trusted label", WaypointCodec.peekLabel(encoded + hostileSuffix).orElseThrow());
    }

    @Test
    void rejectsLegacyPrefixes() {

        assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode("WPTR1:AAAABBBBCCCCDDDD"));
        assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode("WP2:AAAABBBBCCCCDDDD"));
        assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.decode("WP3:AAAABBBBCCCCDDDD"));
    }

    @Test
    void emptyGroupListRoundTrips() {
        List<WaypointGroup> decoded = WaypointCodec.decode(WaypointCodec.encode(List.of()));
        assertTrue(decoded.isEmpty());
    }

    @Test
    void fuzzRandomRoutesRoundTrip() {

        Random r = new Random(0xC0FFEE);
        for (int trial = 0; trial < 50; trial++) {
            List<WaypointGroup> groups = new ArrayList<>();
            int nGroups = 1 + r.nextInt(4);
            for (int gi = 0; gi < nGroups; gi++) {
                WaypointGroup g = WaypointGroup.create("group-" + trial + "-" + gi, "zone-" + r.nextInt(6));
                g.setDefaultRadius(1.0 + r.nextInt(20));
                g.setGradientMode(r.nextBoolean() ? WaypointGroup.GradientMode.AUTO
                        : WaypointGroup.GradientMode.MANUAL);

                int nPts = r.nextInt(30);
                for (int i = 0; i < nPts; i++) {
                    int x = r.nextInt(2000) - 1000;
                    int y = r.nextInt(320);
                    int z = r.nextInt(2000) - 1000;
                    String name = r.nextBoolean() ? "p" + i : "";
                    int color = r.nextInt(0xFFFFFF);
                    int flags = r.nextInt(0x10);
                    double radius = r.nextBoolean() ? 0 : (0.5 + r.nextInt(50));
                    g.add(new Waypoint(x, y, z, name, color, flags, radius));
                }
                groups.add(g);
            }

            String encoded = WaypointCodec.encode(groups, FULL_FIDELITY);
            List<WaypointGroup> decoded = WaypointCodec.decode(encoded);
            assertEquals(groups.size(), decoded.size(), "trial " + trial + " group count");
            for (int i = 0; i < groups.size(); i++) {
                assertGroupsEqual(groups.get(i), decoded.get(i));
            }
        }
    }

    @Test
    void packedPayloadIsSmall() {
        WaypointGroup g = WaypointGroup.create("Gold Run", "dungeon_f7");
        for (int i = 0; i < 40; i++) g.add(Waypoint.at(i * 3, 70, i * 2));
        String s = WaypointCodec.encode(List.of(g));

        assertTrue(s.length() < 400, "expected packed export < 400 chars, got " + s.length() + ": " + s);
    }

    @Test
    void twentyNamedWaypointsFitInCommandPacket() {

        WaypointGroup g = WaypointGroup.create("Big Run", "dungeon_f7");
        for (int i = 0; i < 20; i++) {
            g.add(new Waypoint(100 + i * 3, 70 + (i % 5), 200 + i * 2,
                    "pt" + i, Waypoint.DEFAULT_COLOR, 0, 0));
        }
        String s = WaypointCodec.encode(List.of(g));
        int commandWireBytes = "pc ".length() + s.length();
        assertTrue(commandWireBytes <= 256,
                "20 named waypoints + /pc prefix must fit in 256 wire bytes; got "
                        + commandWireBytes + " (body=" + s.length() + "): " + s);
    }

    @Test
    void bodyCharsAreAllInAlphabet() {
        WaypointGroup g = sampleGroup("range check", "dungeon_f7");
        String s = WaypointCodec.encode(List.of(g));
        String body = s.substring(WaypointCodec.MAGIC.length());
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            assertTrue(AsciiStreamCodec.isAlphabetChar(c),
                    "body char at " + i + " out of alphabet: '" + c
                            + "' (0x" + Integer.toHexString(c).toUpperCase() + ")");
        }
    }

    @Test
    void bodyNeverContainsPeriod() {

        for (int i = 0; i < 20; i++) {
            WaypointGroup g = WaypointGroup.create("fuzz " + i, "dungeon_f7");
            for (int j = 0; j < 8 + i; j++) {
                g.add(new Waypoint(100 + j * (i + 1), 70 + j, 200 + j * 2,
                        "n" + j, 0x112233 + j, 0, 0));
            }
            String s = WaypointCodec.encode(List.of(g));
            assertFalse(s.contains("."),
                    "export " + i + " contains '.' which flags Hypixel's ad filter: " + s);
        }
    }

    @Test
    void currentWireVersionKeepsHypixelEmoteEscape() {

        assertEquals(9, V9Wire.V9);

        String raw = "abc<3defo/ghi~~jkl<~3mno~/pqr";
        String escaped = HypixelEmoteEscape.escapeLegacy(raw);

        assertFalse(escaped.contains("<3"), "escaped body must not trigger heart emotes: " + escaped);
        assertFalse(escaped.contains("o/"), "escaped body must not trigger wave emotes: " + escaped);
        assertEquals(raw, HypixelEmoteEscape.unescapeLegacy(escaped));
    }

    @Test
    void exportsNeverContainHypixelMvpEmoteTriggers() {
        for (int i = 0; i < 40; i++) {
            WaypointGroup g = WaypointGroup.create("emote fuzz " + i, "dungeon_f7");
            for (int j = 0; j < 5 + i; j++) {
                g.add(new Waypoint(50 + i * 7 + j, 70 + (j % 6), 120 + j * 3,
                        "p" + i + "-" + j, Waypoint.DEFAULT_COLOR, 0, 0));
            }

            String s = WaypointCodec.encode(List.of(g));
            assertFalse(s.contains("<3"),
                    "export " + i + " contains '<3' which Hypixel rewrites to an emote: " + s);
            assertFalse(s.contains("o/"),
                    "export " + i + " contains 'o/' which Hypixel rewrites to an emote: " + s);
            assertFalse(WaypointCodec.decode(s).isEmpty(), "escaped export must still decode");
        }
    }

    @Test
    void currentExportsNeverContainBackticks() {
        for (int i = 0; i < 40; i++) {
            WaypointGroup g = WaypointGroup.create("backtick fuzz " + i, "dungeon_f7");
            for (int j = 0; j < 5 + i; j++) {
                g.add(new Waypoint(80 + i * 9 + j, 64 + (j % 8), 180 + j * 4,
                        "p" + i + "-" + j, Waypoint.DEFAULT_COLOR, 0, 0));
            }

            String s = WaypointCodec.encode(List.of(g));
            assertFalse(s.contains("`"), "export must not contain backticks: " + s);
            assertFalse(WaypointCodec.decode(s).isEmpty(), "backtick-free export must still decode");
        }
    }

    @Test
    void currentExportsNeverContainCommas() {
        for (int i = 0; i < 40; i++) {
            WaypointGroup g = WaypointGroup.create("comma fuzz " + i, "dungeon_f7");
            for (int j = 0; j < 5 + i; j++) {
                g.add(new Waypoint(40 + i * 5 + j, 64 + (j % 6), 140 + j * 7,
                        "p" + i + "-" + j, Waypoint.DEFAULT_COLOR, 0, 0));
            }

            String s = WaypointCodec.encode(List.of(g));
            assertFalse(s.contains(","), "export must not contain commas: " + s);
            assertFalse(WaypointCodec.decode(s).isEmpty(), "comma-free export must still decode");
        }
    }

    @Test
    void decodeStillAcceptsLegacyV4PayloadsWithCommas() throws Exception {
        WaypointGroup g = WaypointGroup.create("legacy v4", "dungeon_f7");
        for (int i = 0; i < 12; i++) {
            g.add(new Waypoint(100 + i, 70, 200 + i * 2, "", Waypoint.DEFAULT_COLOR, 0, 0));
        }

        String legacyV4 = LEGACY_V4_COMMA_SAMPLE;
        assertTrue(legacyV4.contains(","), "the v4 alphabet still had the comma");

        WaypointGroup decoded = WaypointCodec.decode(legacyV4).get(0);
        assertEquals(g.size(), decoded.size());
        for (int i = 0; i < g.size(); i++) {
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).y(), decoded.get(i).y(), "y@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
        }
    }

    @Test
    void decodeStillAcceptsLegacyV3Payloads() throws Exception {
        WaypointGroup g = WaypointGroup.create("legacy v3", "dungeon_f7");
        for (int i = 0; i < 12; i++) {
            g.add(new Waypoint(100 + i, 70, 200 + i * 2, "", Waypoint.DEFAULT_COLOR, 0, 0));
        }

        String legacyV3 = LEGACY_V3_SAMPLE;

        WaypointGroup decoded = WaypointCodec.decode(legacyV3).get(0);
        assertEquals(g.size(), decoded.size());
        for (int i = 0; i < g.size(); i++) {
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).y(), decoded.get(i).y(), "y@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
        }
    }

    @Test
    void packedExportIsChatPasteSafe() {

        WaypointGroup g = sampleGroup("space test", "zone");
        String s = WaypointCodec.encode(List.of(g));
        assertFalse(s.contains(" "), "codec output must contain zero whitespace; got: " + s);
        assertFalse(s.contains("\t"), "codec output must contain no tabs");
        assertFalse(s.contains("\n"), "codec output must contain no newlines");
    }

    @Test
    void roundTripPreservesLoadMode() {
        WaypointGroup g = sampleGroup("seq", "zone");
        // SEQUENCE is the default, so only a non-default mode shows the codec carries it.
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g))).get(0);
        assertEquals(WaypointGroup.LoadMode.STATIC, decoded.loadMode(),
                "the load mode must survive export/import so shared routes keep their behavior");
    }

    @Test
    void roundTripPreservesDefaultRadius() {
        WaypointGroup g = sampleGroup("wide radius", "zone");
        g.setDefaultRadius(12.5);
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g))).get(0);
        assertEquals(12.5, decoded.defaultRadius(), 1e-6);
    }

    @Test
    void noNamesExportOmitsNamesAndStillDecodesGeometry() {
        WaypointGroup g = WaypointGroup.create("Secret Route", "dungeon_f7");
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.add(new Waypoint(10, 70, 20, "alpha-personal",    0xAABBCC, 0, 0));
        g.add(new Waypoint(11, 71, 22, "bravo-personal",    0xDDEEFF, 0, 0));
        g.add(new Waypoint(12, 72, 24, "charlie-personal",  0x001122, 0, 0));

        String stripped = WaypointCodec.encode(List.of(g), WaypointCodec.Options.NO_NAMES);
        String withNames = WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES);
        assertTrue(stripped.length() < withNames.length(),
                "NO_NAMES export should be shorter than WITH_NAMES; stripped="
                        + stripped.length() + " named=" + withNames.length());

        WaypointGroup decoded = WaypointCodec.decode(stripped).get(0);
        assertEquals(3, decoded.size());
        for (int i = 0; i < decoded.size(); i++) {
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).y(), decoded.get(i).y(), "y@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
            assertEquals("", decoded.get(i).name(), "name must be stripped at index " + i);
        }
    }

    @Test
    void exportsAlwaysResetSessionStateOnImport() {

        WaypointGroup g = sampleGroup("Boss Route", "dungeon_f7");
        g.setCurrentIndex(2);
        g.setEnabled(false);

        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g))).get(0);
        assertEquals(0, decoded.currentIndex(),
                "exports must reset progress so recipients don't inherit the sender's position");
        assertTrue(decoded.enabled(),
                "exports default enabled=true so a shared route activates on import");
    }

    @Test
    void roundTripPreservesEveryShareableMetadataField() {

        WaypointGroup g = WaypointGroup.create("F7 Terminals", "dungeon_f7");
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        g.setDefaultRadius(6.0);
        g.add(new Waypoint(100, 64, 200, "T1", 0x11AACC, Waypoint.FLAG_LOCKED_COLOR, 0));
        g.add(new Waypoint(110, 64, 210, "T2", 0x22BBCD,
                Waypoint.FLAG_LOCKED_COLOR | Waypoint.FLAG_HIDE_BEACON, 4.5));
        g.add(new Waypoint(120, 64, 220, "",   0x33CCDE, 0, 0));

        WaypointGroup d = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY)).get(0);
        assertEquals("F7 Terminals", d.name());
        assertEquals("dungeon_f7", d.zoneId());
        assertEquals(WaypointGroup.GradientMode.MANUAL, d.gradientMode());
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, d.loadMode());
        assertEquals(6.0, d.defaultRadius(), 1e-6);
        assertTrue(d.enabled(), "import always activates the group");
        assertEquals(0, d.currentIndex(), "import always starts fresh");
        assertEquals(3, d.size());

        assertEquals("T1", d.get(0).name());
        assertEquals(0x11AACC, d.get(0).color());
        assertEquals(Waypoint.FLAG_LOCKED_COLOR, d.get(0).flags());

        assertEquals("T2", d.get(1).name());
        assertEquals(4.5, d.get(1).customRadius(), 1e-6);
        assertEquals(Waypoint.FLAG_LOCKED_COLOR | Waypoint.FLAG_HIDE_BEACON, d.get(1).flags());

        assertEquals("", d.get(2).name());
    }

    @Test
    void isCodecStringRecognizesCurrentMagic() {
        assertTrue(WaypointCodec.isCodecString(WaypointCodec.MAGIC + "abcd0"));
        assertTrue(WaypointCodec.isCodecString("   " + WaypointCodec.MAGIC + "xyz0   "));
        assertFalse(WaypointCodec.isCodecString("random text WP no colon"));
        assertFalse(WaypointCodec.isCodecString("WPTR1:abc"));
        assertFalse(WaypointCodec.isCodecString("WP2:abc"));
        assertFalse(WaypointCodec.isCodecString("WP3:abc"));
        assertFalse(WaypointCodec.isCodecString(null));
        assertFalse(WaypointCodec.isCodecString(""));
    }

    @Test
    void includeColorsFalseStripsPerWaypointColorsToDefault() {
        WaypointGroup g = WaypointGroup.create("R", "z");
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.add(new Waypoint(0, 70, 0, "", 0xFF0000, 0, 0));
        g.add(new Waypoint(5, 70, 5, "", 0x00FF00, 0, 0));

        WaypointCodec.Options stripped = WaypointCodec.Options.builder()
                .includeColors(false).build();
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g), stripped)).get(0);
        for (int i = 0; i < decoded.size(); i++) {
            assertEquals(Waypoint.DEFAULT_COLOR, decoded.get(i).color(),
                    "color must reset to default at index " + i);
        }
    }

    @Test
    void includeColorsFalseDoesNotRestoreAutoGradientColors() {
        WaypointGroup g = WaypointGroup.create("auto gradient", "z");
        g.setGradientMode(WaypointGroup.GradientMode.AUTO);
        for (int i = 0; i < 5; i++) {
            g.add(Waypoint.at(i, 70, i));
        }

        WaypointCodec.Options stripped = WaypointCodec.Options.builder()
                .includeColors(false)
                .includeGroupMeta(true)
                .build();
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g), stripped)).get(0);

        assertEquals(WaypointGroup.GradientMode.MANUAL, decoded.gradientMode(),
                "stripping colors must also suppress AUTO gradient restoration");
        for (int i = 0; i < decoded.size(); i++) {
            assertEquals(Waypoint.DEFAULT_COLOR, decoded.get(i).color(),
                    "auto gradient must not recolor stripped export at index " + i);
        }
    }

    @Test
    void includeRadiiFalseStripsCustomPerWaypointRadius() {
        WaypointGroup g = WaypointGroup.create("R", "z");
        g.add(new Waypoint(0, 70, 0, "", Waypoint.DEFAULT_COLOR, 0, 8.5));
        g.add(new Waypoint(1, 70, 1, "", Waypoint.DEFAULT_COLOR, 0, 12.0));

        WaypointCodec.Options stripped = WaypointCodec.Options.builder()
                .includeRadii(false).build();
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g), stripped)).get(0);
        for (int i = 0; i < decoded.size(); i++) {
            assertEquals(0.0, decoded.get(i).customRadius(), 1e-6,
                    "custom radius must clear at index " + i);
        }
    }

    @Test
    void includeWaypointFlagsFalseStripsPerWaypointFlagBits() {
        WaypointGroup g = WaypointGroup.create("R", "z");
        g.add(new Waypoint(0, 70, 0, "", Waypoint.DEFAULT_COLOR,
                Waypoint.FLAG_LOCKED_COLOR | Waypoint.FLAG_HIDE_BEACON, 0));

        WaypointCodec.Options stripped = WaypointCodec.Options.builder()
                .includeColors(false)
                .includeWaypointFlags(false)
                .build();
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g), stripped)).get(0);
        assertEquals(0, decoded.get(0).flags(),
                "flag bits must reset to 0 when includeWaypointFlags is off");
    }

    @Test
    void includeGroupMetaFalseStripsGradientLoadModeAndDefaultRadius() {

        WaypointGroup g = WaypointGroup.create("R", "z");
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        g.setDefaultRadius(7.5);
        g.add(new Waypoint(0, 70, 0, "", Waypoint.DEFAULT_COLOR, 0, 0));

        WaypointCodec.Options stripped = WaypointCodec.Options.builder()
                .includeGroupMeta(false).build();
        WaypointGroup decoded = WaypointCodec.decode(WaypointCodec.encode(List.of(g), stripped)).get(0);
        assertEquals(WaypointGroup.GradientMode.MANUAL, decoded.gradientMode(),
                "colorless metadata stripping must not restore AUTO gradient");
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, decoded.loadMode(),
                "load mode must default to SEQUENCE when group meta is dropped");
        assertEquals(3.0, decoded.defaultRadius(), 1e-6,
                "default radius must reset to 3.0 when group meta is dropped");
    }

    @Test
    void granularStripProducesSmallerPayloadThanFullExport() {
        WaypointGroup g = WaypointGroup.create("R", "z");
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        g.setDefaultRadius(8.0);
        for (int i = 0; i < 10; i++) {
            g.add(new Waypoint(i, 70 + i, i * 2, "p" + i,
                    0xAA0000 | i, Waypoint.FLAG_LOCKED_COLOR, 4.5));
        }

        int full = WaypointCodec.encode(List.of(g),
                WaypointCodec.Options.builder()
                        .includeNames(true).includeColors(true).includeRadii(true)
                        .includeWaypointFlags(true).includeGroupMeta(true).build()).length();
        int stripped = WaypointCodec.encode(List.of(g),
                WaypointCodec.Options.builder()
                        .includeNames(false).includeColors(false).includeRadii(false)
                        .includeWaypointFlags(false).includeGroupMeta(false).build()).length();
        assertTrue(stripped < full,
                "all-toggles-off must beat all-toggles-on; stripped=" + stripped + " full=" + full);
    }

    @Test
    void noOptionalWaypointFieldsOmitTheBodyBlock() {
        WaypointGroup g = WaypointGroup.create("plain", "dungeon_f7");
        for (int i = 0; i < 20; i++) {
            g.add(new Waypoint(100 + i, 70, 200 + i, "", Waypoint.DEFAULT_COLOR, 0, 0));
        }

        DecodeDebug.GroupDebug debug = WaypointCodec.debugDecode(
                WaypointCodec.encode(List.of(g), WaypointCodec.Options.NO_NAMES.toBuilder()
                        .label("bodyless test")
                        .build())).groups().get(0);

        assertEquals(0, debug.bodyBlockBytes(),
                "a route with no optional waypoint fields should not spend one zero flag byte per point");
        assertEquals(20, debug.waypoints().size(),
                "debug still materializes default waypoint bodies for inspection");
    }

    @Test
    void uniqueWaypointNamesAreInlinedInsteadOfPooled() {
        WaypointGroup g = WaypointGroup.create("route", "dungeon_f7");
        g.add(new Waypoint(0, 70, 0, "alpha", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(1, 70, 1, "bravo", Waypoint.DEFAULT_COLOR, 0, 0));

        DecodeDebug debug = WaypointCodec.debugDecode(
                WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES));

        assertFalse(debug.stringPool().contains("alpha"));
        assertFalse(debug.stringPool().contains("bravo"));
        assertEquals("alpha", debug.decodedGroups().get(0).get(0).name());
        assertEquals("bravo", debug.decodedGroups().get(0).get(1).name());
    }

    @Test
    void generalCodecPoolsRepeatedWaypointNames() throws Exception {
        WaypointGroup g = WaypointGroup.create("route", "dungeon_f7");
        g.add(new Waypoint(0, 70, 0, "Terminal", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(1, 70, 1, "Terminal", Waypoint.DEFAULT_COLOR, 0, 0));

        DecodeDebug debug = WaypointCodec.debugDecode(
                WaypointCodec.MAGIC + V10GeneralRouteCodec.encodeCandidate(
                        List.of(g), WaypointCodec.Options.WITH_NAMES).transport());

        assertTrue(debug.stringPool().contains("Terminal"),
                "repeated names should still be pooled so they are stored once");
        assertEquals("Terminal", debug.decodedGroups().get(0).get(0).name());
        assertEquals("Terminal", debug.decodedGroups().get(0).get(1).name());
    }

    @Test
    void knownZoneIdsUseTheBuiltInDictionary() {
        WaypointGroup g = WaypointGroup.create("route", "dungeon_f7");
        g.add(Waypoint.at(0, 70, 0));

        DecodeDebug debug = WaypointCodec.debugDecode(
                WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES));

        assertFalse(debug.stringPool().contains("dungeon_f7"),
                "known zones should be encoded as dictionary refs, not pool strings");
        assertEquals("dungeon_f7", debug.decodedGroups().get(0).zoneId());
    }

    @Test
    void unknownZoneIdsStillRoundTripThroughTheStringPool() {
        WaypointGroup g = WaypointGroup.create("route", "custom_event_zone");
        g.add(Waypoint.at(0, 70, 0));

        DecodeDebug debug = WaypointCodec.debugDecode(
                WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES));

        assertTrue(debug.stringPool().contains("custom_event_zone"),
                "unknown zones need the pool so custom/user-created zones survive");
        assertEquals("custom_event_zone", debug.decodedGroups().get(0).zoneId());
    }

    @Test
    void stringPoolRefusesToIndexAStringItNeverStored() {
        StringPool pool = new StringPool();
        int stored = pool.intern("route");

        assertEquals(stored, pool.index("route"));
        assertThrows(IllegalStateException.class, () -> pool.index("other"));
    }

    @Test
    void labelSanitizationStripsSectionSignsAndCapsVisibleChars() {

        String hostile = "\u00A7c" + "Pwned " + "\u00A74".repeat(5);
        String sanitized = WaypointCodec.Options.sanitizeLabel(hostile);
        assertFalse(sanitized.contains("\u00A7"),
                "section signs must be stripped, got: " + sanitized);

        String giant = "x".repeat(1000);
        String capped = WaypointCodec.Options.sanitizeLabel(giant);
        assertTrue(capped.length() <= WaypointCodec.Options.MAX_LABEL_CHARS,
                "label must be capped at MAX_LABEL_CHARS; got " + capped.length());

        String crossingPair = WaypointCodec.Options.sanitizeLabel("a".repeat(63) + "\uD83D\uDE80");
        assertEquals("a".repeat(63), crossingPair,
                "truncation must drop, not split, a surrogate pair at the boundary");
        String fittingPair = WaypointCodec.Options.sanitizeLabel("a".repeat(62) + "\uD83D\uDE80");
        assertTrue(fittingPair.endsWith("\uD83D\uDE80"));
    }

    @Test
    void autoModeBeatsAbsoluteOnYoyoRouteInsideFixedBounds() {

        WaypointGroup g = WaypointGroup.create("yoyo", "z");
        g.add(new Waypoint(0, 0, 0, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(2000, 100, 2000, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(0, 0, 0, "", Waypoint.DEFAULT_COLOR, 0, 0));

        int vector   = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR);
        int absolute = forcedLen(g, WaypointCodec.PackingMode.FORCE_ABSOLUTE);
        int fixed    = forcedLen(g, WaypointCodec.PackingMode.FORCE_FIXED);
        int fit      = forcedLen(g, WaypointCodec.PackingMode.FORCE_FIT);
        int vectorAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR_AXIS_SEPARATED);
        int deltaFitAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_DELTA_FIT_AXIS_SEPARATED);
        int auto     = WaypointCodec.encodeV9(
                List.of(g), WaypointCodec.Options.WITH_NAMES).length();

        assertTrue(auto <= vector && auto <= absolute && auto <= fixed && auto <= fit
                        && auto <= vectorAxis && auto <= deltaFitAxis,
                "AUTO must pick the smallest; auto=" + auto + " vector=" + vector
                        + " absolute=" + absolute + " fixed=" + fixed + " fit=" + fit
                        + " vectorAxis=" + vectorAxis + " deltaFitAxis=" + deltaFitAxis);
    }

    @Test
    void autoModeNoWorseThanEitherWhenCoordsExceedFixedBounds() {

        WaypointGroup g = WaypointGroup.create("yoyo_far", "z");
        g.add(new Waypoint(0, 0, 0, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(1_000_000, 100, 1_000_000, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(0, 0, 0, "", Waypoint.DEFAULT_COLOR, 0, 0));

        int vector   = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR);
        int absolute = forcedLen(g, WaypointCodec.PackingMode.FORCE_ABSOLUTE);
        int fit      = forcedLen(g, WaypointCodec.PackingMode.FORCE_FIT);
        int vectorAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR_AXIS_SEPARATED);
        int deltaFitAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_DELTA_FIT_AXIS_SEPARATED);
        int auto     = WaypointCodec.encodeV9(
                List.of(g), WaypointCodec.Options.WITH_NAMES).length();

        assertTrue(auto <= vector && auto <= absolute && auto <= fit
                        && auto <= vectorAxis && auto <= deltaFitAxis,
                "AUTO must not be worse than any eligible forced mode; auto=" + auto
                        + " vector=" + vector + " absolute=" + absolute + " fit=" + fit
                        + " vectorAxis=" + vectorAxis + " deltaFitAxis=" + deltaFitAxis);
    }

    @Test
    void autoModePicksVectorWhenWaypointsClusterFarFromOrigin() {

        WaypointGroup g = WaypointGroup.create("cluster", "z");
        int base = 2_000_000;
        for (int i = 0; i < 20; i++) {
            g.add(new Waypoint(base + i, 80, base + i * 2, "", Waypoint.DEFAULT_COLOR, 0, 0));
        }

        int vector   = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR);
        int absolute = forcedLen(g, WaypointCodec.PackingMode.FORCE_ABSOLUTE);
        int fit      = forcedLen(g, WaypointCodec.PackingMode.FORCE_FIT);
        int vectorAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR_AXIS_SEPARATED);
        int deltaFitAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_DELTA_FIT_AXIS_SEPARATED);
        int auto     = WaypointCodec.encodeV9(List.of(g), WaypointCodec.Options.WITH_NAMES).length();

        assertTrue(vector < absolute,
                "clustered route should be smaller under vector packing; vector=" + vector
                        + " absolute=" + absolute);
        assertTrue(auto <= vector && auto <= fit && auto <= vectorAxis && auto <= deltaFitAxis,
                "AUTO must not be worse than any eligible forced mode; auto=" + auto
                        + " vector=" + vector + " fit=" + fit
                        + " vectorAxis=" + vectorAxis + " deltaFitAxis=" + deltaFitAxis);
    }

    @Test
    void fitCompactRoundTripsTightGroupExactly() {

        WaypointGroup g = WaypointGroup.create("tight", "dungeon_f7");
        g.add(new Waypoint( 66, 128, 135, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint( 79, 128, 142, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint( 89, 132, 140, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint( 92, 138, 150, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(110, 140, 160, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(115, 140, 172, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(120, 140, 180, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(130, 145, 190, "", Waypoint.DEFAULT_COLOR, 0, 0));

        String encoded = WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES,
                WaypointCodec.PackingMode.FORCE_FIT);
        WaypointGroup decoded = WaypointCodec.decode(encoded).get(0);
        assertEquals(g.size(), decoded.size());
        for (int i = 0; i < g.size(); i++) {
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).y(), decoded.get(i).y(), "y@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
        }
    }

    @Test
    void fitCompactHandlesSingleValueAxis() {

        WaypointGroup g = WaypointGroup.create("flat", "z");
        g.add(new Waypoint(10, 70, 20, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(15, 70, 25, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(20, 70, 30, "", Waypoint.DEFAULT_COLOR, 0, 0));

        String encoded = WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES,
                WaypointCodec.PackingMode.FORCE_FIT);
        WaypointGroup decoded = WaypointCodec.decode(encoded).get(0);
        for (int i = 0; i < g.size(); i++) {
            assertEquals(70, decoded.get(i).y(), "y@" + i + " must decode to constant 70");
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
        }
    }

    @Test
    void fixedCompactRoundTripsCoordsExactly() {
        WaypointGroup g = WaypointGroup.create("edges", "z");
        g.add(new Waypoint(-2048, -64, -2048, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint( 2047, 447,  2047, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(    0,   0,     0, "", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint( 1234,  75,  -456, "", Waypoint.DEFAULT_COLOR, 0, 0));

        String encoded = WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES,
                WaypointCodec.PackingMode.FORCE_FIXED);
        WaypointGroup decoded = WaypointCodec.decode(encoded).get(0);
        assertEquals(g.size(), decoded.size());
        for (int i = 0; i < g.size(); i++) {
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).y(), decoded.get(i).y(), "y@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
        }
    }

    @Test
    void fixedCompactRejectsOutOfBoundsWhenForced() {
        WaypointGroup g = WaypointGroup.create("oob", "z");
        g.add(new Waypoint(100_000, 80, 100_000, "", Waypoint.DEFAULT_COLOR, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES,
                        WaypointCodec.PackingMode.FORCE_FIXED));
    }

    @Test
    void rangeDeltaForcedRoundTripsFullFidelityRoute() {
        WaypointGroup g = sampleGroup("range", "crystal_hollows");
        for (int i = 0; i < 40; i++) {
            g.add(new Waypoint(35 + i * 3, 68 + (i % 4), 9 + i * 2,
                    "p" + i, 0x55AAFF, i % 3 == 0 ? Waypoint.FLAG_HIDE_BEACON : 0,
                    i % 5 == 0 ? 4.5 : 0.0));
        }

        String encoded = WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                WaypointCodec.PackingMode.FORCE_RANGE_DELTA);
        List<WaypointGroup> decoded = WaypointCodec.decode(encoded);

        assertEquals(1, decoded.size());
        assertGroupsEqual(g, decoded.get(0));
    }

    @Test
    void anonymousCoordinateExportPreservesOrderZoneAndGroupMeta() {
        WaypointGroup g = WaypointGroup.create("Secret Route", "dwarven_mines");
        g.setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        g.setDefaultRadius(6.5);
        for (int i = 0; i < 24; i++) {
            g.add(Waypoint.at(100 + i * 2, 64 + (i % 3), -50 - i));
        }

        String encoded = WaypointCodec.encodeV9(
                List.of(g), WaypointCodec.Options.NO_NAMES);
        DecodeDebug debug = WaypointCodec.debugDecode(encoded);
        WaypointGroup decoded = WaypointCodec.decode(encoded).get(0);

        assertEquals(9, debug.version());
        assertTrue(debug.coordinateOnly(), "v6+ bit 6 marks the anonymous coordinate-only body");
        assertTrue(debug.stringPool().isEmpty(), "anonymous coordinate export should not write a string pool");
        assertEquals(1, debug.groups().size());
        assertEquals("", decoded.name(), "anonymous coordinate export intentionally omits route name");
        assertEquals(g.zoneId(), decoded.zoneId());
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, decoded.loadMode());
        assertEquals(6.5, decoded.defaultRadius(), 1e-6);
        assertEquals(g.size(), decoded.size());
        for (int i = 0; i < g.size(); i++) {
            assertEquals(g.get(i).x(), decoded.get(i).x(), "x@" + i);
            assertEquals(g.get(i).y(), decoded.get(i).y(), "y@" + i);
            assertEquals(g.get(i).z(), decoded.get(i).z(), "z@" + i);
        }
    }

    @Test
    void legacyV7PayloadsStillDecodeAfterV8Bump() throws Exception {
        WaypointGroup g = sampleGroup("legacy-v7", "dungeon_f7");
        String legacyV7 = LEGACY_V7_VECTOR_SAMPLE;
        WaypointGroup decoded = WaypointCodec.decode(legacyV7).get(0);
        DecodeDebug debug = WaypointCodec.debugDecode(legacyV7);

        assertGroupsEqual(g, decoded);
        assertEquals(V9Wire.V7, debug.version());
        assertEquals("ASCII base-91 stream + subwaypoint precision", debug.textEncoding());
    }

    @Test
    void legacyV6PayloadsStillDecodeAfterV8Bump() throws Exception {
        WaypointGroup g = sampleGroup("legacy-v6", "dungeon_f7");
        String legacyV6 = LEGACY_V6_VECTOR_SAMPLE;
        WaypointGroup decoded = WaypointCodec.decode(legacyV6).get(0);
        DecodeDebug debug = WaypointCodec.debugDecode(legacyV6);

        assertGroupsEqual(g, decoded);
        assertEquals(6, debug.version());
        assertEquals("ASCII base-91 stream + range-delta coord mode", debug.textEncoding());
    }

    @Test
    void legacyV5PayloadsStillDecodeAfterV8Bump() throws Exception {
        WaypointGroup g = sampleGroup("legacy-v5", "dungeon_f7");
        String legacyV5 = LEGACY_V5_VECTOR_SAMPLE;
        WaypointGroup decoded = WaypointCodec.decode(legacyV5).get(0);
        DecodeDebug debug = WaypointCodec.debugDecode(legacyV5);

        assertGroupsEqual(g, decoded);
        assertEquals(5, debug.version());
        assertEquals("ASCII base-91 stream + extended coord modes", debug.textEncoding());
    }

    @Test
    void legacyV8PayloadWithAChangedBodyIsNotReadAsAnOlderVersion() throws Exception {
        WaypointGroup g = sampleGroup("legacy-v8", "dungeon_f7");
        String legacyV8 = LEGACY_V8_VECTOR_SAMPLE;

        assertGroupsEqual(g, WaypointCodec.decode(legacyV8).get(0));
        assertEquals(V9Wire.V8, WaypointCodec.debugDecode(legacyV8).version());

        byte[] framed = inflateForTest(currentCompressedBody(legacyV8));
        framed[1] ^= 1;
        String damaged = encodeCompressedForTest(deflateForTest(framed));

        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.decodeFull(damaged));
        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.debugDecode(damaged));
    }

    @Test
    void allForcedModesRoundTripIdentically() {
        WaypointGroup g = sampleGroup("A", "z");
        WaypointGroup fromVector = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_VECTOR)).get(0);
        WaypointGroup fromAbsolute = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_ABSOLUTE)).get(0);
        WaypointGroup fromFixed = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_FIXED)).get(0);
        WaypointGroup fromFit = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_FIT)).get(0);
        WaypointGroup fromVectorAxis = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_VECTOR_AXIS_SEPARATED)).get(0);
        WaypointGroup fromDeltaFitAxis = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_DELTA_FIT_AXIS_SEPARATED)).get(0);
        WaypointGroup fromRangeDelta = WaypointCodec.decode(
                WaypointCodec.encode(List.of(g), FULL_FIDELITY,
                        WaypointCodec.PackingMode.FORCE_RANGE_DELTA)).get(0);
        assertGroupsEqual(g, fromVector);
        assertGroupsEqual(g, fromAbsolute);
        assertGroupsEqual(g, fromFixed);
        assertGroupsEqual(g, fromFit);
        assertGroupsEqual(g, fromVectorAxis);
        assertGroupsEqual(g, fromDeltaFitAxis);
        assertGroupsEqual(g, fromRangeDelta);
    }

    @Test
    void autoPicksMinimumOnEveryFuzzCase() {
        Random r = new Random(0xF00DF00DL);
        for (int trial = 0; trial < 20; trial++) {
            WaypointGroup g = WaypointGroup.create("t" + trial, "z");
            int n = 2 + r.nextInt(15);
            boolean fixedEligible = true;
            for (int i = 0; i < n; i++) {

                int scale = r.nextBoolean() ? 1 : 100_000;
                int x = (r.nextInt(2000) - 1000) * scale;
                int z = (r.nextInt(2000) - 1000) * scale;
                int y = r.nextInt(320);
                if (x < -2048 || x > 2047 || z < -2048 || z > 2047) fixedEligible = false;
                g.add(new Waypoint(x, y, z, "", Waypoint.DEFAULT_COLOR, 0, 0));
            }

            int vector   = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR);
            int absolute = forcedLen(g, WaypointCodec.PackingMode.FORCE_ABSOLUTE);
            int fit      = forcedLen(g, WaypointCodec.PackingMode.FORCE_FIT);
            int vectorAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_VECTOR_AXIS_SEPARATED);
            int deltaFitAxis = forcedLen(g, WaypointCodec.PackingMode.FORCE_DELTA_FIT_AXIS_SEPARATED);
            int rangeDelta = forcedLen(g, WaypointCodec.PackingMode.FORCE_RANGE_DELTA);
            int auto     = WaypointCodec.encodeV9(List.of(g), WaypointCodec.Options.WITH_NAMES).length();
            assertTrue(auto <= vector && auto <= absolute && auto <= fit
                            && auto <= vectorAxis && auto <= deltaFitAxis && auto <= rangeDelta,
                    "trial " + trial + ": auto=" + auto + " vector=" + vector
                            + " absolute=" + absolute + " fit=" + fit
                            + " vectorAxis=" + vectorAxis + " deltaFitAxis=" + deltaFitAxis
                            + " rangeDelta=" + rangeDelta);
            if (fixedEligible) {
                int fixed = forcedLen(g, WaypointCodec.PackingMode.FORCE_FIXED);
                assertTrue(auto <= fixed,
                        "trial " + trial + ": auto=" + auto + " fixed=" + fixed);
            }
        }
    }


    private static int forcedLen(WaypointGroup g, WaypointCodec.PackingMode mode) {
        return WaypointCodec.encode(List.of(g), WaypointCodec.Options.WITH_NAMES, mode).length();
    }

    private static boolean hasGroup(List<WaypointGroup> groups, String name, String zoneId, int size) {
        return groups.stream().anyMatch(g ->
                g.name().equals(name) && g.zoneId().equals(zoneId) && g.size() == size);
    }

    private static byte[] currentCompressedBody(String encoded) {
        String body = encoded.substring(WaypointCodec.MAGIC.length());
        return AsciiStreamCodec.decode(HypixelEmoteEscape.unescapeLegacy(body));
    }

    private static byte[] currentFramedBody(String encoded) throws Exception {
        return inflateV9ForTest(currentCompressedBody(encoded));
    }

    private static String encodeCompressedForTest(byte[] compressed) {
        return WaypointCodec.MAGIC
                + HypixelEmoteEscape.escapeLegacy(AsciiStreamCodec.encode(compressed));
    }

    private static byte[] appendChecksumForTest(byte[] body) {
        CRC32 checksum = new CRC32();
        checksum.update(body);
        long value = checksum.getValue();
        byte[] framed = Arrays.copyOf(body, body.length + Integer.BYTES);
        framed[body.length] = (byte) (value >>> 24);
        framed[body.length + 1] = (byte) (value >>> 16);
        framed[body.length + 2] = (byte) (value >>> 8);
        framed[body.length + 3] = (byte) value;
        return framed;
    }

    private static byte[] stripCurrentChecksum(byte[] framed) {
        return Arrays.copyOf(framed, framed.length - Integer.BYTES);
    }

    private static byte[] deflateForTest(byte[] raw) throws Exception {
        return deflateForTest(raw, CodecDictionary.bytes());
    }

    private static byte[] deflateV9ForTest(byte[] raw) throws Exception {
        return deflateForTest(raw, V9CodecDictionary.BYTES);
    }

    private static byte[] deflateForTest(byte[] raw, byte[] dictionary) throws Exception {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        deflater.setDictionary(dictionary);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream stream = new DeflaterOutputStream(out, deflater)) {
            stream.write(raw);
        } finally {
            deflater.end();
        }
        return out.toByteArray();
    }

    private static byte[] inflateForTest(byte[] compressed) throws Exception {
        return inflateForTest(compressed, CodecDictionary.bytes());
    }

    private static byte[] inflateV9ForTest(byte[] compressed) throws Exception {
        return inflateForTest(compressed, V9CodecDictionary.BYTES);
    }

    private static byte[] inflateForTest(byte[] compressed, byte[] dictionary) throws Exception {
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(compressed);
            inflater.setDictionary(dictionary);
            ByteArrayOutputStream out = new ByteArrayOutputStream(compressed.length * 2);
            byte[] buffer = new byte[256];
            while (!inflater.finished()) {
                int n = inflater.inflate(buffer);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw new IllegalArgumentException("truncated deflate stream");
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            inflater.end();
        }
    }

    private static WaypointGroup sampleGroup(String name, String zone) {
        WaypointGroup g = WaypointGroup.create(name, zone);
        g.setDefaultRadius(4.0);
        g.add(new Waypoint(10, 70, -20, "start", 0x40E0D0, 0, 0.0));
        g.add(new Waypoint(15, 71, -18, "", 0xFF5577, Waypoint.FLAG_LOCKED_COLOR, 5.0));
        g.add(new Waypoint(30, 68, 5, "boss", 0xFFDD00, Waypoint.FLAG_HIDE_BEACON, 0.0));
        return g;
    }

    private static void assertGroupsEqual(WaypointGroup expected, WaypointGroup actual) {
        assertEquals(expected.name(), actual.name(), "name");
        assertEquals(expected.zoneId(), actual.zoneId(), "zoneId");

        assertTrue(actual.enabled(), "decoded groups always import enabled");
        assertEquals(0, actual.currentIndex(), "decoded groups always start at index 0");
        assertEquals(expected.defaultRadius(), actual.defaultRadius(), 1e-6, "defaultRadius");
        assertEquals(expected.gradientMode(), actual.gradientMode(), "gradientMode");
        assertEquals(expected.loadMode(), actual.loadMode(), "loadMode");
        assertEquals(expected.skipAheadEnabled(), actual.skipAheadEnabled(), "skipAheadEnabled");
        assertEquals(expected.staticColor(), actual.staticColor(), "staticColor");
        assertEquals(expected.gradientStartColor(), actual.gradientStartColor(), "gradientStartColor");
        assertEquals(expected.gradientEndColor(), actual.gradientEndColor(), "gradientEndColor");
        assertEquals(expected.size(), actual.size(), "size");

        boolean looseColor = expected.gradientMode() == WaypointGroup.GradientMode.AUTO;
        for (int i = 0; i < expected.size(); i++) {
            Waypoint e = expected.get(i);
            Waypoint a = actual.get(i);
            assertEquals(e.x(), a.x(), "x@" + i);
            assertEquals(e.y(), a.y(), "y@" + i);
            assertEquals(e.z(), a.z(), "z@" + i);
            assertEquals(e.preciseX(), a.preciseX(), "preciseX@" + i);
            assertEquals(e.preciseY(), a.preciseY(), "preciseY@" + i);
            assertEquals(e.preciseZ(), a.preciseZ(), "preciseZ@" + i);
            assertEquals(e.name(), a.name(), "name@" + i);
            assertEquals(e.flags(), a.flags(), "flags@" + i);
            assertEquals(e.customRadius(), a.customRadius(), 1e-6, "customRadius@" + i);
            if (!looseColor || e.hasFlag(Waypoint.FLAG_LOCKED_COLOR)) {
                assertEquals(e.color(), a.color(), "color@" + i);
            }
        }
    }
}
