package com.babbur.waypointer.screen.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/**
 * Fitting text into a width. Shortened text always ends in "...", so a cut name never reads as
 * the whole name; {@link Fitted#truncated()} tells the caller to offer the full text as a tooltip.
 */
public final class TextFit {

    private static final String DOTS = "...";

    private TextFit() {}

    /** Text as drawn, and whether it had to be shortened. */
    public record Fitted(String text, boolean truncated) {}

    public static Fitted fit(Font font, String text, int maxWidth) {
        String safe = text == null ? "" : text;
        String shown = ellipsize(font, safe, maxWidth);
        return new Fitted(shown, !shown.equals(safe));
    }

    public static String ellipsize(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty()) return "";
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        int room = maxWidth - font.width(DOTS);
        if (room <= 0) return font.plainSubstrByWidth(text, maxWidth);
        return font.plainSubstrByWidth(text, room).stripTrailing() + DOTS;
    }

    /** Bold text is wider than plain text, so a bold title is shortened by its own width. */
    public static Component boldEllipsized(Font font, String text, int maxWidth) {
        Component full = bold(text);
        if (font.width(full) <= maxWidth) return full;
        // A shorter cut is never wider, so the longest cut that fits is found by halving.
        Component best = Component.empty();
        int low = 0;
        int high = text.codePointCount(0, text.length()) - 1;
        while (low <= high) {
            int kept = (low + high) >>> 1;
            Component cut = bold(text.substring(0, text.offsetByCodePoints(0, kept)).stripTrailing() + DOTS);
            if (font.width(cut) <= maxWidth) {
                best = cut;
                low = kept + 1;
            } else {
                high = kept - 1;
            }
        }
        return best;
    }

    private static Component bold(String text) {
        return Component.literal(text).withStyle(ChatFormatting.BOLD);
    }
}
