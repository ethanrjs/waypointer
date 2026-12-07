package com.babbur.waypointer.screen.ui;

/**
 * A screen rectangle. Hit-tests are half-open everywhere: the left and top edges are inside, the
 * right and bottom edges are not, matching how {@code fill(x1, y1, x2, y2)} draws.
 */
public record Rect(int x, int y, int width, int height) {

    public static Rect ofEdges(int left, int top, int right, int bottom) {
        return new Rect(left, top, right - left, bottom - top);
    }

    public int right() {
        return x + width;
    }

    public int bottom() {
        return y + height;
    }

    public boolean contains(double px, double py) {
        return contains(x, y, width, height, px, py);
    }

    public static boolean contains(int x, int y, int width, int height, double px, double py) {
        return px >= x && px < x + width && py >= y && py < y + height;
    }

    public static boolean containsEdges(int left, int top, int right, int bottom, double px, double py) {
        return px >= left && px < right && py >= top && py < bottom;
    }
}
