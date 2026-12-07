package com.babbur.waypointer.render.gpu;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

public final class GpuMesh implements AutoCloseable {

    /**
     * How far the camera may move before the quads are sorted again: a quarter block near the
     * camera, more when the nearest quad is far away, where the same move cannot visibly change
     * which of two quads is in front.
     */
    private static final double MIN_RESORT_DISTANCE = 0.25;
    private static final double MAX_RESORT_DISTANCE = 2.0;
    private static final double RESORT_DISTANCE_PER_BLOCK = 1.0 / 16.0;

    private final String label;
    private final MeshTopology topology;
    private GpuBuffer vertexBuffer;
    private GpuBuffer indexBuffer;
    private int capacityBytes;
    private int indexCapacityBytes;
    private int storedVertices;
    private float[] quadCenters = new float[0];
    private int[] quadOrder = new int[0];
    private long[] sortKeys = new long[0];
    private float[] quadDistances = new float[0];
    private ByteBuffer indexBytes;
    private boolean sortDirty;
    private double resortDistanceSquared = MIN_RESORT_DISTANCE * MIN_RESORT_DISTANCE;

    private int sortedQuads = -1;
    private double sortedCameraX = Double.NaN;
    private double sortedCameraY = Double.NaN;
    private double sortedCameraZ = Double.NaN;

    /** Every overlay mesh is translucent, so its quads are always drawn back to front. */
    public GpuMesh(String label, MeshTopology topology) {
        this.label = Objects.requireNonNull(label, "label");
        this.topology = Objects.requireNonNull(topology, "topology");
    }

    public boolean isEmpty() {
        return storedVertices == 0;
    }

    public int indexCount() {
        return topology.indexCountFor(storedVertices);
    }

