package com.babbur.waypointer.codec;

import com.babbur.waypointer.codec.V9Wire.CoordMode;
import com.babbur.waypointer.core.Waypoint;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** The coordinate block of one native group, in each of the wire coordinate modes. */
final class CoordinateBlocks {

    private static final int FIXED_X_BITS = 12;
    private static final int FIXED_Y_BITS = 9;
    private static final int FIXED_Z_BITS = 12;
    private static final int FIXED_Y_OFFSET = 64;

    private static final int FIT_BITS_PER_AXIS = 5;
    /** The widest per-axis field a packed width can name (five bits). */
    static final int FIT_MAX_WIDTH = (1 << FIT_BITS_PER_AXIS) - 1;
    private static final int PACKED_WIDTHS_RESERVED_BIT = 0x8000;
    private static final int RANGE_DELTA_CONTEXTS = 3 * FIT_MAX_WIDTH;
    private static final int RANGE_DELTA_MAX_PAYLOAD_BYTES = 1 << 20;
    /** Slack on top of one coded bit per payload byte: the range coder's flush tail. */
    private static final long RANGE_DELTA_PAYLOAD_SLACK_BYTES = 16L;

    private CoordinateBlocks() {}

    static byte[] encode(CoordMode mode, List<Waypoint> pts) {
        ByteArrayOutputStream scratch = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(scratch);
        try {
            switch (mode) {
                case VECTOR -> writeVector(out, pts, false);
                case ABSOLUTE_VARINT -> writeVector(out, pts, true);
                case FIXED_COMPACT -> writeFixedCompact(scratch, pts);
                case FIT_COMPACT -> writeFitCompact(scratch, out, pts);
                case VECTOR_AXIS_SEPARATED -> writeVectorAxisSeparated(out, pts);
                case DELTA_FIT_AXIS_SEPARATED -> writeDeltaFitAxisSeparated(scratch, out, pts);
                case RANGE_DELTA -> writeRangeDelta(out, pts);
                case ENTROPY -> throw new IllegalArgumentException("use encodeEntropy for coord mode 7");
            }
            out.flush();
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return scratch.toByteArray();
    }

    /** Coord mode 7: a V10 Rice ({@code quotient == false}) or quotient coordinate body. */
    static byte[] encodeEntropy(List<Waypoint> pts, boolean quotient) throws IOException {
        int[][] coordinates = new int[pts.size()][];
        for (int index = 0; index < pts.size(); index++) {
            Waypoint waypoint = pts.get(index);
            coordinates[index] = new int[]{waypoint.x(), waypoint.y(), waypoint.z()};
        }
        byte[] semantic = quotient
                ? V10BareEntropyCodec.encodeQuotient(coordinates)
                : V10BareRouteCodec.encodeRiceSemantic(coordinates);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        WireIO.writeUVarint(out, semantic.length - 1L);
        out.write(semantic, 1, semantic.length - 1);
        return out.toByteArray();
    }

    static boolean fitsFixedCompact(List<Waypoint> pts) {
        int xMax = 1 << (FIXED_X_BITS - 1);
        int zMax = 1 << (FIXED_Z_BITS - 1);
        int yMax = (1 << FIXED_Y_BITS) - FIXED_Y_OFFSET;
        for (Waypoint w : pts) {
            if (w.x() < -xMax || w.x() >= xMax) return false;
            if (w.z() < -zMax || w.z() >= zMax) return false;
            if (w.y() < -FIXED_Y_OFFSET || w.y() >= yMax) return false;
        }
        return true;
    }

    /** Whether every consecutive delta fits the five-bit width fields of modes 5 and 6. */
    static boolean deltaWidthsFit(List<Waypoint> pts) {
        for (int width : deltaWidths(pts)) {
            if (width > FIT_MAX_WIDTH) return false;
        }
        return true;
    }

    private static void writeVector(DataOutputStream out, List<Waypoint> pts, boolean absolute)
            throws IOException {
        int lx = 0, ly = 0, lz = 0;
        for (int i = 0; i < pts.size(); i++) {
            Waypoint w = pts.get(i);
            boolean raw = absolute || i == 0;
            WireIO.writeZigzag(out, raw ? w.x() : w.x() - lx);
            WireIO.writeZigzag(out, raw ? w.y() : w.y() - ly);
            WireIO.writeZigzag(out, raw ? w.z() : w.z() - lz);
            lx = w.x(); ly = w.y(); lz = w.z();
        }
    }

    private static void writeFirstPoint(DataOutputStream out, List<Waypoint> pts) throws IOException {
        if (pts.isEmpty()) return;
        Waypoint first = pts.get(0);
        WireIO.writeZigzag(out, first.x());
        WireIO.writeZigzag(out, first.y());
        WireIO.writeZigzag(out, first.z());
    }

    private static void writeVectorAxisSeparated(DataOutputStream out, List<Waypoint> pts)
            throws IOException {
        writeFirstPoint(out, pts);
        for (int axis = 0; axis < 3; axis++) {
            for (int i = 1; i < pts.size(); i++) {
                WireIO.writeZigzag(out, coord(pts.get(i), axis) - coord(pts.get(i - 1), axis));
            }
        }
    }

    private static void writePackedWidths(DataOutputStream out, int[] widths) throws IOException {
        out.writeShort((widths[0] << (2 * FIT_BITS_PER_AXIS)) | (widths[1] << FIT_BITS_PER_AXIS) | widths[2]);
    }

    private static void writeDeltaFitAxisSeparated(ByteArrayOutputStream scratch, DataOutputStream out,
                                                   List<Waypoint> pts) throws IOException {
        int[] widths = deltaWidths(pts);
        writeFirstPoint(out, pts);
        writePackedWidths(out, widths);
        out.flush();
        BitIO.MsbWriter bits = new BitIO.MsbWriter(scratch);
        for (int axis = 0; axis < 3; axis++) {
            int width = widths[axis];
            if (width == 0) continue;
            for (int i = 1; i < pts.size(); i++) {
                bits.write(WireIO.zigzag(coord(pts.get(i), axis) - coord(pts.get(i - 1), axis)), width);
            }
        }
        bits.flush();
    }

    private static void writeRangeDelta(DataOutputStream out, List<Waypoint> pts) throws IOException {
        int[] widths = deltaWidths(pts);
        writeFirstPoint(out, pts);
        writePackedWidths(out, widths);
        RangeCoder.Encoder encoder = new RangeCoder.Encoder();
        short[] probabilities = RangeCoder.newAdaptiveProbabilities(RANGE_DELTA_CONTEXTS);
        for (int axis = 0; axis < 3; axis++) {
            int width = widths[axis];
            for (int i = 1; i < pts.size() && width > 0; i++) {
                int encoded = WireIO.zigzag(coord(pts.get(i), axis) - coord(pts.get(i - 1), axis));
                for (int bit = width - 1; bit >= 0; bit--) {
                    encoder.writeBit(probabilities, rangeDeltaContext(axis, bit), (encoded >>> bit) & 1);
                }
            }
        }
        byte[] payload = encoder.finish();
        WireIO.writeVarint(out, payload.length);
        out.write(payload);
    }

    private static void writeFixedCompact(ByteArrayOutputStream scratch, List<Waypoint> pts) {
        BitIO.MsbWriter bits = new BitIO.MsbWriter(scratch);
        for (Waypoint w : pts) {
            bits.write(WireIO.zigzag(w.x()), FIXED_X_BITS);
            bits.write(w.y() + FIXED_Y_OFFSET, FIXED_Y_BITS);
            bits.write(WireIO.zigzag(w.z()), FIXED_Z_BITS);
        }
        bits.flush();
    }

    private static void writeFitCompact(ByteArrayOutputStream scratch, DataOutputStream out,
                                        List<Waypoint> pts) throws IOException {
        int[] origin = new int[3];
        int[] widths = new int[3];
        for (int axis = 0; axis < 3 && !pts.isEmpty(); axis++) {
            int min = Integer.MAX_VALUE;
            int max = Integer.MIN_VALUE;
            for (Waypoint w : pts) {
                min = Math.min(min, coord(w, axis));
                max = Math.max(max, coord(w, axis));
            }
            origin[axis] = min;
            widths[axis] = Math.min(bitsToRepresent((long) max - min), FIT_MAX_WIDTH);
        }
        for (int axis = 0; axis < 3; axis++) WireIO.writeZigzag(out, origin[axis]);
        writePackedWidths(out, widths);
        out.flush();
        BitIO.MsbWriter bits = new BitIO.MsbWriter(scratch);
        for (Waypoint w : pts) {
            for (int axis = 0; axis < 3; axis++) {
                if (widths[axis] > 0) bits.write(coord(w, axis) - origin[axis], widths[axis]);
            }
        }
        bits.flush();
    }

    static int[][] read(DataInputStream in, int count, CoordMode mode, int version,
                        boolean allowV10Entropy) throws IOException {
        if (count > ShareLimits.MAX_WAYPOINTS_PER_ROUTE) {
            throw new IOException("waypoint count out of range: " + count);
        }
        boolean strict = version == V9Wire.V9;
        int[][] out = new int[count][3];
        switch (mode) {
            case VECTOR -> {
                int lx = 0, ly = 0, lz = 0;
                for (int i = 0; i < count; i++) {
                    int dx = WireIO.readZigzag(in);
                    int dy = WireIO.readZigzag(in);
                    int dz = WireIO.readZigzag(in);
                    int x = checked(i == 0 ? dx : (long) lx + dx, strict);
                    int y = checked(i == 0 ? dy : (long) ly + dy, strict);
                    int z = checked(i == 0 ? dz : (long) lz + dz, strict);
                    out[i][0] = x; out[i][1] = y; out[i][2] = z;
                    lx = x; ly = y; lz = z;
                }
            }
            case ABSOLUTE_VARINT -> {
                for (int i = 0; i < count; i++) {
                    for (int axis = 0; axis < 3; axis++) out[i][axis] = checked(WireIO.readZigzag(in), strict);
                }
            }
            case FIXED_COMPACT -> {
                BitIO.MsbReader bits = new BitIO.MsbReader(in);
                for (int i = 0; i < count; i++) {
                    out[i][0] = WireIO.unzigzag(bits.read(FIXED_X_BITS));
                    out[i][1] = bits.read(FIXED_Y_BITS) - FIXED_Y_OFFSET;
                    out[i][2] = WireIO.unzigzag(bits.read(FIXED_Z_BITS));
                }
                bits.alignToByteBoundary(strict);
            }
            case FIT_COMPACT -> {
                int[] origin = new int[3];
                for (int axis = 0; axis < 3; axis++) origin[axis] = checked(WireIO.readZigzag(in), strict);
                int[] widths = readPackedWidths(in, strict);
                BitIO.MsbReader bits = new BitIO.MsbReader(in);
                for (int i = 0; i < count; i++) {
                    for (int axis = 0; axis < 3; axis++) {
                        out[i][axis] = checked(widths[axis] > 0
                                ? (long) origin[axis] + bits.read(widths[axis]) : origin[axis], strict);
                    }
                }
                bits.alignToByteBoundary(strict);
            }
            case VECTOR_AXIS_SEPARATED -> {
                readFirstPoint(in, out, count, strict);
                for (int axis = 0; axis < 3; axis++) {
                    int last = count == 0 ? 0 : out[0][axis];
                    for (int i = 1; i < count; i++) {
                        last = checked((long) last + WireIO.readZigzag(in), strict);
                        out[i][axis] = last;
                    }
                }
            }
            case DELTA_FIT_AXIS_SEPARATED -> {
                readFirstPoint(in, out, count, strict);
                int[] widths = readPackedWidths(in, strict);
                BitIO.MsbReader bits = new BitIO.MsbReader(in);
                for (int axis = 0; axis < 3; axis++) {
                    int last = count == 0 ? 0 : out[0][axis];
                    for (int i = 1; i < count; i++) {
                        int delta = widths[axis] > 0 ? WireIO.unzigzag(bits.read(widths[axis])) : 0;
                        last = checked((long) last + delta, strict);
                        out[i][axis] = last;
                    }
                }
                bits.alignToByteBoundary(strict);
            }
            case RANGE_DELTA -> readRangeDelta(in, out, count, strict);
            case ENTROPY -> {
                if (!allowV10Entropy) throw new IOException("coord mode 7 is reserved before v10");
                int bodyLength = WireIO.readVarint(in);
                if (bodyLength < 1 || bodyLength > in.available()) {
                    throw new IOException("v10 entropy coordinate body length is outside group bounds");
                }
                byte[] body = WireIO.readExactly(in, bodyLength, "v10 entropy coordinate body");
                int[][] decoded = V10BareRouteCodec.decodeCoordinateBody(body, V10Transport.MODE_DIRECT);
                if (decoded.length != count) throw new IOException("v10 entropy coordinate count mismatch");
                out = decoded;
            }
        }
        return out;
    }

    private static void readRangeDelta(DataInputStream in, int[][] out, int count, boolean strict)
            throws IOException {
        readFirstPoint(in, out, count, strict);
        int[] widths = readPackedWidths(in, strict);
        int payloadLength = WireIO.readVarint(in);
        validateRangeDeltaPayloadLength(count, widths, payloadLength);
        byte[] payload = WireIO.readExactly(in, payloadLength, "range-delta payload");

        RangeCoder.Decoder decoder = new RangeCoder.Decoder(payload);
        short[] probabilities = RangeCoder.newAdaptiveProbabilities(RANGE_DELTA_CONTEXTS);
        for (int axis = 0; axis < 3; axis++) {
            int width = widths[axis];
            int last = count == 0 ? 0 : out[0][axis];
            for (int i = 1; i < count; i++) {
                int encoded = 0;
                for (int bit = width - 1; bit >= 0; bit--) {
                    encoded |= decoder.readBit(probabilities, rangeDeltaContext(axis, bit)) << bit;
                }
                last = checked((long) last + WireIO.unzigzag(encoded), strict);
                out[i][axis] = last;
            }
        }
    }

    /**
     * The adaptive coder can spend more than one output bit per coded bit, so the cap is the coded
     * bit count itself (not that count over eight) plus the flush tail.
     */
    private static void validateRangeDeltaPayloadLength(int count, int[] widths, int payloadLength)
            throws IOException {
        long deltaCount = Math.max(0L, (long) count - 1L);
        long bitBudget = deltaCount * ((long) widths[0] + widths[1] + widths[2]);
        long cap = Math.min(RANGE_DELTA_MAX_PAYLOAD_BYTES,
                Math.max(RANGE_DELTA_PAYLOAD_SLACK_BYTES, bitBudget + RANGE_DELTA_PAYLOAD_SLACK_BYTES));
        if (payloadLength > cap) throw new IOException("range-delta payload too large: " + payloadLength);
    }

    private static int[] readPackedWidths(DataInputStream in, boolean strict) throws IOException {
        int packed = in.readUnsignedShort();
        if (strict && (packed & PACKED_WIDTHS_RESERVED_BIT) != 0) {
            throw new IOException("v9 coordinate width reserved bit is set");
        }
        return new int[]{
                (packed >>> (2 * FIT_BITS_PER_AXIS)) & FIT_MAX_WIDTH,
                (packed >>> FIT_BITS_PER_AXIS) & FIT_MAX_WIDTH,
                packed & FIT_MAX_WIDTH};
    }

    private static void readFirstPoint(DataInputStream in, int[][] out, int count, boolean strict)
            throws IOException {
        if (count == 0) return;
        for (int axis = 0; axis < 3; axis++) out[0][axis] = checked(WireIO.readZigzag(in), strict);
    }

    /** v9 refuses block coordinates whose sixteenth-block position would overflow an int. */
    private static int checked(long value, boolean strict) throws IOException {
        if (strict && (value < V9Wire.MIN_BLOCK_COORDINATE || value > V9Wire.MAX_BLOCK_COORDINATE)) {
            throw new IOException("v9 coordinate outside representable block range: " + value);
        }
        return (int) value;
    }

    private static int rangeDeltaContext(int axis, int bit) {
        return axis * FIT_MAX_WIDTH + bit;
    }

    private static int[] deltaWidths(List<Waypoint> pts) {
        int[] widths = new int[3];
        for (int i = 1; i < pts.size(); i++) {
            for (int axis = 0; axis < 3; axis++) {
                int delta = coord(pts.get(i), axis) - coord(pts.get(i - 1), axis);
                widths[axis] = Math.max(widths[axis], bitsToRepresent(Integer.toUnsignedLong(WireIO.zigzag(delta))));
            }
        }
        return widths;
    }

    private static int bitsToRepresent(long span) {
        return span <= 0 ? 0 : Long.SIZE - Long.numberOfLeadingZeros(span);
    }

    private static int coord(Waypoint waypoint, int axis) {
        return switch (axis) {
            case 0 -> waypoint.x();
            case 1 -> waypoint.y();
            case 2 -> waypoint.z();
            default -> throw new IllegalArgumentException("bad axis: " + axis);
        };
    }
}
