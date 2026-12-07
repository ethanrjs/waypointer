package com.babbur.waypointer.codec;

import com.babbur.waypointer.util.AsciiStreamCodec;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShareTextLengthTest {

    /** Characters that start or carry an escape in either scheme, plus filler. */
    private static final String EMOTE_HEAVY = "<3o/~~<o3/a!";

    @Test
    void countsWhatEncodingAndEscapingWouldProduce() {
        Random random = new Random(0x7E47);
        for (int trial = 0; trial < 2_000; trial++) {
            byte[] bytes = trial % 2 == 0 ? randomBytes(random) : emoteHeavyBytes(random);
            String text = AsciiStreamCodec.encode(bytes);
            assertEquals(HypixelEmoteEscape.escapeLegacy(text).length(), ShareTextLength.legacyLength(bytes));
            assertEquals(HypixelEmoteEscape.escapeContextual(text).length(), contextualLength(bytes));
        }
    }

    @Test
    void aCopiedCounterContinuesLikeTheOriginal() {
        Random random = new Random(0xC0B1);
        for (int trial = 0; trial < 500; trial++) {
            byte[] bytes = trial % 2 == 0 ? randomBytes(random) : emoteHeavyBytes(random);
            int split = bytes.length == 0 ? 0 : random.nextInt(bytes.length + 1);
            ShareTextLength head = random.nextBoolean() ? ShareTextLength.legacy() : ShareTextLength.contextual();
            ShareTextLength whole = head.copy();
            head.update(bytes, 0, split);
            head.length();
            ShareTextLength tail = head.copy();
            tail.update(bytes, split, bytes.length - split);
            whole.update(bytes, 0, bytes.length);
            assertEquals(whole.length(), tail.length());
        }
    }

    private static long contextualLength(byte[] bytes) {
        ShareTextLength counter = ShareTextLength.contextual();
        counter.update(bytes, 0, bytes.length);
        return counter.length();
    }

    private static byte[] randomBytes(Random random) {
        byte[] bytes = new byte[random.nextInt(64)];
        random.nextBytes(bytes);
        return bytes;
    }

    /** Bytes whose text is mostly made of emote and escape characters. */
    private static byte[] emoteHeavyBytes(Random random) {
        StringBuilder text = new StringBuilder();
        int length = 2 * random.nextInt(40);
        for (int i = 0; i < length; i++) text.append(EMOTE_HEAVY.charAt(random.nextInt(EMOTE_HEAVY.length())));
        return AsciiStreamCodec.decode(text.toString());
    }
}
