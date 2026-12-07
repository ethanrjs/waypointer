package com.babbur.waypointer.core;

import com.babbur.waypointer.util.HexColor;

import java.util.Arrays;
import java.util.Base64;
import java.util.OptionalInt;

public final class WaypointPaint {

    public static final int SIZE = 16;
    public static final int PALETTE_SIZE = 16;
    public static final int FACE_PIXELS = SIZE * SIZE;
    public static final int PIXEL_COUNT = FACE_PIXELS * Face.values().length;

    public enum Face {
        NORTH(1, 1),
        EAST(2, 1),
        SOUTH(3, 1),
        WEST(0, 1),
        UP(1, 0),
        DOWN(1, 2);

        private final int atlasColumn;
        private final int atlasRow;

        Face(int atlasColumn, int atlasRow) {
            this.atlasColumn = atlasColumn;
            this.atlasRow = atlasRow;
        }

        public int atlasX() {
            return atlasColumn * SIZE;
        }

        public int atlasY() {
            return atlasRow * SIZE;
        }

        public boolean isSide() {
            return this != UP && this != DOWN;
        }
    }

    private final int[] palette;
    private final byte[] pixels;
    private final int hashCode;
    private final long contentFingerprint;

    private static final WaypointPaint MISSING = missingTexture();

    public WaypointPaint(int[] palette, byte[] pixels) {
        if (palette == null || palette.length != PALETTE_SIZE) {
            throw new IllegalArgumentException("waypoint paint palette must contain 16 colors");
        }
        if (pixels == null || pixels.length != PIXEL_COUNT) {
            throw new IllegalArgumentException("waypoint paint must contain 1536 pixels");
        }
        this.palette = palette.clone();
        for (int i = 0; i < this.palette.length; i++) {
            this.palette[i] &= 0xFFFFFF;
        }
        this.pixels = pixels.clone();
        for (byte pixel : this.pixels) {
            if (Byte.toUnsignedInt(pixel) >= PALETTE_SIZE) {
                throw new IllegalArgumentException("waypoint paint pixel uses an invalid palette slot");
            }
        }
        this.hashCode = 31 * Arrays.hashCode(this.palette) + Arrays.hashCode(this.pixels);
        this.contentFingerprint = fingerprint(this.palette, this.pixels);
    }

    public static WaypointPaint solid(int rgb) {
        return new WaypointPaint(defaultPalette(rgb), new byte[PIXEL_COUNT]);
    }

    public static WaypointPaint missing() {
        return MISSING;
    }

    private static WaypointPaint missingTexture() {
        int[] palette = defaultPalette(0xF800F8);
        palette[1] = 0x000000;
        byte[] pixels = new byte[PIXEL_COUNT];
        for (Face face : Face.values()) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    boolean magenta = (x < SIZE / 2) == (y < SIZE / 2);
                    pixels[pixelOffset(face, x, y)] = (byte) (magenta ? 0 : 1);
                }
            }
        }
        return new WaypointPaint(palette, pixels);
    }

    public static int[] defaultPalette(int firstColor) {
        return new int[] {
                firstColor & 0xFFFFFF,
                0xF5F7FA, 0x171A1F, 0xE64646,
                0xF28C28, 0xF2D94E, 0x4FD15A, 0x45D7D7,
                0x4387F5, 0x7B61D1, 0xC850D1, 0xF06DAD,
                0x8B5A3C, 0x626A73, 0xAAB1BA, 0x343A42
        };
    }

    public int color(Face face, int x, int y) {
        return palette[paletteIndex(face, x, y)];
    }

    public int paletteIndex(Face face, int x, int y) {
        return Byte.toUnsignedInt(pixels[pixelOffset(face, x, y)]);
    }

    public int[] paletteCopy() {
        return palette.clone();
    }

    public byte[] pixelsCopy() {
        return pixels.clone();
    }

    public long contentFingerprint() {
        return contentFingerprint;
    }

    public String pixelsBase64() {
        return Base64.getEncoder().encodeToString(pixels);
    }

    public String toCode() {
        StringBuilder code = new StringBuilder(PALETTE_SIZE * 6 + PIXEL_COUNT / 3 * 2);
        for (int color : palette) code.append(String.format("%06x", color));
        byte[] packed = new byte[PIXEL_COUNT / 2];
        for (int i = 0; i < packed.length; i++) {
            packed[i] = (byte) (pixels[i * 2] << 4 | pixels[i * 2 + 1]);
        }
        return code.append(Base64.getEncoder().encodeToString(packed)).toString();
    }

    public static WaypointPaint fromCode(String code) {
        int paletteChars = PALETTE_SIZE * 6;
        if (code == null || code.length() != paletteChars + PIXEL_COUNT / 3 * 2) return null;
        try {
            int[] palette = new int[PALETTE_SIZE];
            for (int i = 0; i < PALETTE_SIZE; i++) {
                OptionalInt rgb = HexColor.parseDigits(code.substring(i * 6, i * 6 + 6));
                if (rgb.isEmpty()) return null;
                palette[i] = rgb.getAsInt();
            }
            byte[] packed = Base64.getDecoder().decode(code.substring(paletteChars));
            if (packed.length != PIXEL_COUNT / 2) return null;
            byte[] pixels = new byte[PIXEL_COUNT];
            for (int i = 0; i < packed.length; i++) {
                pixels[i * 2] = (byte) ((packed[i] >> 4) & 0x0F);
                pixels[i * 2 + 1] = (byte) (packed[i] & 0x0F);
            }
            return new WaypointPaint(palette, pixels);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static byte[] decodePixels(String encoded) {
        if (encoded == null) throw new IllegalArgumentException("waypoint paint pixels are missing");
        if (encoded.length() != PIXEL_COUNT / 3 * 4) {
            throw new IllegalArgumentException("waypoint paint must contain 1536 pixels");
        }
        byte[] decoded = Base64.getDecoder().decode(encoded);
        if (decoded.length != PIXEL_COUNT) {
            throw new IllegalArgumentException("waypoint paint must contain 1536 pixels");
        }
        return decoded;
    }

    public boolean hasIdenticalFaces() {
        for (int face = 1; face < Face.values().length; face++) {
            int offset = face * FACE_PIXELS;
            for (int i = 0; i < FACE_PIXELS; i++) {
                if (pixels[i] != pixels[offset + i]) return false;
            }
        }
        return true;
    }

    public static int pixelOffset(Face face, int x, int y) {
        if (face == null) throw new IllegalArgumentException("waypoint paint face is missing");
        if (x < 0 || x >= SIZE || y < 0 || y >= SIZE) {
            throw new IndexOutOfBoundsException("waypoint paint pixel outside 16x16 face");
        }
        return face.ordinal() * FACE_PIXELS + y * SIZE + x;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof WaypointPaint paint)) return false;
        return Arrays.equals(palette, paint.palette) && Arrays.equals(pixels, paint.pixels);
    }

    @Override
    public int hashCode() {
        return hashCode;
    }

    private static long fingerprint(int[] palette, byte[] pixels) {
        long value = 0xCBF29CE484222325L;
        for (int color : palette) {
            value = (value ^ color) * 0x100000001B3L;
        }
        for (byte pixel : pixels) {
            value = (value ^ Byte.toUnsignedInt(pixel)) * 0x100000001B3L;
        }
        return value;
    }
}
