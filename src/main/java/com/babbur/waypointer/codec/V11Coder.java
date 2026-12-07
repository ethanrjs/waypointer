package com.babbur.waypointer.codec;

import java.io.IOException;
import java.util.Arrays;

final class V11Coder {

    private static final int PROBABILITY_BITS = 16;
    private static final int ONE = 1 << PROBABILITY_BITS;
    private static final int MIN_P = 48;
    private static final int MAX_P = ONE - MIN_P;
    private static final int MAX_RATE_LIMIT = 120;
    private static final int RATE_LIMIT = 60;
    private static final int[] RATE = new int[MAX_RATE_LIMIT + 1];

    static final int MAX_INPUTS = 8;
    private static final int MIX_RATE = 1;
    private static final int INITIAL_WEIGHT = 9000;
    private static final int[] STRETCH = new int[4096];
    private static final int[] SQUASH = new int[4095];

    static {
        for (int n = 0; n <= MAX_RATE_LIMIT; n++) RATE[n] = (int) Math.round(ONE / (n + 1.5));
        for (int p = 0; p < 4096; p++) {
            double q = Math.clamp(p, 1, 4095) / 4096.0;
            STRETCH[p] = (int) Math.round(256 * StrictMath.log(q / (1 - q)));
        }
        for (int x = -2047; x <= 2047; x++) {
            SQUASH[x + 2047] = Math.clamp((int) Math.round(4096 / (1 + StrictMath.exp(-x / 256.0))), 1, 4095);
        }
    }

    private static final long MAX_DECODE_BITS = 64L * 1024 * 1024;

    private final boolean encoding;
    private final int[] probability;
    private final byte[] seen;
    private final int[] weights;
    private final int[] stretched = new int[MAX_INPUTS];
    private final RangeCoder.Encoder encoder;
    private final RangeCoder.Decoder decoder;
    private long bits;

    private V11Coder(boolean encoding, int contexts, int mixers, byte[] input) {
        this.encoding = encoding;
        this.probability = new int[contexts];
        this.seen = new byte[contexts];
        this.weights = new int[mixers * MAX_INPUTS];
        Arrays.fill(probability, ONE / 2);
        Arrays.fill(weights, INITIAL_WEIGHT);
        this.encoder = encoding ? new RangeCoder.Encoder() : null;
        this.decoder = encoding ? null : new RangeCoder.Decoder(input);
    }

    static V11Coder encoder(int contexts, int mixers) {
        return new V11Coder(true, contexts, mixers, null);
    }

    static V11Coder decoder(int contexts, int mixers, byte[] input) {
        return new V11Coder(false, contexts, mixers, input);
    }

    boolean encoding() {
        return encoding;
    }

    void start(int[] probabilities, byte[] seenCounts, int[] mixerWeights, int confidence) {
        for (int i = 0; i < probability.length && i < probabilities.length; i++) {
            if (seenCounts[i] == 0) continue;
            probability[i] = probabilities[i];
            seen[i] = (byte) Math.min(seenCounts[i], confidence);
        }
        System.arraycopy(mixerWeights, 0, weights, 0, Math.min(weights.length, mixerWeights.length));
    }

    void prior(int context, double probabilityOfOne, int weight) {
        int p = (int) Math.round((1.0 - probabilityOfOne) * ONE);
        probability[context] = Math.clamp(p, MIN_P, MAX_P);
        seen[context] = (byte) Math.min(weight, RATE_LIMIT);
    }

    int bit(int context, int value) throws IOException {
        int bit = code(probability[context], value);
        update(context, bit);
        return bit;
    }

    boolean flag(int context, boolean value) throws IOException {
        return bit(context, value ? 1 : 0) == 1;
    }

    int raw(int value) throws IOException {
        return code(ONE / 2, value);
    }

    int mix(int[] contextIds, int count, int mixer, int value) throws IOException {
        int base = mixer * MAX_INPUTS;
        long dot = 0;
        for (int i = 0; i < count; i++) {
            stretched[i] = STRETCH[probability[contextIds[i]] >>> 4];
            dot += (long) weights[base + i] * stretched[i];
        }
        int p12 = squash((int) (dot >> 16));
        int bit = code(Math.clamp(p12 << 4, MIN_P, MAX_P), value);
        int error = ((bit == 0 ? 4095 : 0) - p12) * MIX_RATE;
        for (int i = 0; i < count; i++) {
            weights[base + i] += (stretched[i] * error) >> 10;
            update(contextIds[i], bit);
        }
        return bit;
    }

    private int code(int p0, int value) throws IOException {
        if (encoding) return encoder.encode(p0, PROBABILITY_BITS, value);
        if (++bits > MAX_DECODE_BITS) throw new IOException("v11 share is too complex to decode");
        return decoder.decode(p0, PROBABILITY_BITS);
    }

    private void update(int context, int bit) {
        int p = probability[context];
        int n = seen[context];
        int target = bit == 0 ? ONE : 0;
        p += (int) (((long) (target - p) * RATE[n]) >> 16);
        probability[context] = Math.clamp(p, MIN_P, MAX_P);
        if (n < RATE_LIMIT) seen[context] = (byte) (n + 1);
    }

    private static int squash(int x) {
        if (x > 2047) return 4095;
        if (x < -2047) return 1;
        return SQUASH[x + 2047];
    }

    long rawBits(int count, long value) throws IOException {
        long result = 0;
        for (int i = count - 1; i >= 0; i--) {
            result = result << 1 | raw((int) (value >>> i) & 1);
        }
        return result;
    }

    /** The coded bytes; trailing zeros are dropped because the decoder reads past the end as zero. */
    byte[] finish() {
        return trimTrailingZeros(encoder.finish());
    }

    private static byte[] trimTrailingZeros(byte[] bytes) {
        int end = bytes.length;
        while (end > 0 && bytes[end - 1] == 0) end--;
        return Arrays.copyOf(bytes, end);
    }
}
