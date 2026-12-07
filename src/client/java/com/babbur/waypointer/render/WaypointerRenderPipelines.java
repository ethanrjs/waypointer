package com.babbur.waypointer.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.babbur.waypointer.Waypointer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

public final class WaypointerRenderPipelines {

    private static final RenderType[] linesThroughWalls = new RenderType[2];
    private static RenderType quadsThroughWalls;
    private static final RenderType[] linesDepthTested = new RenderType[2];
    private static boolean antialiasing = true;
    private static RenderType quadsDepthTested;
    private static RenderType beaconBeamThroughWalls;
    private static RenderType beaconBeamDepthTested;
    private static RenderPipeline paintedQuadsThroughWallsPipeline;
    private static RenderPipeline paintedQuadsDepthTestedPipeline;
    public static final DepthStencilState NO_DEPTH_TEST =
            new DepthStencilState(CompareOp.ALWAYS_PASS, false);
    public static final DepthStencilState DEPTH_TESTED =
            new DepthStencilState(DepthStencilState.DEFAULT.depthTest(), false);
    /** The fragment shader of every Waypointer line, in the world and on the HUD. */
    public static final Identifier LINE_FRAGMENT_SHADER =
            Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "core/lines");

    private static boolean shapedBoxEdges;

    private WaypointerRenderPipelines() {}

    public static RenderType linesThroughWalls() {
        return linesThroughWalls(antialiasing);
    }

    public static RenderType quadsThroughWalls() {
        if (quadsThroughWalls == null) quadsThroughWalls = buildQuadsType("quads_through_walls", NO_DEPTH_TEST);
        return quadsThroughWalls;
    }

    public static RenderType linesDepthTested() {
        return linesDepthTested(antialiasing);
    }

    public static RenderType quadsDepthTested() {
        if (quadsDepthTested == null) quadsDepthTested = buildQuadsType("quads_depth_tested", DEPTH_TESTED);
        return quadsDepthTested;
    }

    public static RenderType beaconBeamThroughWalls() {
        if (beaconBeamThroughWalls == null) {
            beaconBeamThroughWalls = buildBeaconBeamType(
                    "waypointer_beacon_beam_through_walls",
                    "beacon_beam_through_walls",
                    NO_DEPTH_TEST);
        }
        return beaconBeamThroughWalls;
    }

    public static RenderType beaconBeamDepthTested() {
        if (beaconBeamDepthTested == null) {
            beaconBeamDepthTested = buildBeaconBeamType(
                    "waypointer_beacon_beam_depth_tested",
                    "beacon_beam_depth_tested",
                    DEPTH_TESTED);
        }
        return beaconBeamDepthTested;
    }

    public static RenderType paintedQuads(Identifier texture, boolean depthTested) {
        RenderPipeline pipeline = depthTested
                ? paintedQuadsDepthTestedPipeline()
                : paintedQuadsThroughWallsPipeline();
        RenderSetup setup = RenderSetup.builder(pipeline)
                .withTexture("Sampler0", texture)
                .sortOnUpload()
                .createRenderSetup();
        return RenderType.create("waypointer_painted_quads_"
                + (depthTested ? "depth_" : "through_")
                + Integer.toUnsignedString(texture.hashCode()), setup);
    }

    public static void setAntialiasing(boolean enabled) {
        antialiasing = enabled;
    }

    /**
     * Whether Waypointer's own line shaders draw box edges. A shader pack replaces them with its
     * own, which only knows plain widths. Returns whether this changed.
     */
    public static boolean setShapedBoxEdges(boolean shaped) {
        boolean changed = shapedBoxEdges != shaped;
        shapedBoxEdges = shaped;
        return changed;
    }

    static boolean shapedBoxEdges() {
        return shapedBoxEdges;
    }

    /**
     * The line width to emit for a box edge. For our shaders it is negative and also holds the
     * edge's length: whole numbers up to 2^23, which a float keeps exactly.
     */
    static float packBoxEdge(float width, float length) {
        if (!shapedBoxEdges) return width;
        int quarterPixels = Math.clamp(Math.round(width * 4.0f), 1, 63);
        int lengthUnits = Math.clamp(Math.round(length * 4096.0f), 0, (1 << 17) - 1);
        return -(lengthUnits * 64.0f + quarterPixels);
    }

    public static boolean antialiasing() {
        return antialiasing;
    }

    public static RenderType linesThroughWalls(boolean smooth) {
        int index = smooth ? 1 : 0;
        if (linesThroughWalls[index] == null) {
            linesThroughWalls[index] = buildLinesType("lines_through_walls", NO_DEPTH_TEST, smooth);
        }
        return linesThroughWalls[index];
    }

    public static RenderType linesDepthTested(boolean smooth) {
        int index = smooth ? 1 : 0;
        if (linesDepthTested[index] == null) {
            linesDepthTested[index] = buildLinesType("lines_depth_tested", DEPTH_TESTED, smooth);
        }
        return linesDepthTested[index];
    }

    private static RenderType buildLinesType(String path, DepthStencilState depth, boolean smooth) {
        String name = path + (smooth ? "_smooth" : "");
        RenderPipeline pipeline = buildLinesPipeline(
                Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, name), depth, smooth);
        return RenderType.create("waypointer_" + name,
                RenderSetup.builder(pipeline).createRenderSetup());
    }

    public static RenderPipeline buildLinesPipeline(Identifier location, DepthStencilState depth,
                                                   boolean smooth) {
        var builder = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withLocation(location)
                .withDepthStencilState(depth)
                .withVertexShader(Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "core/lines"))
                .withFragmentShader(LINE_FRAGMENT_SHADER)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT));
        if (smooth) {
            Identifier shader = Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "core/antialiased_lines");
            builder.withVertexShader(shader).withShaderDefine("ANTIALIASING");
        }
        return builder.build();
    }

    private static RenderPipeline paintedQuadsThroughWallsPipeline() {
        if (paintedQuadsThroughWallsPipeline == null) {
            paintedQuadsThroughWallsPipeline = buildPaintedQuadsPipeline(
                    "painted_quads_through_walls", NO_DEPTH_TEST);
        }
        return paintedQuadsThroughWallsPipeline;
    }

    private static RenderPipeline paintedQuadsDepthTestedPipeline() {
        if (paintedQuadsDepthTestedPipeline == null) {
            paintedQuadsDepthTestedPipeline = buildPaintedQuadsPipeline(
                    "painted_quads_depth_tested", DEPTH_TESTED);
        }
        return paintedQuadsDepthTestedPipeline;
    }

    private static RenderPipeline buildPaintedQuadsPipeline(String path,
                                                             DepthStencilState depthState) {
        return buildTexturedQuadsPipeline(Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, path),
                depthState, false);
    }

    /** Untextured translucent quads (filled boxes, flat beams), drawn from both sides. */
    public static RenderPipeline buildQuadsPipeline(Identifier location, DepthStencilState depth) {
        return RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(location)
                .withDepthStencilState(depth)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withCull(false)
                .build();
    }

    /** Translucent quads textured like a beacon beam (beams and painted boxes). */
    public static RenderPipeline buildTexturedQuadsPipeline(Identifier location, DepthStencilState depth,
                                                            boolean cull) {
        return RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
                .withLocation(location)
                .withDepthStencilState(depth)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withCull(cull)
                .build();
    }

    private static RenderType buildQuadsType(String path, DepthStencilState depth) {
        RenderPipeline pipeline = buildQuadsPipeline(Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, path), depth);
        return RenderType.create("waypointer_" + path, RenderSetup.builder(pipeline).createRenderSetup());
    }

    private static RenderType buildBeaconBeamType(String renderTypeName,
                                                  String pipelinePath,
                                                  DepthStencilState depthState) {
        RenderPipeline pipeline = buildTexturedQuadsPipeline(
                Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, pipelinePath), depthState, true);
        RenderSetup setup = RenderSetup.builder(pipeline)
                .withTexture("Sampler0", BeaconRenderer.BEAM_LOCATION)
                .sortOnUpload()
                .createRenderSetup();
        return RenderType.create(renderTypeName, setup);
    }
}
