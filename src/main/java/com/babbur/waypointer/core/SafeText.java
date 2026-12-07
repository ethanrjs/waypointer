package com.babbur.waypointer.core;

public final class SafeText {

    private SafeText() {}

    public static String line(String raw) {
        return clean(raw, false);
    }

    public static String paragraph(String raw) {
        return clean(raw, true);
    }

    private static String clean(String raw, boolean keepNewlines) {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < raw.length()
                    && Character.isLowSurrogate(raw.charAt(i + 1))) {
                out.append(c).append(raw.charAt(++i));
            } else if (Character.isSurrogate(c)) {
                // Half an emoji (a name cut mid-character) cannot be written as UTF-8; drop it.
                continue;
            } else if (c == '\n' && keepNewlines) {
                out.append(c);
            } else if (!isHidden(c)) {
                out.append(c);
            }
        }
        return out.toString().strip();
    }

    public static boolean isHidden(char c) {
        return c == '\u00A7'
                || c < 0x20 || (c >= 0x7F && c <= 0x9F)
                || c == '\u061C' || c == '\u200B' || c == '\u200E' || c == '\u200F'
                || (c >= '\u202A' && c <= '\u202E')
                || (c >= '\u2060' && c <= '\u2069')
                || c == '\uFEFF';
    }
}
