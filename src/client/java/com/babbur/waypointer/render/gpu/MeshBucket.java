package com.babbur.waypointer.render.gpu;

import net.minecraft.resources.Identifier;

import java.util.Objects;

public record MeshBucket(Kind kind, boolean depthTested, Identifier texture) {

    public enum Kind {
        BEAM(MeshTopology.QUADS, true),
        PAINTED(MeshTopology.QUADS, true),
        QUADS(MeshTopology.QUADS, false),
        LINES(MeshTopology.LINES, false);

        private final MeshTopology topology;
        private final boolean textured;

        Kind(MeshTopology topology, boolean textured) {
            this.topology = topology;
            this.textured = textured;
        }

        public MeshTopology topology() {
            return topology;
        }

        public boolean textured() {
            return textured;
        }
    }

    public MeshBucket {
        Objects.requireNonNull(kind, "kind");
        if (kind.textured() && texture == null) {
            throw new IllegalArgumentException(kind + " requires a texture");
        }
        if (!kind.textured() && texture != null) {
            throw new IllegalArgumentException(kind + " does not take a texture");
        }
    }

    public static MeshBucket untextured(Kind kind, boolean depthTested) {
        return new MeshBucket(kind, depthTested, null);
    }

    public static MeshBucket textured(Kind kind, boolean depthTested, Identifier texture) {
        return new MeshBucket(kind, depthTested, Objects.requireNonNull(texture, "texture"));
    }

    public MeshTopology topology() {
        return kind.topology();
    }

    public int drawOrder() {
        return kind.ordinal() * 2 + (depthTested ? 1 : 0);
    }

    int bandOrder() {
        int rank = switch (kind) {
            case BEAM -> 0;
            case LINES -> 1;
            case PAINTED -> 2;
            case QUADS -> 3;
        };
        return rank * 2 + (depthTested ? 1 : 0);
    }
}
