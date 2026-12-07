package com.babbur.waypointer.feedback;

import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import net.minecraft.network.chat.Component;

/** Messages the feedback classes throw, already in the selected language for the screen to show. */
final class FeedbackText {
    private static final int BYTES_PER_MIB = 1024 * 1024;

    private FeedbackText() {
    }

    static String of(String key, Object... args) {
        return Component.translatable("waypointer.feedback." + key, args).getString();
    }

    static String number(long value) {
        return LocalizedNumberFormatter.active().integer(value);
    }

    static String mebibytes(long bytes) {
        return number(bytes / BYTES_PER_MIB);
    }
}
