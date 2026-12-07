package com.babbur.waypointer.render.gpu;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.render.WaypointerRenderPipelines;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class OverlayPipelines {

    private record PipelineKey(MeshBucket.Kind kind, boolean depthTested, boolean smooth) {
        static PipelineKey from(MeshBucket bucket) {
            return new PipelineKey(bucket.kind(), bucket.depthTested(),
                    bucket.kind() == MeshBucket.Kind.LINES && WaypointerRenderPipelines.antialiasing());
        }
    }

    public record Slot(RenderPipeline inWorld, RenderPipeline postWorld, MeshLayout layout, Object formatIdentity) {
        public RenderPipeline forCompositing(OverlayCompositing compositing) {
            return compositing == OverlayCompositing.POST_WORLD ? postWorld : inWorld;
        }
    }

    private final Map<RenderType, MeshBucket> bucketsByRenderType = new IdentityHashMap<>();
    final Map<PipelineKey, Slot> slots = new HashMap<>();

    private OverlayPipelines() {}

    public static OverlayPipelines create() {
        OverlayPipelines pipelines = new OverlayPipelines();
        for (boolean smooth : new boolean[]{false, true}) {
            pipelines.map(WaypointerRenderPipelines.linesThroughWalls(smooth),
                    MeshBucket.untextured(MeshBucket.Kind.LINES, false));
            pipelines.map(WaypointerRenderPipelines.linesDepthTested(smooth),
                    MeshBucket.untextured(MeshBucket.Kind.LINES, true));
        }
        pipelines.map(WaypointerRenderPipelines.quadsThroughWalls(),
                MeshBucket.untextured(MeshBucket.Kind.QUADS, false));
        pipelines.map(WaypointerRenderPipelines.quadsDepthTested(),
                MeshBucket.untextured(MeshBucket.Kind.QUADS, true));
        Identifier beam = BeaconRenderer.BEAM_LOCATION;
        pipelines.map(WaypointerRenderPipelines.beaconBeamThroughWalls(),
                MeshBucket.textured(MeshBucket.Kind.BEAM, false, beam));
        pipelines.map(WaypointerRenderPipelines.beaconBeamDepthTested(),
                MeshBucket.textured(MeshBucket.Kind.BEAM, true, beam));
        return pipelines;
    }

    public void registerPainted(Identifier texture, RenderType throughWalls, RenderType depthTested) {
        Objects.requireNonNull(texture, "texture");
        map(throughWalls, MeshBucket.textured(MeshBucket.Kind.PAINTED, false, texture));
        map(depthTested, MeshBucket.textured(MeshBucket.Kind.PAINTED, true, texture));
    }

    public List<MeshBucket> unregisterPainted(RenderType throughWalls, RenderType depthTested) {
        List<MeshBucket> removed = new ArrayList<>(2);
        removePainted(throughWalls, removed);
        removePainted(depthTested, removed);
        return List.copyOf(removed);
    }

    private void removePainted(RenderType renderType, List<MeshBucket> removed) {
        MeshBucket bucket = bucketsByRenderType.remove(renderType);
        if (bucket == null) return;
        removed.add(bucket);
    }

    public MeshBucket bucketFor(RenderType renderType) {
        return renderType == null ? null : bucketsByRenderType.get(renderType);
    }

    public Slot slot(MeshBucket bucket) {
        Objects.requireNonNull(bucket, "bucket");
        return slots.computeIfAbsent(PipelineKey.from(bucket), OverlayPipelines::buildSlot);
    }

    /** Builds the pipelines these buckets draw with now, so none is first built while drawing. */
    void prepare(Iterable<MeshBucket> buckets) {
        for (MeshBucket bucket : buckets) slot(bucket);
    }

    boolean refreshVertexLayouts() {
        boolean changed = false;
        for (var entry : slots.entrySet()) {
            Slot old = entry.getValue();
            Object format = formatIdentity(old.inWorld());
            if (format == old.formatIdentity()) continue;
            MeshLayout layout = describeLayout(old.inWorld());
            entry.setValue(new Slot(old.inWorld(), old.postWorld(), layout, format));
            changed |= !layout.equals(old.layout());
        }
        return changed;
    }

    public boolean assignIrisPrograms(IrisBridge iris) {
        if (iris == null) return false;
        boolean assignedAll = true;
        for (Map.Entry<PipelineKey, Slot> entry : slots.entrySet()) {
            assignedAll &= iris.assign(
                    entry.getValue().inWorld(), irisProgramFor(entry.getKey().kind()));
        }
        return assignedAll;
    }

    static IrisBridge.Program irisProgramFor(MeshBucket.Kind kind) {
        return switch (kind) {
            case LINES -> IrisBridge.Program.LINES;
            case QUADS -> IrisBridge.Program.BASIC;
            case BEAM, PAINTED -> IrisBridge.Program.BEACON_BEAM;
        };
    }

    private void map(RenderType renderType, MeshBucket bucket) {
        if (renderType == null) return;
        bucketsByRenderType.put(renderType, bucket);
    }

    private static Slot buildSlot(PipelineKey key) {
        String suffix = (key.depthTested() ? "depth" : "through") + (key.smooth() ? "_smooth" : "");
        RenderPipeline inWorld = build(key, "gpu/" + key.kind().name().toLowerCase(Locale.ROOT) + "_" + suffix);
        RenderPipeline postWorld = build(key, "gpu_post/" + key.kind().name().toLowerCase(Locale.ROOT) + "_" + suffix);
        MeshLayout layout = describeLayout(inWorld);
        return new Slot(inWorld, postWorld, layout, formatIdentity(inWorld));
    }

    private static RenderPipeline build(PipelineKey key, String path) {
        DepthStencilState depth = key.depthTested()
                ? WaypointerRenderPipelines.DEPTH_TESTED : WaypointerRenderPipelines.NO_DEPTH_TEST;
        Identifier location = Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, path);
        return switch (key.kind()) {
            case LINES -> WaypointerRenderPipelines.buildLinesPipeline(location, depth, key.smooth());
            case QUADS -> WaypointerRenderPipelines.buildQuadsPipeline(location, depth);
            case BEAM, PAINTED -> WaypointerRenderPipelines.buildTexturedQuadsPipeline(location, depth, true);
        };
    }

    /** What identifies a pipeline's vertex format; a shader pack can swap it at runtime. */
    private static Object formatIdentity(RenderPipeline pipeline) {
        return pipeline.getVertexFormatBinding(0);
    }

    /** The byte layout of a pipeline's vertex format, by attribute. */
    private static MeshLayout describeLayout(RenderPipeline pipeline) {
        var format = pipeline.getVertexFormatBinding(0);
        Map<MeshLayout.Attribute, Integer> attributes = new EnumMap<>(MeshLayout.Attribute.class);
        for (var element : format.getElements()) {
            MeshLayout.Attribute attribute = attribute(element.name());
            if (attribute != null) attributes.put(attribute, element.offset());
        }
        return new MeshLayout(format.getVertexSize(), attributes);
    }

    private static MeshLayout.Attribute attribute(String semanticName) {
        if (DefaultVertexFormat.POSITION_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.POSITION;
        if (DefaultVertexFormat.COLOR_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.COLOR;
        if (DefaultVertexFormat.UV0_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.UV0;
        if (DefaultVertexFormat.UV1_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.UV1;
        if (DefaultVertexFormat.UV2_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.UV2;
        if (DefaultVertexFormat.NORMAL_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.NORMAL;
        if (DefaultVertexFormat.LINE_WIDTH_SEMANTIC_NAME.equals(semanticName)) return MeshLayout.Attribute.LINE_WIDTH;
        return null;
    }
}
