package com.babbur.waypointer.render;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RenderDiagnosticsTest {

    @BeforeEach
    void enableDetailedCapture() {
        RenderDiagnostics.setDetailedCaptureEnabled(true);
    }

    @AfterEach
    void disableDetailedCapture() {
        RenderDiagnostics.setDetailedCaptureEnabled(false);
        DungeonPathTracerHandoff.clear();
    }

    private static void frame(WaypointGroup group, WaypointerConfig config) {
        DungeonPathTracerHandoff.beginFrame(RenderDiagnostics.beginFrame(List.of(group), config, false), false);
    }

    private static void submit(WaypointGroup group, boolean drawn) {
        DungeonPathTracerHandoff.recordSubmitted(group, drawn);
        RenderDiagnostics.recordDungeonPathSubmission(group, drawn);
    }

    @Test
    void dungeonPathRequiresTwoPointsBeforeItCanReplaceStraightTracer() {
        assertFalse(WaypointWorldRenderer.isDrawableDungeonEntryPath(List.of()));
        assertFalse(WaypointWorldRenderer.isDrawableDungeonEntryPath(List.of(new Vec3(0.0, 64.0, 0.0))));
        assertTrue(WaypointWorldRenderer.isDrawableDungeonEntryPath(List.of(
                new Vec3(0.0, 64.0, 0.0),
                new Vec3(5.0, 64.0, 5.0))));
    }

    @Test
    void legacyIrisHudFallbackKeepsTheStraightTracer() {
        WaypointGroup group = WaypointGroup.create("Iris", "altar");
        DungeonPathTracerHandoff.beginFrame(RenderDiagnostics.beginFrame(List.of(group), new WaypointerConfig(), true), true);
        submit(group, true);
        assertFalse(DungeonPathTracerHandoff.suppressesStraightTracer(group));
    }

    @Test
    void retainedRendererSuppressesTheStraightTracerEvenWithAShaderPack() {
        WaypointGroup group = WaypointGroup.create("Shader pack", "altar");
        // The GPU overlay draws paths under shader packs, so the Iris HUD fallback does not apply.
        DungeonPathTracerHandoff.beginFrame(RenderDiagnostics.beginFrame(List.of(group), new WaypointerConfig(), true), false);
        DungeonPathTracerHandoff.recordPrepared(group, true);
        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));
    }

    @Test
    void tracersDrawnBeforeTheWorldUseTheLastFramesDecision() {
        WaypointGroup group = WaypointGroup.create("Order", "altar");
        frame(group, new WaypointerConfig());
        submit(group, true);
        frame(group, new WaypointerConfig());
        // This frame's path has not been decided yet; last frame's decision still holds.
        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        submit(group, false);
        assertFalse(DungeonPathTracerHandoff.suppressesStraightTracer(group));
    }

    @Test
    void retainedPathPreparationSuppressesTracerBeforeActualSubmission() {
        WaypointGroup group = WaypointGroup.create("Prepared", "altar");
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        frame(group, new WaypointerConfig());

        DungeonPathTracerHandoff.recordPrepared(group, true);

        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        RenderDiagnostics.recordStraightTracerSuppressed(group);
        assertFalse(RenderDiagnostics.snapshot().groups().getFirst().dungeonPathSubmitted());
        assertEquals("dungeon path prepared; straight tracer suppressed",
                RenderDiagnostics.snapshot().groups().getFirst().finalOutcome());

        submit(group, true);

        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        assertTrue(RenderDiagnostics.snapshot().groups().getFirst().dungeonPathSubmitted());
    }

    @Test
    void failedRetainedPathSubmissionReleasesPreparedTracerSuppression() {
        WaypointGroup group = WaypointGroup.create("Failed", "altar");
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        frame(group, new WaypointerConfig());

        DungeonPathTracerHandoff.recordPrepared(group, true);
        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));

        submit(group, false);

        assertFalse(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        assertFalse(RenderDiagnostics.snapshot().groups().getFirst().dungeonPathSubmitted());
        assertEquals("nothing submitted: dungeon path submission failed",
                RenderDiagnostics.snapshot().groups().getFirst().finalOutcome());
    }

    @Test
    void preparedPathDoesNotOutliveTheFrameAfterIt() {
        WaypointGroup group = WaypointGroup.create("Stale", "altar");
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        WaypointerConfig config = new WaypointerConfig();
        frame(group, config);
        DungeonPathTracerHandoff.recordPrepared(group, true);
        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));

        frame(group, config);
        frame(group, config);

        assertFalse(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        assertFalse(RenderDiagnostics.snapshot().groups().getFirst().dungeonPathSubmitted());
    }

    @Test
    void fallbackStateWorksWithDetailedCaptureDisabled() {
        WaypointGroup group = WaypointGroup.create("Minimal", "altar");
        RenderDiagnostics.setDetailedCaptureEnabled(false);
        frame(group, new WaypointerConfig());

        submit(group, true);

        assertTrue(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        assertTrue(RenderDiagnostics.snapshot().groups().isEmpty());
        assertEquals(0L, RenderDiagnostics.snapshot().updatedAtEpochMillis());
    }

    @Test
    void cachedEmptyPathFallsThroughToStraightTracerAndReportsFinalDecision() {
        WaypointGroup group = WaypointGroup.create("Empty Path", "altar");
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        group.add(new Waypoint(5, 64, 5, "Target", Waypoint.DEFAULT_COLOR, 0, 0.0));
        frame(group, new WaypointerConfig());

        BlockPos start = new BlockPos(0, 64, 0);
        BlockPos goal = new BlockPos(5, 64, 5);
        GroundPathfinder.Diagnostics diagnostics = new GroundPathfinder.Diagnostics(
                start,
                goal,
                start,
                goal,
                GroundPathfinder.FailureReason.NO_ROUTE_WITHIN_BOUNDS,
                37,
                8_000,
                2_500_000L);
        RenderDiagnostics.recordPathLookup(
                group,
                new GroundPathfinder.PathResult(List.of(), diagnostics),
                true,
                125_000_000L);
        DungeonPathTracerHandoff.recordPrepared(group, false);
        submit(group, false);

        assertFalse(DungeonPathTracerHandoff.suppressesStraightTracer(group));
        RenderDiagnostics.recordStraightTracerSubmitted(group);

        RenderDiagnostics.GroupSnapshot snapshot = RenderDiagnostics.snapshot().groups().getFirst();
        assertEquals("hit", snapshot.path().cacheStatus());
        assertEquals(125.0, snapshot.path().cacheAgeMillis());
        assertEquals("empty", snapshot.path().result());
        assertEquals("no route within search bounds", snapshot.path().reason());
        assertEquals(37, snapshot.path().expansions());
        assertFalse(snapshot.dungeonPathSubmitted());
        assertFalse(snapshot.straightTracerSuppressed());
        assertTrue(snapshot.straightTracerSubmitted());
        assertEquals("straight tracer submitted", snapshot.finalOutcome());
    }
}
