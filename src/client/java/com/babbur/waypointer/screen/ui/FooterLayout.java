package com.babbur.waypointer.screen.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Places a footer's buttons: actions from the left, one primary action on the right, and the
 * actions that do not fit wrapped onto a row above.
 */
public final class FooterLayout {

    /** Footer height when everything fits on one row. */
    public static final int HEIGHT = 28;

    /** Index of the right-hand action in {@link Slot#index()}. */
    public static final int RIGHT = -1;

    private FooterLayout() {}

    /** One placed button; {@code index} points into the left widths, or is {@link #RIGHT}. */
    public record Slot(int index, int x, int y, int width) {}

    /** Whether the left actions overflow their lane. {@code rightWidth < 0} means no right action. */
    public static boolean needsWrap(int screenW, int[] leftWidths, int rightWidth, int startX, int rightInset) {
        return totalWidth(leftWidths, leftWidths.length) > leftLimit(screenW, rightWidth, rightInset) - startX;
    }

    public static int height(boolean wrapped) {
        return wrapped ? HEIGHT + Theme.BTN_H + Theme.GAP : HEIGHT;
    }

    public static List<Slot> place(int screenW, int footerY, int[] leftWidths, int rightWidth,
                                   int startX, int rightInset) {
        int lane = leftLimit(screenW, rightWidth, rightInset) - startX;
        int cut = leftWidths.length;
        while (cut > 0 && totalWidth(leftWidths, cut) > lane) cut--;

        List<Slot> slots = new ArrayList<>(leftWidths.length + 1);
        int x = startX;
        for (int i = 0; i < cut; i++) {
            slots.add(new Slot(i, x, footerY, leftWidths[i]));
            x += leftWidths[i] + Theme.GAP;
        }
        if (rightWidth >= 0) {
            slots.add(new Slot(RIGHT, screenW - rightInset - rightWidth, footerY, rightWidth));
        }
        int wrapY = footerY - Theme.BTN_H - Theme.GAP;
        int wx = startX;
        for (int i = cut; i < leftWidths.length; i++) {
            slots.add(new Slot(i, wx, wrapY, leftWidths[i]));
            wx += leftWidths[i] + Theme.GAP;
        }
        return slots;
    }

    private static int leftLimit(int screenW, int rightWidth, int rightInset) {
        return rightWidth < 0 ? screenW - rightInset : screenW - rightInset - rightWidth - Theme.GAP_SECTION;
    }

    private static int totalWidth(int[] widths, int count) {
        int total = 0;
        for (int i = 0; i < count; i++) total += widths[i];
        return count == 0 ? 0 : total + Theme.GAP * (count - 1);
    }
}
