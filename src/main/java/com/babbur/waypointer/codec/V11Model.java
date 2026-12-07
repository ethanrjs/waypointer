package com.babbur.waypointer.codec;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.InflaterInputStream;

/**
 * The starting statistics of the V11 compact coder. They are part of the wire format: a share is
 * only decodable with the exact model it was written with, so the file is pinned by size and
 * SHA-256 like the v9 dictionary, and a missing or changed model stops the codec loading.
 */
record V11Model(int[] probabilities, byte[] seen, int[] weights) {

    static final String RESOURCE = "/assets/waypointer/codec/v11-model.bin";
    static final int EXPECTED_BYTES = 12_583;
    static final String EXPECTED_SHA256 = "02468d7962b6aabc26feb60c929866cfa762a19e6662bee87803d75d663e08d2";
    private static final int MAGIC = 0x57504D31;

    static V11Model load(int contexts, int mixers) {
        try (InputStream in = V11Model.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("missing v11 model resource " + RESOURCE);
            return read(verified(in.readAllBytes()), contexts, mixers);
        } catch (IOException failure) {
            throw new IllegalStateException("v11 model is unreadable", failure);
        }
    }

    /** {@code file} when it is the shipped model, otherwise an exception. */
    static byte[] verified(byte[] file) {
        if (file.length != EXPECTED_BYTES) {
            throw new IllegalStateException("v11 model has " + file.length + " bytes; expected " + EXPECTED_BYTES);
        }
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
            if (!EXPECTED_SHA256.equals(hash)) throw new IllegalStateException("v11 model SHA-256 mismatch: " + hash);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
        return file;
    }

    static V11Model read(byte[] file, int contexts, int mixers) throws IOException {
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(file)))) {
            if (in.readInt() != MAGIC) throw new IOException("not a v11 model");
            if (in.readInt() != contexts || in.readInt() != mixers) {
                throw new IOException("v11 model does not match the codec's context layout");
            }
            int[] probabilities = new int[contexts];
            byte[] seen = new byte[contexts];
            int entries = in.readInt();
            int index = -1;
            for (int i = 0; i < entries; i++) {
                // Contexts are stored sparsely, each as the gap after the previous one.
                index += (int) WireIO.readUVarint(in, contexts, WireIO.MAX_INT_VARINT_BYTES) + 1;
                if (index >= contexts) throw new IOException("v11 model context out of range");
                probabilities[index] = in.readUnsignedShort();
                seen[index] = in.readByte();
            }
            int[] weights = new int[mixers * V11Coder.MAX_INPUTS];
            for (int i = 0; i < weights.length; i++) weights[i] = in.readInt();
            return new V11Model(probabilities, seen, weights);
        }
    }
}
