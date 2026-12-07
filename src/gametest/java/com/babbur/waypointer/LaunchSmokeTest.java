package com.babbur.waypointer;

import com.babbur.waypointer.debug.ServerTimingDiagnostics;
import com.babbur.waypointer.screen.DiagnosticsSmokeTest;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** The smoke suite. Each check runs even when an earlier one fails; see {@link SmokeChecks}. */
@SuppressWarnings("UnstableApiUsage")
public final class LaunchSmokeTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        if (TestModes.toolModeRequested()) return;
        SmokeChecks checks;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestModes.awaitPrivateWorld(context, world);
            checks = new SmokeChecks(context);
            checks.run("route-search-input", InputSmokeTest::run);
            checks.run("diagnostics-report", check -> {
                check.waitFor(client -> ServerTimingDiagnostics.estimator()
                        .snapshot(System.nanoTime()).shortWindow().samples() >= 2, 200);
                DiagnosticsSmokeTest.run(check);
            });
            checks.run("crystal-hollows-minimap", CrystalHollowsMinimapSmokeTest::run);
            checks.run("export", ExportSmokeTest::run);
            checks.run("commands", CommandSmokeTest::run);
            checks.run("structure-editor", StructureEditorSmokeTest::run);
            checks.run("painter-history", PainterHistorySmokeTest::run);
            checks.run("settings-interaction", SettingsInteractionSmokeTest::run);
            checks.run("catalog-search", CatalogSearchSmokeTest::run);
            checks.run("my-routes-gallery", GallerySmokeTest::run);
            checks.run("metal-detector-visibility", check -> check.runOnClient(MetalDetectorSmokeTest::checkVisibility));
            checks.run("metal-detector-message", check -> check.runOnClient(MetalDetectorSmokeTest::checkMessage));
            checks.run("world-overlay", WorldOverlaySmokeTest::run);
        }
        checks.finish();
    }
}
