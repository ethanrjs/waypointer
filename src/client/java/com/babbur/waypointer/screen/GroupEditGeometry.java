package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;

/** Fixed measurements of the route editor's waypoint rows, and coordinate text helpers. */
final class GroupEditGeometry {

    /** Gap between the list panel's edge and its rows. */
    static final int ROUTE_LIST_INSET = 2;
    /** Rows touch: one row height per waypoint, no gap. */
    static final int ROW_PITCH = ROW_H;
    /** Baseline offset of a row's single line of text. */
    static final int ROW_TEXT_Y = 7;
    static final int SUBWAYPOINT_INDENT = 16;

    static final int SWATCH_SIZE = 14;
    /** Swatch position inside its row (before any subwaypoint indent). */
    static final int SWATCH_LEFT = GAP + 2;
    static final int SWATCH_TOP = 4;
    /** Gap between the swatch and the waypoint's ordinal. */
    static final int SWATCH_TEXT_GAP = 6;

    /** Square toggles on the selected row (skip triggers, depth check, subwaypoint looks). */
    static final int CONTROL_BUTTON_SIZE = 20;
    static final int CONTROL_BUTTON_TOP = 1;

    private GroupEditGeometry() {}

    static int contentBottom(int screenHeight, int footerSpace) {
        return screenHeight - footerSpace - GAP_SECTION;
    }

    static int swatchLeft(int rowLeft, boolean subwaypoint) {
        return rowLeft + SWATCH_LEFT + (subwaypoint ? SUBWAYPOINT_INDENT : 0);
    }

    static int swatchTop(int rowTop) {
        return rowTop + SWATCH_TOP;
    }

    /** Horizontal centre of a main waypoint's swatch, where the route spine is drawn. */
    static int swatchCenterX(int rowLeft) {
        return rowLeft + SWATCH_LEFT + SWATCH_SIZE / 2;
    }

    /** Left edge of the ordinal text that follows a row's swatch. */
    static int ordinalLeft(int rowLeft, boolean subwaypoint) {
        return swatchLeft(rowLeft, subwaypoint) + SWATCH_SIZE + SWATCH_TEXT_GAP;
    }

    static int controlButtonTop(int rowTop) {
        return rowTop + CONTROL_BUTTON_TOP;
    }

    /** Steps a coordinate by whole wheel notches, stopping at the int range instead of wrapping. */
    static int coordinateAfterSteps(int value, int steps) {
        long next = (long) value + steps;
        return (int) MathUtil.clampLowWins(next, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    static Integer parseCoordinate(String raw) {
        if (raw == null || raw.strip().isEmpty()) return null;
        String stripped = raw.strip();
        StringBuilder normalized = new StringBuilder(stripped.length());
        for (int offset = 0; offset < stripped.length();) {
            int codePoint = stripped.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.getType(codePoint) == Character.FORMAT) {
                continue;
            }
            if (Character.isWhitespace(codePoint)) return null;
            if (normalized.isEmpty() && (codePoint == '-' || codePoint == 0x2212)) {
                normalized.append('-');
                continue;
            }
            if (normalized.isEmpty() && (codePoint == '+' || codePoint == 0xFF0B)) {
                normalized.append('+');
                continue;
            }
            int digit = Character.digit(codePoint, 10);
            if (digit < 0) return null;
            normalized.append((char) ('0' + digit));
        }
        if (normalized.isEmpty()
                || "-".contentEquals(normalized)
                || "+".contentEquals(normalized)) return null;
        try {
            return Integer.parseInt(normalized.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static int labelEditorWidth(int editorX, int textRightX) {
        return Math.max(0, textRightX - editorX);
    }
}