    public int upload(MeshBuilder builder, CommandEncoder encoder) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(encoder, "encoder");
        storedVertices = builder.storedVertexCount();
        int bytes = builder.byteSize();
        if (bytes == 0) return 0;
        if (vertexBuffer == null || capacityBytes < bytes) {
            int previousCapacity = capacityBytes;
            // The index buffer is sized by quad count and grows on its own when the sort needs it.
            vertexBuffer = closeBuffer(vertexBuffer, null);
            capacityBytes = Math.max(bytes, Math.max(4096, previousCapacity * 2));
            vertexBuffer = OverlayGpu.createVertexBuffer(() -> "Waypointer " + label, capacityBytes);
        }
        ByteBuffer payload = builder.bytes();
        captureQuadCenters(builder, payload);
        OverlayGpu.upload(encoder, vertexBuffer, payload);
        return bytes;
    }

    public int prepareIndices(CommandEncoder encoder,
                              double cameraX, double cameraY, double cameraZ) {
        Objects.requireNonNull(encoder, "encoder");
        if (isEmpty()) return 0;
        if (!sortDirty && cameraWithinResortDistance(cameraX, cameraY, cameraZ)) return 0;

        int quads = storedVertices / 4;
        if (quads == 0) return 0;
        ensureSortCapacity(quads);
        boolean changed = QuadSorter.sortBackToFront(quadCenters, quadOrder, quadDistances, sortKeys,
                quads, sortedQuads == quads, cameraX, cameraY, cameraZ);
        sortedCameraX = cameraX;
        sortedCameraY = cameraY;
        sortedCameraZ = cameraZ;
        sortedQuads = quads;
        double resort = Math.clamp(Math.sqrt(quadDistances[quadOrder[quads - 1]]) * RESORT_DISTANCE_PER_BLOCK,
                MIN_RESORT_DISTANCE, MAX_RESORT_DISTANCE);
        resortDistanceSquared = resort * resort;
        if (!changed) {
            sortDirty = false;
            return 0;
        }

        int bytes = quads * 6 * Integer.BYTES;
        ensureIndexCapacity(bytes);
        indexBytes.clear();
        for (int i = 0; i < quads; i++) {
            int base = quadOrder[i] * 4;
            writePrimitiveIndices(indexBytes, topology, base);
        }
        indexBytes.flip();
        OverlayGpu.upload(encoder, indexBuffer, indexBytes);
        sortDirty = false;
        return bytes;
    }

    private boolean cameraWithinResortDistance(double cameraX, double cameraY, double cameraZ) {
        double dx = cameraX - sortedCameraX;
        double dy = cameraY - sortedCameraY;
        double dz = cameraZ - sortedCameraZ;
        return dx * dx + dy * dy + dz * dz < resortDistanceSquared;
    }

    public void draw(RenderPass pass) {
        draw(pass, 0, indexCount());
    }

    void draw(RenderPass pass, int firstIndex, int indexCount) {
        if (isEmpty() || vertexBuffer == null || indexBuffer == null || indexCount == 0) return;
        OverlayGpu.bindVertexBuffer(pass, vertexBuffer);
        OverlayGpu.bindIndexBuffer(pass, indexBuffer);
        OverlayGpu.drawIndexed(pass, firstIndex, indexCount);
    }

    double primitiveDistance(int index) {
        return quadDistances[quadOrder[index]];
    }

    int primitiveCount() {
        return storedVertices / topology.storedVerticesPerPrimitive();
    }

    static void writePrimitiveIndices(ByteBuffer target, MeshTopology topology, int base) {
        target.putInt(base).putInt(base + 1).putInt(base + 2);
        if (topology == MeshTopology.LINES) {
            target.putInt(base + 3).putInt(base + 2).putInt(base + 1);
        } else {
            target.putInt(base + 2).putInt(base + 3).putInt(base);
        }
    }

    private void captureQuadCenters(MeshBuilder builder, ByteBuffer payload) {
        int quads = storedVertices / 4;
        ensureSortCapacity(quads);
        int stride = builder.layout().stride();
        int position = builder.layout().offsetOf(MeshLayout.Attribute.POSITION);
        for (int quad = 0; quad < quads; quad++) {
            float x = 0.0f;
            float y = 0.0f;
            float z = 0.0f;
            for (int vertex = 0; vertex < 4; vertex++) {
                int offset = (quad * 4 + vertex) * stride + position;
                x += payload.getFloat(offset);
                y += payload.getFloat(offset + 4);
                z += payload.getFloat(offset + 8);
            }
            int center = quad * 3;
            quadCenters[center] = x * 0.25f;
            quadCenters[center + 1] = y * 0.25f;
            quadCenters[center + 2] = z * 0.25f;
        }
        sortDirty = true;
    }

    private void ensureSortCapacity(int quads) {
        if (quadOrder.length >= quads) return;
        int capacity = Math.max(quads, Math.max(16, quadOrder.length * 2));
        quadOrder = new int[capacity];
        sortKeys = new long[QuadSorter.keyCapacity(capacity)];
        quadDistances = new float[capacity];
        quadCenters = new float[capacity * 3];
    }

    private void ensureIndexCapacity(int bytes) {
        if (indexBuffer != null && indexCapacityBytes >= bytes) return;
        indexBuffer = closeBuffer(indexBuffer, null);
        int previous = indexCapacityBytes;
        indexCapacityBytes = Math.max(bytes, Math.max(4096, previous * 2));
        indexBuffer = OverlayGpu.createIndexBuffer(
                () -> "Waypointer " + label + " indices", indexCapacityBytes);
        indexBytes = allocate(indexCapacityBytes);
    }

    /** Closes {@code buffer}, adding a close failure to {@code failure}; returns null. */
    private static GpuBuffer closeBuffer(GpuBuffer buffer, Throwable[] failure) {
        if (buffer == null) return null;
        try {
            buffer.close();
        } catch (RuntimeException | LinkageError closeFailure) {
            if (failure == null) throw closeFailure;
            if (failure[0] == null) failure[0] = closeFailure;
            else failure[0].addSuppressed(closeFailure);
        }
        return null;
    }

    @Override
    public void close() {
        Throwable[] failure = {null};
        vertexBuffer = closeBuffer(vertexBuffer, failure);
        indexBuffer = closeBuffer(indexBuffer, failure);
        capacityBytes = 0;
        indexCapacityBytes = 0;
        storedVertices = 0;
        quadCenters = new float[0];
        quadOrder = new int[0];
        sortKeys = new long[0];
        quadDistances = new float[0];
        indexBytes = null;
        sortDirty = false;
        sortedQuads = -1;
        sortedCameraX = Double.NaN;
        if (failure[0] instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure[0] instanceof LinkageError linkageFailure) throw linkageFailure;
    }

    private static ByteBuffer allocate(int bytes) {
        return ByteBuffer.allocateDirect(Math.max(bytes, 24)).order(ByteOrder.nativeOrder());
    }
}
