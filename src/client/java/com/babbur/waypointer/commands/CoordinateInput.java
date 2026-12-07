package com.babbur.waypointer.commands;

import com.babbur.waypointer.util.MathUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads block coordinates typed at the start of a command's text (issue #203): absolute
 * ({@code 12 70 -4}), relative to the player ({@code ~3 ~ ~-2}, vanilla style, any mix), or all
 * relative after {@code rel}/{@code relative} ({@code rel 3 0 -2}). Commas may separate the axes.
 * Whatever follows the third coordinate is the rest of the command, such as a waypoint name.
 */
public final class CoordinateInput {

    /** Vanilla's world border; anything past it is a typo, not a place. */
    static final int MAX_HORIZONTAL = 30_000_000;
    static final int MAX_VERTICAL = 20_000;

    private static final Pattern TOKEN = Pattern.compile("\\s*,?\\s*([^\\s,]+)");
    // Any digit count: a 10-digit typo must come back OUT_OF_RANGE, not turn into a name.
    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)");
    private static final Pattern RELATIVE = Pattern.compile("~([+-]?(\\d+(\\.\\d*)?|\\.\\d+))?");

    public enum Kind {
        /** The text does not start with coordinates: it is a name or other text. */
        NONE,
        /** Three coordinates were read. */
        COORDINATES,
        /** The text starts like coordinates but does not finish them, e.g. {@code 12 70}. */
        INCOMPLETE,
        /** A coordinate is outside the world. */
        OUT_OF_RANGE
    }

    /** One axis: either an absolute block or an offset from the player's block. */
    public record Axis(boolean relative, double value) {
        /** Saturates at the int range, so base plus offset can never wrap around. */
        int resolve(int base) {
            double block = Math.floor(relative ? base + value : value);
            return (int) MathUtil.clampLowWins(block, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
    }

    public record Parsed(Kind kind, Axis x, Axis y, Axis z, String rest) {

        public boolean coordinates() {
            return kind == Kind.COORDINATES;
        }

        /** Whether resolving needs the player's position. */
        public boolean relative() {
            return coordinates() && (x.relative() || y.relative() || z.relative());
        }

        /** The world block, offsets taken from {@code base} (x, y, z); base may be null when nothing is relative. */
        public int[] resolve(int[] base) {
            if (!coordinates()) throw new IllegalStateException("no coordinates: " + kind);
            if (relative() && base == null) throw new IllegalArgumentException("relative coordinates need a base");
            int bx = base == null ? 0 : base[0];
            int by = base == null ? 0 : base[1];
            int bz = base == null ? 0 : base[2];
            return new int[]{ x.resolve(bx), y.resolve(by), z.resolve(bz) };
        }
    }

    private CoordinateInput() {}

    public static Parsed parse(String text) {
        String input = text == null ? "" : text.strip();
        List<String> tokens = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(input);
        int at = 0;
        while (tokens.size() < 4 && matcher.find(at) && matcher.start() == at) {
            tokens.add(matcher.group(1));
            ends.add(matcher.end());
            at = matcher.end();
        }
        if (tokens.isEmpty()) return none(input);

        int first = 0;
        boolean allRelative = false;
        String lead = tokens.get(0).toLowerCase(Locale.ROOT);
        if (lead.equals("rel") || lead.equals("relative")) {
            // "rel" alone is an unfinished command; "rel" before a word is just a name.
            if (tokens.size() < 2 || !isCoordinateToken(tokens.get(1))) {
                return tokens.size() < 2 ? incomplete(input) : none(input);
            }
            first = 1;
            allRelative = true;
        }

        Axis[] axes = new Axis[3];
        int read = 0;
        boolean sawTilde = false;
        for (int i = first; i < tokens.size() && read < 3; i++) {
            Axis axis = axis(tokens.get(i), allRelative);
            if (axis == null) break;
            sawTilde |= tokens.get(i).startsWith("~");
            axes[read++] = axis;
        }
        if (read < 3) {
            // A clear coordinate start (a tilde, "rel", or two numbers and nothing else) that
            // stops short is a typo: a waypoint named "12 70" would be wrong. One number alone
            // stays a name ("/wp add 3").
            boolean onlyNumbers = read > 1 && tokens.size() - first == read && ends.get(ends.size() - 1) == input.length();
            return sawTilde || allRelative || onlyNumbers ? incomplete(input) : none(input);
        }
        if (!inRange(axes[0], MAX_HORIZONTAL) || !inRange(axes[1], MAX_VERTICAL)
                || !inRange(axes[2], MAX_HORIZONTAL)) {
            return new Parsed(Kind.OUT_OF_RANGE, axes[0], axes[1], axes[2], "");
        }
        int restStart = ends.get(first + 2);
        String rest = input.substring(restStart).strip();
        if (rest.startsWith(",")) rest = rest.substring(1).strip();
        return new Parsed(Kind.COORDINATES, axes[0], axes[1], axes[2], rest);
    }

    static boolean isCoordinateToken(String token) {
        return axis(token, false) != null;
    }

    private static Axis axis(String token, boolean allRelative) {
        if (token == null) return null;
        Matcher relative = RELATIVE.matcher(token);
        if (relative.matches()) {
            String offset = relative.group(1);
            return new Axis(true, offset == null ? 0.0 : Double.parseDouble(offset));
        }
        if (NUMBER.matcher(token).matches()) {
            return new Axis(allRelative, Double.parseDouble(token));
        }
        return null;
    }

    /** Whether a resolved block is inside the world: offsets can push an in-range base past it. */
    public static boolean inWorld(int[] block) {
        return block != null && block.length == 3
                && Math.abs((long) block[0]) <= MAX_HORIZONTAL
                && Math.abs((long) block[1]) <= MAX_VERTICAL
                && Math.abs((long) block[2]) <= MAX_HORIZONTAL;
    }

    private static boolean inRange(Axis axis, int limit) {
        return Math.abs(axis.value()) <= limit;
    }

    private static Parsed none(String input) {
        return new Parsed(Kind.NONE, null, null, null, input);
    }

    private static Parsed incomplete(String input) {
        return new Parsed(Kind.INCOMPLETE, null, null, null, input);
    }
}
