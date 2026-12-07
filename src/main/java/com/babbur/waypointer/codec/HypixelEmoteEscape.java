package com.babbur.waypointer.codec;

/**
 * Hypixel turns {@code <3} and {@code o/} in chat into emotes, so share text must never contain
 * them. Two escape schemes are on the wire and neither can change without breaking old codes:
 * <ul>
 *   <li>{@linkplain #escapeLegacy legacy} (wire v4-v9): {@code ~} follows every {@code ~} and
 *   every character that starts an emote;</li>
 *   <li>{@linkplain #escapeContextual contextual} (V10/V11 frames): {@code ~} follows {@code <} or
 *   {@code o} only when the next character would form an emote or is itself {@code ~}.</li>
 * </ul>
 */
final class HypixelEmoteEscape {

    private static final char ESCAPE = '~';

    private HypixelEmoteEscape() {}

    static String escapeLegacy(String body) {
        if (body == null || body.isEmpty()) return body;
        StringBuilder out = null;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            boolean needsEscape = c == ESCAPE || startsEmote(body, i);
            if (!needsEscape) {
                if (out != null) out.append(c);
                continue;
            }
            if (out == null) {
                out = new StringBuilder(body.length() + 4);
                out.append(body, 0, i);
            }
            out.append(c).append(ESCAPE);
        }
        return out == null ? body : out.toString();
    }

    static String unescapeLegacy(String body) {
        if (body == null || body.indexOf(ESCAPE) < 0) return body;
        StringBuilder out = new StringBuilder(body.length());
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            out.append(c);
            if (i + 1 < body.length() && body.charAt(i + 1) == ESCAPE && isLegacyEscaped(body, i)) {
                i++;
            }
        }
        return out.toString();
    }

    private static boolean startsEmote(String body, int i) {
        if (i + 1 >= body.length()) return false;
        char c = body.charAt(i);
        char next = body.charAt(i + 1);
        return (c == '<' && next == '3') || (c == 'o' && next == '/');
    }

    private static boolean isLegacyEscaped(String body, int i) {
        char c = body.charAt(i);
        char next = i + 2 < body.length() ? body.charAt(i + 2) : 0;
        return c == ESCAPE || (c == '<' && next == '3') || (c == 'o' && next == '/');
    }

    static String escapeContextual(String body) {
        StringBuilder output = new StringBuilder(body.length());
        for (int index = 0; index < body.length(); index++) {
            char current = body.charAt(index);
            output.append(current);
            char following = index + 1 < body.length() ? body.charAt(index + 1) : '\0';
            if ((current == '<' && (following == '3' || following == ESCAPE))
                    || (current == 'o' && (following == '/' || following == ESCAPE))) {
                output.append(ESCAPE);
            }
        }
        return output.toString();
    }

    static String unescapeContextual(String body) {
        StringBuilder output = new StringBuilder(body.length());
        int index = 0;
        while (index < body.length()) {
            char current = body.charAt(index);
            output.append(current);
            char following = index + 1 < body.length() ? body.charAt(index + 1) : '\0';
            char after = index + 2 < body.length() ? body.charAt(index + 2) : '\0';
            if (following == ESCAPE
                    && ((current == '<' && (after == '3' || after == ESCAPE))
                    || (current == 'o' && (after == '/' || after == ESCAPE)))) {
                index++;
            }
            index++;
        }
        return output.toString();
    }
}
