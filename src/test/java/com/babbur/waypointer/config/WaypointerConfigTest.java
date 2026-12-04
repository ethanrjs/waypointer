package com.babbur.waypointer.config;

import com.babbur.waypointer.codec.AsciiStreamCodec;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.babbur.waypointer.placement.PlayerWaypointPlacement;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointerConfigTest {

    @Test
    void defaultReachRadiusListenerSeesSettingImportAndResetChanges() {
        var config = new WaypointerConfig();
        List<double[]> changes = new ArrayList<>();
        config.setDefaultReachRadiusListener((previous, current) -> changes.add(new double[]{previous, current}));

        config.setDefaultReachRadius(5.0);
        config.setDefaultReachRadius(5.0);
        var imported = new WaypointerConfig();
        imported.setDefaultReachRadius(40.0);
        config.replaceShareableSettingsWith(imported);
        config.resetToDefaults();

        assertEquals(3, changes.size());
        assertArrayEquals(new double[]{3.0, 5.0}, changes.get(0));
        assertArrayEquals(new double[]{5.0, 40.0}, changes.get(1));
        assertArrayEquals(new double[]{40.0, 3.0}, changes.get(2));
        assertTrue(config.routesFollowDefaultReachRadius());
    }

    @Test
    void coordinateShareHelperDefaultsAndRoundTrips() throws Exception {
        var config = new WaypointerConfig();
        assertTrue(config.coordinateShareHelper());
        config.setCoordinateShareHelper(false);
        assertFalse(WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)).coordinateShareHelper());
        assertFalse(V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)).coordinateShareHelper());
        var copied = new WaypointerConfig();
        copied.replaceWith(config);
        assertFalse(copied.coordinateShareHelper());
        copied.resetToDefaults();
        assertTrue(copied.coordinateShareHelper());
        copied.disableAllSettings();
        assertFalse(copied.coordinateShareHelper());
    }

    @Test
    void menuOpacityIsLocalClampedAndSurvivesConfigImports(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("config.json");
        WaypointerConfig config = WaypointerConfig.load(file);
        assertEquals(1.0, config.menuOpacity());
        config.setMenuOpacity(0.05);
        assertEquals(0.2, config.menuOpacity());
        config.setMenuOpacity(Double.NaN);
        assertEquals(0.2, config.menuOpacity());
        config.setMenuOpacity(0.6);
        config.flush();
        assertEquals(0.6, WaypointerConfig.load(file).menuOpacity());

        WaypointerConfig imported = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config));
        assertEquals(1.0, imported.menuOpacity(), "config codes do not carry a personal display preference");
        config.replaceWith(imported);
        assertEquals(0.6, config.menuOpacity(), "importing someone's config keeps this PC's menu opacity");
        config.resetToDefaults();
        assertEquals(1.0, config.menuOpacity());
    }

    @Test
    void minimapPlacementAndDetectionsPersistLocallyAndReset(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("config.json");
        WaypointerConfig config = WaypointerConfig.load(file);
        assertEquals(1.0, config.minimapScale());
        assertFalse(config.minimapCustomPosition());
        assertTrue(config.crystalHollowsDetectionEnabled("odawa"));
        config.setMinimapScale(1.35);
        config.setMinimapCustomPosition(true);
        config.setMinimapPositionX(0.75);
        config.setMinimapPositionY(0.4);
        config.setCrystalHollowsDetectionEnabled("odawa", false);
        config.setCrystalHollowsDetectionEnabled("king_yolkar", false);
        config.flush();
        WaypointerConfig restored = WaypointerConfig.load(file);
        assertEquals(1.35, restored.minimapScale());
        assertTrue(restored.minimapCustomPosition());
        assertEquals(0.75, restored.minimapPositionX());
        assertEquals(0.4, restored.minimapPositionY());
        assertFalse(restored.crystalHollowsDetectionEnabled("odawa"));
        assertFalse(restored.crystalHollowsDetectionEnabled("king_yolkar"));
        restored.replaceShareableSettingsWith(new WaypointerConfig());
        assertEquals(1.35, restored.minimapScale());
        assertTrue(restored.minimapCustomPosition());
        assertFalse(restored.crystalHollowsDetectionEnabled("odawa"));
        restored.setCrystalHollowsDetectionEnabled("odawa", true);
        restored.flush();
        assertFalse(Files.readString(file).contains("\"odawa\""));
        restored.resetToDefaults();
        assertEquals(1.0, restored.minimapScale());
        assertFalse(restored.minimapCustomPosition());
        assertEquals(0.0, restored.minimapPositionX());
        assertEquals(0.0, restored.minimapPositionY());
        assertTrue(restored.crystalHollowsDetectionEnabled("king_yolkar"));
    }

    @Test
    void minimapPlacementRejectsNonFiniteValuesAndNormalizesSavedSettings() {
        WaypointerConfig config = WaypointerConfig.fromJson("""
                {"minimapScale":"NaN","minimapPositionX":-1,"minimapPositionY":9,
                 "crystalHollowsDetections":{"odawa":false,"king_yolkar":null,"xalx":"false"}}
                """);
        assertEquals(1.0, config.minimapScale());
        assertEquals(0.0, config.minimapPositionX());
        assertEquals(1.0, config.minimapPositionY());
        assertFalse(config.crystalHollowsDetectionEnabled("odawa"));
        assertTrue(config.crystalHollowsDetectionEnabled("king_yolkar"));
        assertTrue(config.crystalHollowsDetectionEnabled("xalx"));
        config.setMinimapScale(9);
        assertEquals(2.0, config.minimapScale());
        config.setMinimapScale(Double.NaN);
        assertEquals(2.0, config.minimapScale());
        config.setMinimapScale(-9);
        assertEquals(0.5, config.minimapScale());
        config.setMinimapPositionX(Double.POSITIVE_INFINITY);
        assertEquals(0.0, config.minimapPositionX());
        config.setMinimapCustomPosition(true);
        config.setCrystalHollowsMinimapCorner(3);
        assertFalse(config.minimapCustomPosition());
        assertEquals(3, config.crystalHollowsMinimapCorner());
    }

    @Test
    void painterIsAlwaysAvailable() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        WaypointPaint paint = WaypointPaint.solid(0x123456);
        config.setWaypointPainterDefaultPaint(paint);
        config.setBoxStyle(WaypointerConfig.BoxStyle.PAINT);
        assertEquals(WaypointerConfig.BoxStyle.PAINT, config.effectiveBoxStyle());
        assertEquals(WaypointerConfig.BoxStyle.PAINT, config.boxStyle());
        assertEquals(paint, config.waypointPainterDefaultPaint());
        assertEquals(WaypointerConfig.BoxStyle.PAINT,
                WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)).boxStyle());
    }

    @Test
    void antialiasingDefaultsOnAndSurvivesConfigSharing() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertTrue(config.renderAntialiasing());
        assertTrue(WaypointerConfig.fromJson("{\"configSchemaVersion\":7}").renderAntialiasing());
        config.setRenderAntialiasing(false);
        assertFalse(WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)).renderAntialiasing());
        assertFalse(V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)).renderAntialiasing());
        WaypointerConfig replacement = new WaypointerConfig();
        replacement.replaceShareableSettingsWith(config);
        assertFalse(replacement.renderAntialiasing());
        replacement.resetToDefaults();
        assertTrue(replacement.renderAntialiasing());
        replacement.disableAllSettings();
        assertFalse(replacement.renderAntialiasing());
    }

    @Test
    void skipFadeDurationSurvivesSharingAndResetsToInstant() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertEquals(0, config.waypointSkipFadeMs());
        config.setWaypointSkipFadeMs(200);
        assertEquals(200, WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)).waypointSkipFadeMs());
        assertEquals(200, V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)).waypointSkipFadeMs());
        WaypointerConfig replacement = new WaypointerConfig();
        replacement.replaceShareableSettingsWith(config);
        assertEquals(200, replacement.waypointSkipFadeMs());
        replacement.resetToDefaults();
        assertEquals(0, replacement.waypointSkipFadeMs());
        config.setWaypointSkipFadeMs(-1);
        assertEquals(0, config.waypointSkipFadeMs());
        config.setWaypointSkipFadeMs(Integer.MAX_VALUE);
        assertEquals(5000, config.waypointSkipFadeMs());
    }

    @Test
    void corruptConfigIsQuarantinedBeforeDefaultsCanBeSaved(@TempDir Path dir)
            throws IOException {
        Path file = dir.resolve("config.json");
        String corrupt = "{ definitely not valid JSON";
        Files.writeString(file, corrupt);

        WaypointerConfig config = WaypointerConfig.load(file);

        Path quarantine = dir.resolve("config.json.invalid");
        assertFalse(Files.exists(file));
        assertEquals(corrupt, Files.readString(quarantine));

        config.setShowTracer(false);
        config.flush();

        assertTrue(Files.exists(file));
        assertFalse(WaypointerConfig.load(file).showTracer());
        assertEquals(corrupt, Files.readString(quarantine));
    }

    @Test
    void oneUnreadableValueFallsBackToItsDefaultAndKeepsEveryOtherSetting(@TempDir Path dir)
            throws IOException {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {
                  "configSchemaVersion": 9,
                  "showTracer": false,
                  "defaultReachRadius": "wide",
                  "etherwarpAlignmentSound": "Not A Sound!"
                }
                """);

        WaypointerConfig config = WaypointerConfig.load(file);

        assertFalse(config.showTracer(), "readable settings survive");
        assertEquals(new WaypointerConfig().defaultReachRadius(), config.defaultReachRadius());
        assertEquals("", config.etherwarpAlignmentSound());
        assertTrue(Files.exists(file));
        assertFalse(Files.exists(dir.resolve("config.json.invalid")));
    }

    @Test
    void futureSchemaIsRejectedBeforeDeserialization() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> WaypointerConfig.fromJson(
                        "{\"configSchemaVersion\":10,\"unknownFutureSetting\":{}}"));

        assertTrue(failure.getMessage().contains("schema version 10"));
        assertTrue(failure.getMessage().contains("supported version 9"));
    }

    @Test
    void futureSchemaConfigIsPreservedAndAllWritesStayBlocked(@TempDir Path dir)
            throws IOException {
        Path file = dir.resolve("config.json");
        String future = "{\n  \"configSchemaVersion\": 10,\n"
                + "  \"unknownFutureSetting\": {\"sentinel\": true}\n}\n";
        byte[] futureBytes = future.getBytes(StandardCharsets.UTF_8);
        Files.write(file, futureBytes);

        WaypointerConfig config = WaypointerConfig.load(file);

        assertEquals(9, config.configSchemaVersion());
        assertTrue(config.showTracer());
        config.setShowTracer(false);
        config.save();
        config.flush();
        config.resetToDefaults();
        config.disableAllSettings();
        config.replaceShareableSettingsWith(new WaypointerConfig());
        config.flush();

        assertTrue(Files.exists(file));
        assertArrayEquals(futureBytes, Files.readAllBytes(file));
        assertFalse(Files.exists(dir.resolve("config.json.invalid")));
    }

    @Test
    void legacyMigrationIsPersistedWithCurrentSchema(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{\"configSchemaVersion\":4,\"irisShaderHudFallback\":false}");

        WaypointerConfig config = WaypointerConfig.load(file);
        config.flush();

        String persisted = Files.readString(file);
        assertTrue(persisted.contains("\"configSchemaVersion\": 9"));
        assertTrue(persisted.contains("\"irisShaderHudFallback\": true"));
    }

    @Test
    void failedConfigWriteRemainsDirtyAndFlushCanRetry(@TempDir Path dir)
            throws IOException {
        Path blockedParent = dir.resolve("not-a-directory");
        Files.writeString(blockedParent, "block directory creation");
        Path file = blockedParent.resolve("config.json");
        WaypointerConfig config = WaypointerConfig.load(file);
        config.setShowTracer(false);

        assertThrows(UncheckedIOException.class, config::flush);

        Files.delete(blockedParent);
        Files.createDirectory(blockedParent);
        config.flush();

        assertFalse(WaypointerConfig.load(file).showTracer());
    }

    @Test
    void waypointPainterPalettePersistsAndDefensivelyCopies() {
        WaypointerConfig config = new WaypointerConfig();
        int[] palette = WaypointPaint.defaultPalette(0xAA123456);
        palette[5] = 0xCCABCDEF;

        config.setWaypointPainterPalette(palette);
        palette[5] = 0;
        int[] stored = config.waypointPainterPalette();
        assertEquals(0xABCDEF, stored[5]);
        stored[5] = 0;
        assertEquals(0xABCDEF, config.waypointPainterPalette()[5]);

        WaypointerConfig restarted = WaypointerConfig.fromJson(
                "{\"waypointPainterPalette\":"
                        + Arrays.toString(config.waypointPainterPalette()) + "}");
        assertArrayEquals(config.waypointPainterPalette(), restarted.waypointPainterPalette());

        restarted.resetToDefaults();
        assertArrayEquals(WaypointPaint.defaultPalette(Waypoint.DEFAULT_COLOR),
                restarted.waypointPainterPalette());
    }

    @Test
    void applyAllDefaultPaintSurvivesConfigReloadForFutureRoutes() {
        int[] palette = WaypointPaint.defaultPalette(0x123456);
        byte[] pixels = new byte[WaypointPaint.PIXEL_COUNT];
        pixels[WaypointPaint.pixelOffset(WaypointPaint.Face.UP, 2, 3)] = 5;
        WaypointPaint paint = new WaypointPaint(palette, pixels);

        WaypointerConfig restarted = WaypointerConfig.fromJson(
                "{\"waypointPainterDefaultPalette\":" + Arrays.toString(palette)
                        + ",\"waypointPainterDefaultPixels\":\"" + paint.pixelsBase64() + "\"}");

        assertEquals(paint, restarted.waypointPainterDefaultPaint());
        restarted.resetToDefaults();
        assertNull(restarted.waypointPainterDefaultPaint());
    }

    @Test
    void formerAnimatedDefaultPaintLoadsItsStoredFirstFrame() {
        WaypointPaint first = WaypointPaint.solid(0x123456);
        JsonObject json = new JsonObject();
        json.add("waypointPainterDefaultPalette", new Gson().toJsonTree(first.paletteCopy()));
        json.addProperty("waypointPainterDefaultPixels", first.pixelsBase64());
        json.add("waypointPainterDefaultAnimation", new JsonObject());
        WaypointerConfig restarted = WaypointerConfig.fromJson(json.toString());
        assertEquals(first, restarted.waypointPainterDefaultPaint());
        assertFalse(new Gson().toJson(restarted).contains("waypointPainterDefaultAnimation"));
    }

    @Test
    void defaultReachRadiusIsAlwaysFiniteAndBounded() {
        WaypointerConfig config = new WaypointerConfig();

        config.setDefaultReachRadius(Double.POSITIVE_INFINITY);
        assertEquals(Waypoint.DEFAULT_REACH_RADIUS, config.defaultReachRadius());

        config.setDefaultReachRadius(1_000_000.0);
        assertEquals(Waypoint.MAX_REACH_RADIUS, config.defaultReachRadius());
    }

    @Test
    void labelHeightOffsetDefaultsToHistoricalPlacement() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(0.0, config.labelHeightOffset());
    }

    @Test
    void labelHeightOffsetAcceptsLargeFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();

        config.setLabelHeightOffset(4.25);
        assertEquals(4.25, config.labelHeightOffset());

        config.setLabelHeightOffset(-99.0);
        assertEquals(-99.0, config.labelHeightOffset());

        config.setLabelHeightOffset(1_000.0);
        assertEquals(1_000.0, config.labelHeightOffset());
    }

    @Test
    void labelHeightOffsetRejectsNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();
        config.setLabelHeightOffset(42.0);

        config.setLabelHeightOffset(Double.NaN);
        assertEquals(42.0, config.labelHeightOffset());

        config.setLabelHeightOffset(Double.POSITIVE_INFINITY);
        assertEquals(42.0, config.labelHeightOffset());
    }

        @Test
    void labelAppearanceDefaultsBoundsPersistenceAndReset() {
        WaypointerConfig config = WaypointerConfig.fromJson("{}");
        assertTrue(config.labelFollowCameraEffects());
        assertEquals(1.0, config.labelOpacity());
        config.setLabelOpacity(-1);
        assertEquals(0.0, config.labelOpacity());
        config.setLabelOpacity(2);
        assertEquals(1.0, config.labelOpacity());
        config.setLabelOpacity(0.4);
        config.setLabelOpacity(Double.NaN);
        config.setLabelOpacity(Double.POSITIVE_INFINITY);
        assertEquals(0.4, config.labelOpacity());
        config.setLabelFollowCameraEffects(false);
        WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config));
        assertFalse(decoded.labelFollowCameraEffects());
        assertEquals(0.4, decoded.labelOpacity());
        WaypointerConfig copied = new WaypointerConfig();
        copied.replaceWith(decoded);
        assertFalse(copied.labelFollowCameraEffects());
        assertEquals(0.4, copied.labelOpacity());
        WaypointerConfig loaded = WaypointerConfig.fromJson("{\"labelFollowCameraEffects\":false,\"labelOpacity\":0.4}");
        assertFalse(loaded.labelFollowCameraEffects());
        assertEquals(0.4, loaded.labelOpacity());
        copied.resetToDefaults();
        assertTrue(copied.labelFollowCameraEffects());
        assertEquals(1.0, copied.labelOpacity());
    }

    @Test
    void labelScaleDefaultsToOneAndClampsSafeBounds() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(1.0, config.labelScale());

        config.setLabelScale(2.5);
        assertEquals(2.5, config.labelScale());

        config.setLabelScale(0.1);
        assertEquals(0.25, config.labelScale());

        config.setLabelScale(9.0);
        assertEquals(4.0, config.labelScale());
    }

        @Test
    void labelScaleRejectsNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();
        config.setLabelScale(1.75);

        config.setLabelScale(Double.NaN);
        assertEquals(1.75, config.labelScale());

        config.setLabelScale(Double.POSITIVE_INFINITY);
        assertEquals(1.75, config.labelScale());
    }

    @Test
    void freshConfigDefaultsToFilledOutlinedBoxes() {
        assertEquals(WaypointerConfig.BoxStyle.FILLED_OUTLINED, new WaypointerConfig().boxStyle());
        assertEquals(3, WaypointerConfig.BoxStyle.PAINT.ordinal(),
                "Paint must stay appended because config codes serialize enum ordinals");
    }

    @Test
    void nullBoxStyleFallsBackToTheDefault() {
        WaypointerConfig config = new WaypointerConfig();

        config.setBoxStyle(null);

        assertEquals(WaypointerConfig.BoxStyle.FILLED_OUTLINED, config.boxStyle());
    }

    @Test
    void savedOutlinedBoxStyleSurvivesTheDefaultChange() {
        WaypointerConfig config = WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":5,\"boxStyle\":\"OUTLINED\"}");

        assertEquals(WaypointerConfig.BoxStyle.OUTLINED, config.boxStyle());
    }

    @Test
    void nullBeaconBeamModeFallsBackToOff() {
        WaypointerConfig config = new WaypointerConfig();

        config.setBeaconBeamMode(null);

        assertEquals(WaypointerConfig.BeaconBeamMode.OFF, config.beaconBeamMode());
    }

    @Test
    void visualCustomizationDefaultsPreserveCurrentRendering() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(WaypointerConfig.BeaconBeamMode.OFF, config.beaconBeamMode());
        assertFalse(config.beaconBeamExtendsBelowWaypoint());
        assertTrue(config.showWaypointDistances());
        assertTrue(config.showLabelTextShadow());
        assertEquals(32, config.maxWaypointLabels());
        assertEquals(0.0, config.maxStaticWaypointRenderDistance());
    }

    @Test
    void beaconTextureSettingDefaultsDisablesAndResets() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.useBeaconBeamTextures());

        config.setUseBeaconBeamTextures(false);
        assertFalse(config.useBeaconBeamTextures());

        config.setUseBeaconBeamTextures(true);
        config.disableAllSettings();
        assertFalse(config.useBeaconBeamTextures());

        config.resetToDefaults();
        assertTrue(config.useBeaconBeamTextures());
    }

    @Test
    void contributorBadgesDefaultOnAndResetWithOtherToggles() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.showContributorBadges());

        config.disableAllSettings();
        assertFalse(config.showContributorBadges());

        config.resetToDefaults();
        assertTrue(config.showContributorBadges());
    }

    @Test
    void waypointChatShareButtonsDefaultOnAndResetWithOtherToggles() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.showWaypointChatShareButtons());

        config.disableAllSettings();
        assertFalse(config.showWaypointChatShareButtons());

        config.resetToDefaults();
        assertTrue(config.showWaypointChatShareButtons());
    }

    @Test
    void performanceBudgetSettersClampNegativesToDisabled() {
        WaypointerConfig config = new WaypointerConfig();

        config.setMaxWaypointLabels(75);
        assertEquals(75, config.maxWaypointLabels());

        config.setMaxWaypointLabels(-1);
        assertEquals(0, config.maxWaypointLabels());

        config.setMaxStaticWaypointRenderDistance(128.5);
        assertEquals(128.5, config.maxStaticWaypointRenderDistance());

        config.setMaxStaticWaypointRenderDistance(-20.0);
        assertEquals(0.0, config.maxStaticWaypointRenderDistance());
    }

    @Test
    void performanceDistanceBudgetRejectsNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();
        config.setMaxStaticWaypointRenderDistance(250.0);

        config.setMaxStaticWaypointRenderDistance(Double.NaN);
        assertEquals(250.0, config.maxStaticWaypointRenderDistance());

        config.setMaxStaticWaypointRenderDistance(Double.POSITIVE_INFINITY);
        assertEquals(250.0, config.maxStaticWaypointRenderDistance());
    }

    @Test
    void tempWaypointDefaultsStayInsideSupportedModes() {
        WaypointerConfig config = new WaypointerConfig();

        assertFalse(config.focusTempWaypoints());
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());
        assertTrue(config.tempWaypointsExpireByDefault());
        assertEquals(1, config.tempDefaultDurationMin());

        config.setFocusTempWaypoints(true);
        assertTrue(config.focusTempWaypoints());

        config.setTempDefaultMode(1);
        assertEquals(1, config.tempDefaultMode());

        config.setTempDefaultMode(3);
        assertEquals(3, config.tempDefaultMode());

        config.setTempDefaultMode(0);
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());

        config.setTempDefaultMode(4);
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());
    }

    @Test
    void tempWaypointExpiryToggleMapsToTimeOrLeaveDefault() {
        WaypointerConfig config = new WaypointerConfig();

        config.setTempWaypointsExpireByDefault(false);
        assertFalse(config.tempWaypointsExpireByDefault());
        assertEquals(Waypoint.TEMP_UNTIL_LEAVE, config.tempDefaultMode());
        assertEquals(0L, config.defaultTempExpiresAtMillis(1_000L));

        config.setTempWaypointsExpireByDefault(true);
        assertTrue(config.tempWaypointsExpireByDefault());
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());
        assertEquals(61_000L, config.defaultTempExpiresAtMillis(1_000L));
    }

    @Test
    void oldImplicitTempDefaultsMigrateToIssue31Defaults() {
        WaypointerConfig config = WaypointerConfig.fromJson("""
                {
                  "autoAddChatTempWaypoints": true,
                  "tempDefaultMode": 2,
                  "tempDefaultDurationMin": 10
                }
                """);

        assertFalse(config.autoAddChatTempWaypoints());
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());
        assertEquals(1, config.tempDefaultDurationMin());
    }

    @Test
    void oldConfigWithAutoAddAlreadyOffStillMigratesDurationDefault() {
        WaypointerConfig config = WaypointerConfig.fromJson("""
                {
                  "autoAddChatTempWaypoints": false,
                  "tempDefaultMode": 2,
                  "tempDefaultDurationMin": 10
                }
                """);

        assertFalse(config.autoAddChatTempWaypoints());
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());
        assertEquals(1, config.tempDefaultDurationMin());
    }

    @Test
    void currentSchemaKeepsExplicitTenMinuteTempDuration() {
        WaypointerConfig config = WaypointerConfig.fromJson("""
                {
                  "configSchemaVersion": 2,
                  "autoAddChatTempWaypoints": true,
                  "tempDefaultMode": 1,
                  "tempDefaultDurationMin": 10
                }
                """);

        assertTrue(config.autoAddChatTempWaypoints());
        assertEquals(Waypoint.TEMP_TIME, config.tempDefaultMode());
        assertEquals(10, config.tempDefaultDurationMin());
    }

    @Test
    void tempWaypointDurationClampsToOneMinuteThroughOneDay() {
        WaypointerConfig config = new WaypointerConfig();

        config.setTempDefaultDurationMin(30);
        assertEquals(30, config.tempDefaultDurationMin());

        config.setTempDefaultDurationMin(-1);
        assertEquals(1, config.tempDefaultDurationMin());

        config.setTempDefaultDurationMin(9_999);
        assertEquals(24 * 60, config.tempDefaultDurationMin());
    }
    @Test
    void tempWaypointDurationSupportsSecondGranularity() {
        WaypointerConfig config = new WaypointerConfig();

        config.setTempDefaultDurationSec(45);
        assertEquals(45, config.tempDefaultDurationSec());
        assertEquals(46_000L, config.defaultTempExpiresAtMillis(1_000L));

        config.setTempDefaultDurationSec(0);
        assertEquals(1, config.tempDefaultDurationSec());

        config.setTempDefaultDurationSec(999_999);
        assertEquals(24 * 60 * 60, config.tempDefaultDurationSec());

        config.setTempDefaultDurationMin(2);
        assertEquals(120, config.tempDefaultDurationSec());
        assertEquals(2, config.tempDefaultDurationMin());
    }

    @Test
    void colorSettersMaskAlphaChannel() {
        WaypointerConfig config = new WaypointerConfig();

        config.setTracerColor(0xAA112233);
        config.setWaypointOutlineColor(0xBB445566);
        config.setSequencePreviousWaypointColor(0xCC778899);
        config.setSequenceCurrentWaypointColor(0xDDAABBCC);
        config.setSequenceNextWaypointColor(0xEE102030);

        assertEquals(0x112233, config.tracerColor());
        assertEquals(0x445566, config.waypointOutlineColor());
        assertEquals(0x778899, config.sequencePreviousWaypointColor());
        assertEquals(0xAABBCC, config.sequenceCurrentWaypointColor());
        assertEquals(0x102030, config.sequenceNextWaypointColor());
    }

    @Test
    void outlineColorPreservesWaypointColorsByDefaultAndSupportsAFlatOverride() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.matchWaypointOutlineToWaypointColor());
        assertEquals(0x123456, config.resolvedWaypointOutlineColor(0x123456));

        config.setMatchWaypointOutlineToWaypointColor(false);
        config.setWaypointOutlineColor(0xABCDEF);
        assertEquals(0xABCDEF, config.resolvedWaypointOutlineColor(0x123456));
    }

    @Test
    void defaultWaypointColorDefaultsMasksResetsAndLoadsFromJson() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(Waypoint.DEFAULT_COLOR, config.defaultWaypointColor());

        config.setDefaultWaypointColor(0xAA112233);
        assertEquals(0x112233, config.defaultWaypointColor());

        config.resetToDefaults();
        assertEquals(Waypoint.DEFAULT_COLOR, config.defaultWaypointColor());

        WaypointerConfig loaded = WaypointerConfig.fromJson("""
                {
                  "configSchemaVersion": 3,
                  "defaultWaypointColor": 1193046
                }
                """);
        assertEquals(0x123456, loaded.defaultWaypointColor());
    }

    @Test
    void opacitySettingsClampToUnitInterval() {
        WaypointerConfig config = new WaypointerConfig();

        config.setTracerOpacity(-1.0);
        config.setBeaconOpacity(2.0);

        assertEquals(0.0, config.tracerOpacity());
        assertEquals(1.0, config.beaconOpacity());
    }

    @Test
    void opacitySettingsRejectNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();
        config.setTracerOpacity(0.7);
        config.setBeaconOpacity(0.6);

        config.setTracerOpacity(Double.NaN);
        config.setBeaconOpacity(Double.POSITIVE_INFINITY);

        assertEquals(0.7, config.tracerOpacity());
        assertEquals(0.6, config.beaconOpacity());
    }

    @Test
    void waypointOpacityDefaultsToHalfWithoutOverridingSavedValues() {
        assertEquals(0.33, WaypointerConfig.fromJson("{}").beaconOpacity());
        assertEquals(0.8, WaypointerConfig.fromJson("{\"beaconOpacity\":0.8}").beaconOpacity());
    }

    @Test
    void disableAllStopsRenderingAndTheDungeonSubsystem() {
        WaypointerConfig config = new WaypointerConfig();
        DungeonConfig dungeonConfig = new DungeonConfig();

        config.disableAllSettings(dungeonConfig);

        assertEquals(0.0, config.beaconOpacity());
        assertFalse(config.showRouteLines());
        assertFalse(config.useEtherwarpHeight());
        assertFalse(config.showDungeonEntryPathToFirstWaypoint());
        assertFalse(dungeonConfig.enabled());
        assertFalse(dungeonConfig.hideCompletedRooms());
    }

    @Test
    void tracerThicknessDefaultsToHistoricalWidthAndClampsToSafeRange() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(3.0, config.tracerThickness());

        config.setTracerThickness(6.5);
        assertEquals(6.5, config.tracerThickness());

        config.setTracerThickness(0.0);
        assertEquals(1.0, config.tracerThickness());

        config.setTracerThickness(99.0);
        assertEquals(12.0, config.tracerThickness());
    }

    @Test
    void waypointOutlineThicknessDefaultsToMarkerWidthAndClampsToSafeRange() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(5.0, config.waypointOutlineThickness());

        config.setWaypointOutlineThickness(5.5);
        assertEquals(5.5, config.waypointOutlineThickness());

        config.setWaypointOutlineThickness(0.0);
        assertEquals(1.0, config.waypointOutlineThickness());

        config.setWaypointOutlineThickness(99.0);
        assertEquals(12.0, config.waypointOutlineThickness());
    }

    @Test
    void waypointOutlineThicknessRejectsNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();
        config.setWaypointOutlineThickness(4.0);

        config.setWaypointOutlineThickness(Double.NaN);
        assertEquals(4.0, config.waypointOutlineThickness());

        config.setWaypointOutlineThickness(Double.POSITIVE_INFINITY);
        assertEquals(4.0, config.waypointOutlineThickness());
    }

    @Test
    void waypointAppearanceSettingsClampAndRejectNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();

        config.setWaypointMarkerScale(2.25);
        config.setWaypointOutlineOpacity(0.4);
        assertEquals(2.25, config.waypointMarkerScale());
        assertEquals(0.4, config.waypointOutlineOpacity());

        config.setWaypointMarkerScale(99.0);
        config.setWaypointOutlineOpacity(-1.0);
        assertEquals(3.0, config.waypointMarkerScale());
        assertEquals(0.0, config.waypointOutlineOpacity());

        config.setWaypointMarkerScale(Double.NaN);
        config.setWaypointOutlineOpacity(Double.POSITIVE_INFINITY);
        assertEquals(3.0, config.waypointMarkerScale());
        assertEquals(0.0, config.waypointOutlineOpacity());
    }

    @Test
    void tracerThicknessRejectsNonFiniteValues() {
        WaypointerConfig config = new WaypointerConfig();
        config.setTracerThickness(4.0);

        config.setTracerThickness(Double.NaN);
        assertEquals(4.0, config.tracerThickness());

        config.setTracerThickness(Double.POSITIVE_INFINITY);
        assertEquals(4.0, config.tracerThickness());
    }

    @Test
    void untouchedExportOptionsFromBeforeV11NowExportEverything() {
        String allOff = "{\"configSchemaVersion\":8,\"exportIncludeNames\":false,\"exportIncludeColors\":false,"
                + "\"exportIncludeRadii\":false,\"exportIncludeWaypointFlags\":false,"
                + "\"exportIncludeGroupMeta\":false,\"exportIncludeZone\":false}";
        WaypointerConfig migrated = WaypointerConfig.fromJson(allOff);
        assertTrue(migrated.exportIncludeNames() && migrated.exportIncludeColors()
                && migrated.exportIncludeRadii() && migrated.exportIncludeWaypointFlags()
                && migrated.exportIncludeGroupMeta() && migrated.exportIncludeZone());

        WaypointerConfig chosen = WaypointerConfig.fromJson(allOff.replace(
                "\"exportIncludeNames\":false", "\"exportIncludeNames\":true"));
        assertTrue(chosen.exportIncludeNames());
        assertFalse(chosen.exportIncludeColors(), "a mix the user picked is kept");
    }

    @Test
    void defaultExportAndDetectionTogglesStayUserFriendly() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.chatCoordDetection());
        assertFalse(config.autoAddChatTempWaypoints());
        assertTrue(config.placeNewWaypointsBelowPlayer());
        assertTrue(config.chatCodecDetection());
        assertTrue(config.dimSequenceContextWaypoints());
        assertTrue(config.exportIncludeNames());
        assertTrue(config.exportIncludeColors());
        assertTrue(config.exportIncludeRadii());
        assertTrue(config.exportIncludeWaypointFlags());
        assertTrue(config.exportIncludeGroupMeta());
        assertTrue(config.exportIncludeZone());
    }

    @Test
    void persistedExportPreferencesRemainAuthoritativeAfterDefaultChange() {
        WaypointerConfig config = WaypointerConfig.fromJson("""
                {
                  "configSchemaVersion": 6,
                  "exportIncludeNames": true,
                  "exportIncludeColors": true,
                  "exportIncludeRadii": true,
                  "exportIncludeWaypointFlags": true,
                  "exportIncludeGroupMeta": true,
                  "exportIncludeZone": true
                }
                """);

        assertTrue(config.exportIncludeNames());
        assertTrue(config.exportIncludeColors());
        assertTrue(config.exportIncludeRadii());
        assertTrue(config.exportIncludeWaypointFlags());
        assertTrue(config.exportIncludeGroupMeta());
        assertTrue(config.exportIncludeZone());
    }

    @Test
    void nearHideDefaultsOffWithFiveBlockRadiusAndClamps() {
        WaypointerConfig config = new WaypointerConfig();

        assertFalse(config.hideWaypointsNearPlayer());
        assertEquals(5.0, config.hideWaypointsNearRadius());

        config.setHideWaypointsNearPlayer(true);
        config.setHideWaypointsNearRadius(12.5);
        assertTrue(config.hideWaypointsNearPlayer());
        assertEquals(12.5, config.hideWaypointsNearRadius());

        config.setHideWaypointsNearRadius(0.0);
        assertEquals(0.5, config.hideWaypointsNearRadius());

        config.setHideWaypointsNearRadius(Double.NaN);
        assertEquals(0.5, config.hideWaypointsNearRadius());
    }

        @Test
    void labelNearHideDefaultsOffWithFiveBlockRadiusAndClamps() {
        WaypointerConfig config = new WaypointerConfig();

        assertFalse(config.hideWaypointLabelsNearPlayer());
        assertEquals(5.0, config.hideWaypointLabelsNearRadius());

        config.setHideWaypointLabelsNearPlayer(true);
        config.setHideWaypointLabelsNearRadius(9.5);
        assertTrue(config.hideWaypointLabelsNearPlayer());
        assertEquals(9.5, config.hideWaypointLabelsNearRadius());

        config.setHideWaypointLabelsNearRadius(0.0);
        assertEquals(0.5, config.hideWaypointLabelsNearRadius());

        config.setHideWaypointLabelsNearRadius(Double.NaN);
        assertEquals(0.5, config.hideWaypointLabelsNearRadius());
    }

        @Test
    void importedRouteColorDefaultsToStaticGreen() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(WaypointGroup.GradientMode.STATIC, config.importedRouteColorMode());
        assertEquals(0x00FF00, config.importedRouteDefaultColor());
    }

        @Test
    void importedRouteColorSettingsNormalizeAndDisableConsistently() {
        WaypointerConfig config = new WaypointerConfig();

        config.setImportedRouteColorMode(WaypointGroup.GradientMode.AUTO);
        assertEquals(WaypointGroup.GradientMode.AUTO, config.importedRouteColorMode());

        config.setImportedRouteColorMode(null);
        assertEquals(WaypointGroup.GradientMode.STATIC, config.importedRouteColorMode());

        config.setImportedRouteDefaultColor(0xAA112233);
        assertEquals(0x112233, config.importedRouteDefaultColor());

        config.disableAllSettings();
        assertEquals(WaypointGroup.GradientMode.MANUAL, config.importedRouteColorMode());
        assertEquals(0x112233, config.importedRouteDefaultColor());
    }

    @Test
    void routeNavigationDefaultsCoverVisibleSkipAndConnectorLines() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.skipAheadOnlyVisibleWaypoints());
        assertFalse(config.showRouteLines());
        assertFalse(config.showDungeonEntryPathToFirstWaypoint());
        assertFalse(config.showDungeonEntryPathToFollowingWaypoints());
        assertEquals(0x00FF00, config.dungeonEntryPathColor());
        assertEquals(0x00FF00, config.routeLineColor());

        config.setSkipAheadOnlyVisibleWaypoints(false);
        assertFalse(config.skipAheadOnlyVisibleWaypoints());

        config.setShowRouteLines(true);
        assertTrue(config.showRouteLines());

        config.setUseEtherwarpHeight(true);
        assertTrue(config.useEtherwarpHeight());

        config.setShowDungeonEntryPathToFirstWaypoint(true);
        assertTrue(config.showDungeonEntryPathToFirstWaypoint());

        config.setShowDungeonEntryPathToFollowingWaypoints(true);
        assertTrue(config.showDungeonEntryPathToFollowingWaypoints());

        WaypointerConfig allOnly = WaypointerConfig.fromJson("""
                {"showDungeonEntryPathToFirstWaypoint":false,"showDungeonEntryPathToFollowingWaypoints":true}
                """);
        assertTrue(allOnly.showDungeonEntryPathToFirstWaypoint(), "all waypoints includes the first");
        allOnly.setShowDungeonEntryPathToFirstWaypoint(false);
        assertFalse(allOnly.showDungeonEntryPathToFollowingWaypoints(), "turning pathfinding off turns it all off");

        config.setDungeonEntryPathColor(0xCC123456);
        assertEquals(0x123456, config.dungeonEntryPathColor());

        config.setRouteLineColor(0xAA445566);
        assertEquals(0x445566, config.routeLineColor());

        config.disableAllSettings();
        assertFalse(config.skipAheadOnlyVisibleWaypoints());
        assertFalse(config.showRouteLines());
        assertFalse(config.useEtherwarpHeight());
        assertFalse(config.showDungeonEntryPathToFirstWaypoint());
        assertFalse(config.showDungeonEntryPathToFollowingWaypoints());
    }

    @Test
    void configCodecRoundTripsRepresentativeSettings() {
        WaypointerConfig config = new WaypointerConfig();
        config.setDefaultReachRadius(7.5);
        config.setRestartRouteWhenComplete(false);
        config.setDefaultWaypointColor(0x123456);
        config.setTracerColor(0xABCDEF);
        config.setWaypointMarkerScale(1.75);
        config.setWaypointOutlineOpacity(0.35);
        config.setMatchWaypointOutlineToWaypointColor(false);
        config.setWaypointOutlineColor(0x654321);
        config.setMatchTracerToWaypointColor(false);
        config.setLabelScale(2.25);
        config.setHideWaypointLabelsNearPlayer(true);
        config.setHideWaypointLabelsNearRadius(9.5);
        config.setSkipAheadOnlyVisibleWaypoints(false);
        config.setShowRouteLines(true);
        config.setUseEtherwarpHeight(true);
        config.setShowDungeonEntryPathToFirstWaypoint(true);
        config.setShowDungeonEntryPathToFollowingWaypoints(true);
        config.setDungeonEntryPathColor(0x0A0B0C);
        config.setRouteLineColor(0x010203);
        config.setUseBeaconBeamTextures(false);
        config.setEditSounds(false);
        config.setShowEditModeSubtitle(false);
        config.setShowContributorBadges(false);
        config.setShowLabelTextShadow(false);
        config.setBoxStyle(WaypointerConfig.BoxStyle.PAINT);
        config.addChatCoordSenderBlacklist("Babbur");
        config.setImportedRouteColorMode(WaypointGroup.GradientMode.AUTO);
        config.setImportedRouteDefaultColor(0x445566);
        config.setExportIncludeColors(true);
        config.setExportIncludeRadii(true);
        config.setTempDefaultDurationMin(44);

        String code = WaypointerConfigCodec.encode(config);
        WaypointerConfig decoded = WaypointerConfigCodec.decode(code);

        assertTrue(code.startsWith(WaypointerConfigCodec.MAGIC));
        assertEquals(7.5, decoded.defaultReachRadius());
        assertFalse(decoded.restartRouteWhenComplete());
        assertEquals(0x123456, decoded.defaultWaypointColor());
        assertEquals(0xABCDEF, decoded.tracerColor());
        assertEquals(1.75, decoded.waypointMarkerScale());
        assertEquals(0.35, decoded.waypointOutlineOpacity());
        assertFalse(decoded.matchWaypointOutlineToWaypointColor());
        assertEquals(0x654321, decoded.waypointOutlineColor());
        assertFalse(decoded.matchTracerToWaypointColor());
        assertEquals(2.25, decoded.labelScale());
        assertTrue(decoded.hideWaypointLabelsNearPlayer());
        assertEquals(9.5, decoded.hideWaypointLabelsNearRadius());
        assertFalse(decoded.skipAheadOnlyVisibleWaypoints());
        assertTrue(decoded.showRouteLines());
        assertTrue(decoded.useEtherwarpHeight());
        assertTrue(decoded.showDungeonEntryPathToFirstWaypoint());
        assertTrue(decoded.showDungeonEntryPathToFollowingWaypoints());
        assertEquals(0x0A0B0C, decoded.dungeonEntryPathColor());
        assertEquals(0x010203, decoded.routeLineColor());
        assertFalse(decoded.useBeaconBeamTextures());
        assertFalse(decoded.editSounds());
        assertFalse(decoded.showEditModeSubtitle());
        assertFalse(decoded.showContributorBadges());
        assertFalse(decoded.showLabelTextShadow());
        assertEquals(WaypointerConfig.BoxStyle.PAINT, decoded.boxStyle());
        assertTrue(decoded.chatCoordSenderBlacklist().isEmpty(), "blocked players never leave in a code");
        assertEquals(WaypointGroup.GradientMode.AUTO, decoded.importedRouteColorMode());
        assertEquals(0x445566, decoded.importedRouteDefaultColor());
        assertTrue(decoded.exportIncludeColors());
        assertTrue(decoded.exportIncludeRadii());
        assertEquals(44, decoded.tempDefaultDurationMin());
    }
    @Test
    void configCodecPreservesSecondGranularityForTempDuration() {
        WaypointerConfig config = new WaypointerConfig();
        config.setTempDefaultDurationSec(75);

        WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config));

        assertEquals(75, decoded.tempDefaultDurationSec());
        assertEquals(76_000L, decoded.defaultTempExpiresAtMillis(1_000L));
    }

    @Test
    void configCodecConsumesRetiredUpdaterTagWithoutRestoringUpdaterState() throws IOException {
        String legacyCode = configCodeForRawPayload((byte) 1, (byte) 51, (byte) 0, (byte) 0);

        WaypointerConfig decoded = WaypointerConfigCodec.decode(legacyCode);

        assertTrue(decoded.showWaypointNames());
    }

    @Test
    void configCodecUsesVersionSixAndStillReadsVersionTwo() throws IOException {
        assertEquals(6, WaypointerConfigCodec.VERSION);

        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(raw)) {
            out.writeByte(2);
            out.writeByte(72);
            out.writeDouble(1.75);
            out.writeByte(0);
        }
        String versionTwoCode = configCodeForRawPayload(raw.toByteArray());

        assertEquals(1.75, WaypointerConfigCodec.decode(versionTwoCode).waypointMarkerScale());
    }

    @Test
    void legacyConfigCodesKeepHistoricalExportDefaultsWhenFieldsAreOmitted() throws IOException {
        for (int version = 1; version <= 4; version++) {
            WaypointerConfig decoded = WaypointerConfigCodec.decode(
                    configCodeForRawPayload((byte) version, (byte) 0));

            assertTrue(decoded.exportIncludeNames(), "WPC v" + version + " names");
            assertTrue(decoded.exportIncludeColors(), "WPC v" + version + " colors");
            assertTrue(decoded.exportIncludeRadii(), "WPC v" + version + " radii");
            assertTrue(decoded.exportIncludeWaypointFlags(), "WPC v" + version + " flags");
            assertTrue(decoded.exportIncludeGroupMeta(), "WPC v" + version + " group metadata");
            assertTrue(decoded.exportIncludeZone(), "WPC v" + version + " zone");
        }

        WaypointerConfig explicit = WaypointerConfigCodec.decode(configCodeForRawPayload(
                (byte) 4,
                (byte) 44, (byte) 0,
                (byte) 45, (byte) 0,
                (byte) 46, (byte) 0,
                (byte) 47, (byte) 0,
                (byte) 48, (byte) 0,
                (byte) 69, (byte) 0,
                (byte) 0));

        assertFalse(explicit.exportIncludeNames());
        assertFalse(explicit.exportIncludeColors());
        assertFalse(explicit.exportIncludeRadii());
        assertFalse(explicit.exportIncludeWaypointFlags());
        assertFalse(explicit.exportIncludeGroupMeta());
        assertFalse(explicit.exportIncludeZone());
    }

    @Test
    void versionFiveConfigCodesUseBareExportDefaultsAndHonorExplicitFields() throws IOException {
        WaypointerConfig omitted = WaypointerConfigCodec.decode(
                configCodeForRawPayload((byte) 5, (byte) 0));

        assertFalse(omitted.exportIncludeNames());
        assertFalse(omitted.exportIncludeColors());
        assertFalse(omitted.exportIncludeRadii());
        assertFalse(omitted.exportIncludeWaypointFlags());
        assertFalse(omitted.exportIncludeGroupMeta());
        assertFalse(omitted.exportIncludeZone());

        WaypointerConfig explicit = WaypointerConfigCodec.decode(configCodeForRawPayload(
                (byte) 5,
                (byte) 44, (byte) 1,
                (byte) 45, (byte) 1,
                (byte) 46, (byte) 1,
                (byte) 47, (byte) 1,
                (byte) 48, (byte) 1,
                (byte) 69, (byte) 1,
                (byte) 0));

        assertTrue(explicit.exportIncludeNames());
        assertTrue(explicit.exportIncludeColors());
        assertTrue(explicit.exportIncludeRadii());
        assertTrue(explicit.exportIncludeWaypointFlags());
        assertTrue(explicit.exportIncludeGroupMeta());
        assertTrue(explicit.exportIncludeZone());
    }

    @Test
    void legacyConfigCodeWithoutOpacityKeepsHistoricalDefault() throws IOException {
        String legacyCode = configCodeForRawPayload((byte) 1, (byte) 0);

        assertEquals(0.8, WaypointerConfigCodec.decode(legacyCode).beaconOpacity());
        assertEquals(0.33, WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(new WaypointerConfig())).beaconOpacity());
    }

    @Test
    void configCodecRejectsBadPrefixVersionAndBody() throws IOException {
        assertThrows(IllegalArgumentException.class,
                () -> WaypointerConfigCodec.decode("WP:abc"));
        assertThrows(IllegalArgumentException.class,
                () -> WaypointerConfigCodec.decode("WPC:"));
        assertThrows(IllegalArgumentException.class,
                () -> WaypointerConfigCodec.decode("WPC:not-valid-body"));

        String badVersion = configCodeForRawPayload((byte) 99, (byte) 0);
        assertThrows(IllegalArgumentException.class,
                () -> WaypointerConfigCodec.decode(badVersion));
    }

    @Test
    void configCodeReplacementResetsOmittedFieldsToDefaults() {
        WaypointerConfig live = new WaypointerConfig();
        live.setDefaultWaypointColor(0x101112);
        live.setShowRouteLines(true);
        live.setUseEtherwarpHeight(true);
        live.setImportedRouteColorMode(WaypointGroup.GradientMode.AUTO);
        live.addChatCoordSenderBlacklist("Babbur");
        live.setWaypointMarkerScale(2.5);
        live.setWaypointOutlineOpacity(0.25);
        live.setMatchWaypointOutlineToWaypointColor(false);
        live.setWaypointOutlineColor(0x123456);

        WaypointerConfig replacement = WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(new WaypointerConfig()));
        live.replaceShareableSettingsWith(replacement);

        assertEquals(Waypoint.DEFAULT_COLOR, live.defaultWaypointColor());
        assertFalse(live.showRouteLines());
        assertFalse(live.useEtherwarpHeight());
        assertEquals(WaypointGroup.GradientMode.STATIC, live.importedRouteColorMode());
        assertEquals(List.of("Babbur"), live.chatCoordSenderBlacklist(), "an imported code keeps your own list");
        assertEquals(1.0, live.waypointMarkerScale());
        assertEquals(1.0, live.waypointOutlineOpacity());
        assertTrue(live.matchWaypointOutlineToWaypointColor());
        assertEquals(Waypoint.DEFAULT_COLOR, live.waypointOutlineColor());
    }

    @Test
    void shareableConfigReplacementPreservesLocalPainterState() {
        WaypointerConfig live = new WaypointerConfig();
        int[] palette = WaypointPaint.defaultPalette(0x123456);
        byte[] pixels = new byte[WaypointPaint.PIXEL_COUNT];
        pixels[0] = 4;
        WaypointPaint paint = new WaypointPaint(palette, pixels);
        live.setWaypointPainterPalette(palette);
        live.setWaypointPainterDefaultPaint(paint);

        live.replaceShareableSettingsWith(new WaypointerConfig());

        assertArrayEquals(palette, live.waypointPainterPalette());
        assertEquals(paint, live.waypointPainterDefaultPaint());
    }

    @Test
    void resetToDefaultsRestoresWaypointAppearanceSettings() {
        WaypointerConfig config = new WaypointerConfig();
        config.setWaypointMarkerScale(2.5);
        config.setWaypointOutlineOpacity(0.25);
        config.setMatchWaypointOutlineToWaypointColor(false);
        config.setWaypointOutlineColor(0x123456);

        config.resetToDefaults();

        assertEquals(1.0, config.waypointMarkerScale());
        assertEquals(1.0, config.waypointOutlineOpacity());
        assertTrue(config.matchWaypointOutlineToWaypointColor());
        assertEquals(Waypoint.DEFAULT_COLOR, config.waypointOutlineColor());
    }

    @Test
    void chatCoordSenderBlacklistTogglesCaseInsensitively() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.addChatCoordSenderBlacklist("Babbur"));
        assertFalse(config.addChatCoordSenderBlacklist("babbur"));
        assertTrue(config.isChatCoordSenderBlacklisted("BABBUR"));
        assertEquals(List.of("Babbur"), config.chatCoordSenderBlacklist());

        assertFalse(config.toggleChatCoordSenderBlacklist("babbur"));
        assertFalse(config.isChatCoordSenderBlacklisted("Babbur"));

        assertTrue(config.toggleChatCoordSenderBlacklist("Babbur"));
        assertTrue(config.isChatCoordSenderBlacklisted("babbur"));
    }

    @Test
    void playerWaypointPlacementTargetsSupportingBlockByDefault() {
        WaypointerConfig config = new WaypointerConfig();

        PlayerWaypointPlacement.BlockPosition fullBlock = PlayerWaypointPlacement.fromPlayer(
                10.9, 65.0, -3.1, config);
        assertEquals(new PlayerWaypointPlacement.BlockPosition(10, 64, -4), fullBlock);

        PlayerWaypointPlacement.BlockPosition partialBlock = PlayerWaypointPlacement.fromPlayer(
                10.9, 64.5, -3.1, config);
        assertEquals(new PlayerWaypointPlacement.BlockPosition(10, 64, -4), partialBlock);
    }

    @Test
    void playerWaypointPlacementCanUseExactFootBlock() {
        WaypointerConfig config = new WaypointerConfig();

        config.setPlaceNewWaypointsBelowPlayer(false);
        PlayerWaypointPlacement.BlockPosition standing = PlayerWaypointPlacement.fromPlayer(
                10.9, 65.0, -3.1, config);
        assertEquals(new PlayerWaypointPlacement.BlockPosition(10, 65, -4), standing);
    }

    @Test
    void waypointTextColorMatchingDefaultsOnButCanBeDisabled() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.matchWaypointTextToWaypointColor());

        config.setMatchWaypointTextToWaypointColor(false);

        assertFalse(config.matchWaypointTextToWaypointColor());
    }

    @Test
    void dungeonFeatureFlagDefaultsOff() {
        WaypointerConfig config = new WaypointerConfig();

        assertEquals(false, config.dungeonWaypointsFeatureEnabled());
    }

    @Test
    void irisHudFallbackDefaultsOnButCanBeDisabled() {
        WaypointerConfig config = new WaypointerConfig();

        assertTrue(config.irisShaderHudFallback());

        config.setIrisShaderHudFallback(false);

        assertFalse(config.irisShaderHudFallback());
    }

    @Test
    void schemaFiveEnablesIrisFallbackOnceWithoutOverridingNewOptOuts() {
        assertTrue(WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":4,\"irisShaderHudFallback\":false}")
                .irisShaderHudFallback());
        assertFalse(WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":5,\"irisShaderHudFallback\":false}")
                .irisShaderHudFallback());
    }

    @Test
    void legacyVisibilityMigratesWithoutChangingExistingRouteContext() {
        WaypointerConfig hiddenPrevious = WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":5,\"showCompleted\":false}");
        WaypointerConfig shownPrevious = WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":5,\"showCompleted\":true}");

        assertEquals(0, hiddenPrevious.sequencePreviousWaypointCount());
        assertTrue(hiddenPrevious.showCurrentSequenceWaypoint());
        assertEquals(1, hiddenPrevious.sequenceNextWaypointCount());
        assertEquals(1, shownPrevious.sequencePreviousWaypointCount());
        assertEquals(1, shownPrevious.sequenceNextWaypointCount());
        assertEquals(1, shownPrevious.sequenceVisibility().previousLimit(80));
        assertEquals(1, shownPrevious.sequenceVisibility().nextLimit(80));
    }

    @Test
    void completedCompatibilityToggleRestoresOnePreviousStep() {
        WaypointerConfig config = new WaypointerConfig();
        assertEquals(1, config.sequencePreviousWaypointCount());
        assertEquals(1, config.sequenceNextWaypointCount());

        config.setShowCompleted(false);
        assertEquals(0, config.sequencePreviousWaypointCount());

        config.setShowCompleted(true);
        assertEquals(1, config.sequencePreviousWaypointCount());

        WaypointerConfig decoded = WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config));
        assertEquals(1, decoded.sequencePreviousWaypointCount());
        assertEquals(1, decoded.sequenceNextWaypointCount());
    }

    @Test
    void sequenceVisibilityClampsAndRoundTripsThroughConfigCode() {
        WaypointerConfig config = new WaypointerConfig();
        config.setSequencePreviousWaypointCount(99);
        config.setShowCurrentSequenceWaypoint(false);
        config.setSequenceNextWaypointCount(-4);

        WaypointerConfig decoded = WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config));

        assertEquals(32, decoded.sequencePreviousWaypointCount());
        assertFalse(decoded.showCurrentSequenceWaypoint());
        assertEquals(0, decoded.sequenceNextWaypointCount());
    }

    @Test
    void etherwarpAlignmentPreferencePersistsDisablesResetsAndReplaces() {
        WaypointerConfig config = new WaypointerConfig();
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.OFF.id(),
                config.etherwarpAlignmentSound());

        config.setEtherwarpAlignmentSound(WaypointerConfig.EtherwarpAlignmentSound.BELL.id());
        WaypointerConfig decoded = WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config));
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.BELL.id(),
                decoded.etherwarpAlignmentSound());

        config.resetToDefaults();
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.OFF.id(),
                config.etherwarpAlignmentSound());
        config.disableAllSettings();
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.OFF.id(),
                config.etherwarpAlignmentSound());

        config.setEtherwarpAlignmentSound(WaypointerConfig.EtherwarpAlignmentSound.PLING.id());
        config.replaceShareableSettingsWith(new WaypointerConfig());
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.OFF.id(),
                config.etherwarpAlignmentSound());
    }

    @Test
    void legacyEtherwarpAlignmentSoundMigrationsPreserveTheExperienceCue() {
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.OFF.id(), WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":5}").etherwarpAlignmentSound());
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.EXPERIENCE.id(), WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":6,\"etherwarpAlignmentSound\":true}")
                .etherwarpAlignmentSound());
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.OFF.id(), WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":6,\"etherwarpAlignmentSound\":false}")
                .etherwarpAlignmentSound());
        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.PLING.id(), WaypointerConfig.fromJson(
                "{\"configSchemaVersion\":7,\"etherwarpAlignmentSoundType\":\"PLING\"}")
                .etherwarpAlignmentSound());
    }

    @Test
    void legacyConfigCodeBooleanEtherwarpCueDecodesAsExperience() throws IOException {
        WaypointerConfig decoded = WaypointerConfigCodec.decode(configCodeForRawPayload(
                (byte) 4, (byte) 79, (byte) 1, (byte) 0));

        assertEquals(WaypointerConfig.EtherwarpAlignmentSound.EXPERIENCE.id(),
                decoded.etherwarpAlignmentSound());
    }

    @Test
    void soundIdsRoundTripAndRejectInvalidInput() {
        WaypointerConfig config = new WaypointerConfig();
        for (String id : List.of("block.note_block.pling", "custom:cue/ready")) {
            config.setEtherwarpAlignmentSound(id);
            assertEquals(id, WaypointerConfigCodec.decode(
                    WaypointerConfigCodec.encode(config)).etherwarpAlignmentSound());
            assertEquals(id, WaypointerConfig.fromJson(
                    new Gson().toJson(config)).etherwarpAlignmentSound());
        }
        config.setEtherwarpAlignmentSound(" minecraft:block.note_block.pling ");
        assertEquals("block.note_block.pling", config.etherwarpAlignmentSound());
        assertThrows(IllegalArgumentException.class,
                () -> config.setEtherwarpAlignmentSound("not a sound"));
        assertEquals("block.note_block.pling", config.etherwarpAlignmentSound());
        config.setEtherwarpAlignmentSound("");
        assertEquals("", config.etherwarpAlignmentSound());
    }

    @Test
    void minimapPersistsThroughBothCodecsAndRespectsDisableReset() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertFalse(config.crystalHollowsMinimap());
        assertFalse(WaypointerConfig.fromJson("{}").crystalHollowsMinimap());
        assertTrue(config.crystalHollowsMinimapLabels());
        assertEquals(144, config.crystalHollowsMinimapSize());
        assertEquals(0, config.crystalHollowsMinimapCorner());
        config.setCrystalHollowsMinimap(true);
        config.setCrystalHollowsMinimapLabels(false);
        config.setCrystalHollowsMinimapSize(224);
        config.setCrystalHollowsMinimapCorner(3);
        assertEquals(List.of(44, 45, 46, 47, 48, 69, 82, 104, 105, 106, 107),
                WaypointerConfigCodec.encodeTaggedFields(config).stream()
                        .map(WaypointerConfigCodec.TaggedField::tag).toList());
        for (WaypointerConfig decoded : List.of(
                WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)),
                V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)))) {
            assertTrue(decoded.crystalHollowsMinimap());
            assertFalse(decoded.crystalHollowsMinimapLabels());
            assertEquals(224, decoded.crystalHollowsMinimapSize());
            assertEquals(3, decoded.crystalHollowsMinimapCorner());
            WaypointerConfig copied = new WaypointerConfig();
            copied.replaceWith(decoded);
            assertEquals(WaypointerConfigCodec.encode(decoded), WaypointerConfigCodec.encode(copied));
        }
        config.resetToDefaults();
        assertFalse(config.crystalHollowsMinimap());
        assertTrue(config.crystalHollowsMinimapLabels());
        assertEquals(144, config.crystalHollowsMinimapSize());
        assertEquals(0, config.crystalHollowsMinimapCorner());
        config.setCrystalHollowsMinimapSize(180);
        config.setCrystalHollowsMinimapCorner(2);
        config.disableAllSettings();
        assertFalse(config.crystalHollowsMinimap());
        assertFalse(config.crystalHollowsMinimapLabels());
        assertEquals(180, config.crystalHollowsMinimapSize());
        assertEquals(2, config.crystalHollowsMinimapCorner());
        config.setCrystalHollowsMinimapSize(-1);
        assertEquals(96, config.crystalHollowsMinimapSize());
        config.setCrystalHollowsMinimapSize(Integer.MAX_VALUE);
        assertEquals(224, config.crystalHollowsMinimapSize());
        WaypointerConfig loaded = WaypointerConfig.fromJson("""
                {"crystalHollowsMinimap":true,"crystalHollowsMinimapLabels":false,
                 "crystalHollowsMinimapSize":1,
                 "crystalHollowsMinimapCorner":99}
                """);
        assertTrue(loaded.crystalHollowsMinimap());
        assertFalse(loaded.crystalHollowsMinimapLabels());
        assertEquals(96, loaded.crystalHollowsMinimapSize());
        assertEquals(3, loaded.crystalHollowsMinimapCorner());
    }

    @Test
    void editModePlacementReachClampsAndSurvivesConfigCodesCopiesAndReset() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertEquals(5.0, config.editModePlacementReach());
        config.setEditModePlacementReach(0.25);
        assertEquals(1.0, config.editModePlacementReach());
        config.setEditModePlacementReach(500);
        assertEquals(64.0, config.editModePlacementReach());
        config.setEditModePlacementReach(Double.NaN);
        assertEquals(5.0, config.editModePlacementReach());
        config.setEditModePlacementReach(24.5);
        assertEquals(24.5, config.editModePlacementReach());
        WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config));
        assertEquals(24.5, decoded.editModePlacementReach());
        assertEquals(24.5, V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)).editModePlacementReach());
        WaypointerConfig copied = new WaypointerConfig();
        copied.replaceWith(decoded);
        assertEquals(24.5, copied.editModePlacementReach());
        assertEquals(24.5, WaypointerConfig.fromJson("{\"editModePlacementReach\":24.5}").editModePlacementReach());
        assertEquals(5.0, WaypointerConfig.fromJson("{}").editModePlacementReach());
        copied.resetToDefaults();
        assertEquals(5.0, copied.editModePlacementReach());
        assertTrue(WaypointerConfigCodec.encodeTaggedFields(new WaypointerConfig()).stream()
                .noneMatch(field -> field.tag() == 112));
    }

    @Test
    void crystalHollowsCustomizationSurvivesConfigCodesCopiesAndReset() {
        WaypointerConfig config = new WaypointerConfig();
        assertTrue(config.crystalHollowsTracers());
        assertTrue(config.crystalHollowsCompassAutoFocus());
        config.setCrystalHollowsTracers(false);
        config.setCrystalHollowsCompassAutoFocus(false);
        WaypointerConfig decoded = WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config));
        assertFalse(decoded.crystalHollowsTracers());
        assertFalse(decoded.crystalHollowsCompassAutoFocus());
        WaypointerConfig copied = new WaypointerConfig();
        copied.replaceWith(decoded);
        assertFalse(copied.crystalHollowsTracers());
        assertFalse(copied.crystalHollowsCompassAutoFocus());
        WaypointerConfig loaded = WaypointerConfig.fromJson(
                "{\"crystalHollowsTracers\":false,\"crystalHollowsCompassAutoFocus\":false}");
        assertFalse(loaded.crystalHollowsTracers());
        assertFalse(loaded.crystalHollowsCompassAutoFocus());
        copied.resetToDefaults();
        assertTrue(copied.crystalHollowsTracers());
        assertTrue(copied.crystalHollowsCompassAutoFocus());
        copied.disableAllSettings();
        assertFalse(copied.crystalHollowsTracers());
        assertFalse(copied.crystalHollowsCompassAutoFocus());
    }

    @Test
    void crystalHollowsDefaultsDisableResetAndRoundTrip() {
        WaypointerConfig config = new WaypointerConfig();
        assertTrue(config.crystalHollowsEnabled());
        assertFalse(config.crystalHollowsStructureWaypoints());
        assertFalse(config.crystalHollowsHideStructuresFolder());
        assertTrue(config.crystalHollowsShowRoughMarkers());
        assertTrue(config.crystalHollowsEntityDetection());
        assertTrue(config.crystalHollowsChatDetection());
        assertTrue(config.crystalHollowsWishingCompassSolver());
        assertTrue(config.crystalHollowsCompassRays());
        assertTrue(config.crystalHollowsMetalDetector());
        assertTrue(config.crystalHollowsRemoteSharing());
        assertTrue(config.crystalHollowsAnnounceDetections());
        assertFalse(config.crystalHollowsNucleusWaypoints());

        config.setCrystalHollowsNucleusWaypoints(true);
        config.setCrystalHollowsMetalDetector(false);
        config.setCrystalHollowsRemoteSharing(false);
        config.setCrystalHollowsHideStructuresFolder(true);
        WaypointerConfig decoded = WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config));
        assertTrue(decoded.crystalHollowsNucleusWaypoints());
        assertFalse(decoded.crystalHollowsMetalDetector());
        assertFalse(decoded.crystalHollowsRemoteSharing());
        assertTrue(decoded.crystalHollowsHideStructuresFolder());
        assertFalse(decoded.crystalHollowsStructureWaypoints());
        assertTrue(WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(WaypointerConfig.configCodeBaseline()))
                .crystalHollowsStructureWaypoints(), "codes made before the default changed keep them on");
        WaypointerConfig copied = new WaypointerConfig();
        copied.replaceWith(decoded);
        assertFalse(copied.crystalHollowsMetalDetector());
        assertFalse(copied.crystalHollowsRemoteSharing());
        assertFalse(WaypointerConfig.fromJson("{\"crystalHollowsMetalDetector\":false}")
                .crystalHollowsMetalDetector());
        assertFalse(WaypointerConfig.fromJson("{\"crystalHollowsRemoteSharing\":false}")
                .crystalHollowsRemoteSharing());

        config.disableAllSettings();
        assertFalse(config.crystalHollowsEnabled());
        assertFalse(config.crystalHollowsCompassRays());
        assertFalse(config.crystalHollowsMetalDetector());
        assertFalse(config.crystalHollowsRemoteSharing());
        config.resetToDefaults();
        assertTrue(config.crystalHollowsEnabled());
        assertTrue(config.crystalHollowsCompassRays());
        assertTrue(config.crystalHollowsMetalDetector());
        assertTrue(config.crystalHollowsRemoteSharing());
        assertFalse(config.crystalHollowsHideStructuresFolder());
        assertFalse(config.crystalHollowsNucleusWaypoints());
    }

    @Test
    void crystalHollowsFieldsUseDistinctTagsAndRoundTripThroughV10() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        config.setCrystalHollowsEnabled(false);
        config.setCrystalHollowsStructureWaypoints(false);
        config.setCrystalHollowsShowRoughMarkers(false);
        config.setCrystalHollowsEntityDetection(false);
        config.setCrystalHollowsChatDetection(false);
        config.setCrystalHollowsWishingCompassSolver(false);
        config.setCrystalHollowsCompassRays(false);
        config.setCrystalHollowsAnnounceDetections(false);
        config.setCrystalHollowsNucleusWaypoints(true);
        config.setCrystalHollowsMetalDetector(false);
        config.setCrystalHollowsRemoteSharing(false);
        config.setCrystalHollowsHideStructuresFolder(true);

        List<Integer> crystalTags = WaypointerConfigCodec.encodeTaggedFields(config).stream()
                .map(WaypointerConfigCodec.TaggedField::tag)
                .filter(tag -> tag >= 81)
                .toList();
        assertEquals(List.of(81, 82, 83, 84, 85, 86, 87, 88, 89, 95, 102, 103), crystalTags);

        WaypointerConfig decoded = V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config));
        assertEquals(WaypointerConfigCodec.encode(config), WaypointerConfigCodec.encode(decoded));
    }

    @Test
    void chatCoordBlockButtonFollowsTheConfigLifecycle() throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertFalse(config.showChatCoordBlockButton());
        config.setShowChatCoordBlockButton(true);
        assertTrue(WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config)).showChatCoordBlockButton());
        assertTrue(V10ConfigBodyCodec.decode(
                V10ConfigBodyCodec.encode(config)).showChatCoordBlockButton());
        WaypointerConfig replacement = new WaypointerConfig();
        replacement.replaceShareableSettingsWith(config);
        assertTrue(replacement.showChatCoordBlockButton());
        replacement.disableAllSettings();
        assertFalse(replacement.showChatCoordBlockButton());
        replacement.setShowChatCoordBlockButton(true);
        replacement.resetToDefaults();
        assertFalse(replacement.showChatCoordBlockButton());
    }

    @Test
    void backwardProgressionUsesTagNinetyAndFollowsTheFullConfigLifecycle()
            throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertFalse(config.allowBackwardProgress());

        config.setAllowBackwardProgress(true);
        assertEquals(List.of(90), WaypointerConfigCodec.encodeTaggedFields(config).stream()
                .map(WaypointerConfigCodec.TaggedField::tag)
                .filter(tag -> tag >= 90)
                .toList());
        assertTrue(WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config)).allowBackwardProgress());
        assertTrue(V10ConfigBodyCodec.decode(
                V10ConfigBodyCodec.encode(config)).allowBackwardProgress());

        WaypointerConfig replacement = new WaypointerConfig();
        replacement.replaceShareableSettingsWith(config);
        assertTrue(replacement.allowBackwardProgress());
        replacement.disableAllSettings();
        assertFalse(replacement.allowBackwardProgress());
        replacement.setAllowBackwardProgress(true);
        replacement.resetToDefaults();
        assertFalse(replacement.allowBackwardProgress());
    }

    @Test
    void sequenceRoleColorsUseTagsNinetyOneThroughNinetyFourAndFollowConfigLifecycle()
            throws IOException {
        WaypointerConfig config = new WaypointerConfig();
        assertFalse(config.colorSequenceWaypointsByRole());

        config.setColorSequenceWaypointsByRole(true);
        config.setSequencePreviousWaypointColor(0x112233);
        config.setSequenceCurrentWaypointColor(0x445566);
        config.setSequenceNextWaypointColor(0x778899);

        assertEquals(List.of(91, 92, 93, 94),
                WaypointerConfigCodec.encodeTaggedFields(config).stream()
                        .map(WaypointerConfigCodec.TaggedField::tag)
                        .filter(tag -> tag >= 91)
                        .toList());
        WaypointerConfig legacyDecoded = WaypointerConfigCodec.decode(
                WaypointerConfigCodec.encode(config));
        WaypointerConfig v10Decoded = V10ConfigBodyCodec.decode(
                V10ConfigBodyCodec.encode(config));
        for (WaypointerConfig decoded : List.of(legacyDecoded, v10Decoded)) {
            assertTrue(decoded.colorSequenceWaypointsByRole());
            assertEquals(0x112233, decoded.sequencePreviousWaypointColor());
            assertEquals(0x445566, decoded.sequenceCurrentWaypointColor());
            assertEquals(0x778899, decoded.sequenceNextWaypointColor());
        }

        WaypointerConfig replacement = new WaypointerConfig();
        replacement.replaceShareableSettingsWith(config);
        assertTrue(replacement.colorSequenceWaypointsByRole());
        replacement.disableAllSettings();
        assertFalse(replacement.colorSequenceWaypointsByRole());
        replacement.setColorSequenceWaypointsByRole(true);
        replacement.resetToDefaults();
        assertFalse(replacement.colorSequenceWaypointsByRole());
        assertEquals(0x808080, replacement.sequencePreviousWaypointColor());
        assertEquals(Waypoint.DEFAULT_COLOR, replacement.sequenceCurrentWaypointColor());
        assertEquals(0x00BFFF, replacement.sequenceNextWaypointColor());
    }

    @Test
    void configCodecConsumesLegacyRouteTimesField() throws IOException {
        WaypointerConfig decoded = WaypointerConfigCodec.decode(configCodeForRawPayload(
                (byte) 3, (byte) 66, (byte) 1, (byte) 67, (byte) 1, (byte) 0));

        assertTrue(decoded.showRouteIndicesInGui());
    }

    @Test
    void compassTracersAreIndependentAndSurviveConfigLifecycle(@TempDir Path directory) throws IOException {
        WaypointerConfig defaults = new WaypointerConfig();
        assertTrue(defaults.crystalHollowsCompassTracers());
        assertTrue(WaypointerConfig.fromJson("{}").crystalHollowsCompassTracers());
        for (boolean structures : List.of(true, false)) {
            for (boolean compass : List.of(true, false)) {
                for (boolean focus : List.of(true, false)) {
                    WaypointerConfig config = new WaypointerConfig();
                    config.setCrystalHollowsTracers(structures);
                    config.setCrystalHollowsCompassTracers(compass);
                    config.setCrystalHollowsCompassAutoFocus(focus);
                    assertEquals(!compass, WaypointerConfigCodec.encodeTaggedFields(config).stream()
                            .anyMatch(field -> field.tag() == 111));
                    WaypointerConfig replaced = new WaypointerConfig();
                    replaced.replaceWith(config);
                    WaypointerConfig imported = new WaypointerConfig();
                    imported.replaceShareableSettingsWith(config);
                    for (WaypointerConfig decoded : List.of(replaced, imported,
                            WaypointerConfig.fromJson(new Gson().toJson(config)),
                            WaypointerConfigCodec.decode(WaypointerConfigCodec.encode(config)),
                            V10ConfigBodyCodec.decode(V10ConfigBodyCodec.encode(config)))) {
                        assertEquals(structures, decoded.crystalHollowsTracers());
                        assertEquals(compass, decoded.crystalHollowsCompassTracers());
                        assertEquals(focus, decoded.crystalHollowsCompassAutoFocus());
                    }
                }
            }
        }
        WaypointerConfig saved = WaypointerConfig.load(directory.resolve("config.json"));
        saved.setCrystalHollowsCompassTracers(false);
        saved.flush();
        assertFalse(WaypointerConfig.fromJson(Files.readString(directory.resolve("config.json")))
                .crystalHollowsCompassTracers());
        saved.resetToDefaults();
        assertTrue(saved.crystalHollowsCompassTracers());
        saved.disableAllSettings();
        assertFalse(saved.crystalHollowsCompassTracers());
    }

    @Test
    void retiredTag108IsReservedAndHistoricalConfigsRemainReadable() throws IOException {
        assertFalse(WaypointerConfigCodec.isActiveFieldTag(108));
        for (byte value : new byte[]{0, 1}) {
            WaypointerConfig legacy = WaypointerConfigCodec.decode(configCodeForRawPayload(
                    (byte) 6, (byte) 108, value, (byte) 109, (byte) 0, (byte) 110, (byte) 0, (byte) 0));
            WaypointerConfig current = V10ConfigBodyCodec.decode(new byte[]{
                    0x3A, (byte) 0xB0, 0x03, value, 0x04, 0, 0x04, 0});
            for (WaypointerConfig decoded : List.of(legacy, current)) {
                assertFalse(decoded.crystalHollowsTracers());
                assertFalse(decoded.crystalHollowsCompassAutoFocus());
                assertEquals(List.of(109, 110), WaypointerConfigCodec.encodeTaggedFields(decoded)
                        .stream().map(WaypointerConfigCodec.TaggedField::tag).toList());
            }
            WaypointerConfig json = WaypointerConfig.fromJson(
                    "{\"dianaWaypointsEnabled\":" + (value != 0) + ",\"crystalHollowsTracers\":false}");
            assertFalse(json.crystalHollowsTracers());
            assertFalse(new Gson().toJson(json).contains("dianaWaypointsEnabled"));
        }
        assertThrows(IllegalArgumentException.class, () -> WaypointerConfigCodec.decode(
                configCodeForRawPayload((byte) 6, (byte) 108)));
        assertThrows(IOException.class, () -> V10ConfigBodyCodec.decode(
                new byte[]{0x3A, (byte) 0xB0, 0x03}));
    }

    @Test
    void retiredRoutePreviewTagsStillImport() throws IOException {
        assertFalse(WaypointerConfigCodec.isActiveFieldTag(71));
        assertFalse(WaypointerConfigCodec.isActiveFieldTag(99));
        WaypointerConfig legacy = WaypointerConfigCodec.decode(configCodeForRawPayload(
                (byte) 6, (byte) 71, (byte) 1, (byte) 99, (byte) 1, (byte) 109, (byte) 0, (byte) 0));
        WaypointerConfig current = V10ConfigBodyCodec.decode(new byte[]{
                0x3A, (byte) 0x9C, 0x02, 1, 0x70, 1, (byte) 0x28, 0});
        for (WaypointerConfig decoded : List.of(legacy, current)) {
            assertFalse(decoded.crystalHollowsTracers());
            assertEquals(List.of(109), WaypointerConfigCodec.encodeTaggedFields(decoded)
                    .stream().map(WaypointerConfigCodec.TaggedField::tag).toList());
        }
        WaypointerConfig json = WaypointerConfig.fromJson(
                "{\"enableFeatureBloat\":true,\"showExportRoutePreview\":true}");
        String saved = new Gson().toJson(json);
        assertFalse(saved.contains("enableFeatureBloat") || saved.contains("showExportRoutePreview"));
    }

    private static String configCodeForRawPayload(byte... raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        try (DeflaterOutputStream deflaterOut = new DeflaterOutputStream(out, deflater)) {
            deflaterOut.write(raw);
        } finally {
            deflater.end();
        }
        return WaypointerConfigCodec.MAGIC + AsciiStreamCodec.encode(out.toByteArray());
    }
}
