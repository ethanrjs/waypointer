package com.babbur.waypointer.screen.ui;

import com.babbur.waypointer.util.MathUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * One vertical scroll container: offset, bounds, wheel steps with fractional (trackpad) deltas
 * kept, a thumb with a minimum height, and thumb dragging. Every scrolling list uses this, so
 * steps, thumbs and clamping behave the same everywhere.
 */
public final class ScrollState {

    /** Width of the drawn scrollbar track. */
    public static final int BAR_W = 3;
    /** Width of the area that grabs the scrollbar, wider than the bar so it is easy to hit. */
    public static final int BAR_HIT_W = 8;
    public static final int MIN_THUMB_H = 12;

    /**
     * Turns wheel deltas into whole steps, keeping the fraction a trackpad delivers until it adds
     * up. {@link ScrollState} uses one; a list whose offset lives in a model (in rows, say) can use
     * one on its own.
     */
    public static final class Wheel {
        private double remainder;

        /** Whole steps for {@code wheelDelta} notches of {@code perNotch} each; positive scrolls up. */
        public int steps(double wheelDelta, int perNotch) {
            if (!Double.isFinite(wheelDelta) || wheelDelta == 0) return 0;
            double exact = wheelDelta * Math.max(1, perNotch) + remainder;
            int whole = (int) exact;
            remainder = exact - whole;
            return whole;
        }

        public void reset() {
            remainder = 0;
        }
    }

    private int offset;
    private final Wheel wheel = new Wheel();
    private int viewportHeight;
    private int contentHeight;
    private boolean dragging;
    private int dragGrabOffset;
    /** Where the bar was last placed, for {@link #pressBar}, {@link #dragBar} and {@link #overBar}. */
    private int placedBarRight;
    private int placedTrackTop;
    private int placedTrackHeight;

    /** The thumb inside a track, in screen pixels. */
    public record Thumb(int trackTop, int trackBottom, int top, int height) {
        public int bottom() {
            return top + height;
        }
    }

    /**
     * Updates the viewport and content heights and clamps the offset to them. Call it whenever
     * the layout or the content changes; it is cheap.
     */
    public void setBounds(int viewportHeight, int contentHeight) {
        this.viewportHeight = Math.max(0, viewportHeight);
        this.contentHeight = Math.max(0, contentHeight);
        clamp();
    }

    public int offset() {
        return offset;
    }

    public int maxOffset() {
        return Math.max(0, contentHeight - viewportHeight);
    }

    public boolean canScroll() {
        return maxOffset() > 0;
    }

    public int viewportHeight() {
        return viewportHeight;
    }

    public int contentHeight() {
        return contentHeight;
    }

    public void setOffset(int offset) {
        this.offset = offset;
        wheel.reset();
        clamp();
    }

    public void reset() {
        offset = 0;
        wheel.reset();
        dragging = false;
    }

    private void clamp() {
        offset = MathUtil.clampLowWins(offset, 0, maxOffset());
    }

    /**
     * Applies a wheel delta; {@code step} is the distance of one notch (usually one row). A
     * fractional delta from a trackpad is kept until it adds up to a pixel. Returns whether the
     * offset changed.
     */
    public boolean scroll(double wheelDelta, int step) {
        int whole = wheel.steps(wheelDelta, step);
        int before = offset;
        offset -= whole;
        clamp();
        if (offset == 0 || offset == maxOffset()) wheel.reset();
        return offset != before;
    }

    /** Scrolls the least distance that brings {@code [top, bottom)} (content coordinates) into view. */
    public void ensureVisible(int top, int bottom) {
        if (top < offset) {
            setOffset(top);
        } else if (bottom > offset + viewportHeight) {
            setOffset(bottom - viewportHeight);
        }
    }

    /** The thumb for a track, or null when everything fits. */
    public Thumb thumb(int trackTop, int trackHeight) {
        int max = maxOffset();
        if (trackHeight <= 0 || max <= 0) return null;
        long content = Math.max(1L, contentHeight);
        int height = (int) Math.min(trackHeight, Math.max(MIN_THUMB_H,
                (long) trackHeight * viewportHeight / content));
        int travel = trackHeight - height;
        int top = trackTop + (travel <= 0 ? 0 : (int) ((long) offset * travel / max));
        return new Thumb(trackTop, trackTop + trackHeight, top, height);
    }

    /** Whether a point is on the scrollbar's grab area, whose right edge is {@code barRight}. */
    public boolean isOverBar(double mouseX, double mouseY, int barRight, int trackTop, int trackHeight) {
        if (!canScroll()) return false;
        return Rect.contains(barRight - BAR_HIT_W, trackTop, BAR_HIT_W, trackHeight, mouseX, mouseY);
    }

    /**
     * Starts a thumb drag. Clicking the track outside the thumb jumps the thumb under the
     * pointer first. Returns false when nothing scrolls.
     */
    public boolean beginDrag(double mouseY, int trackTop, int trackHeight) {
        Thumb thumb = thumb(trackTop, trackHeight);
        if (thumb == null) return false;
        int y = (int) Math.floor(mouseY);
        if (y < thumb.top() || y >= thumb.bottom()) {
            dragGrabOffset = thumb.height() / 2;
            dragTo(y, trackTop, trackHeight);
        } else {
            dragGrabOffset = y - thumb.top();
        }
        dragging = true;
        return true;
    }

    /** Moves the thumb under the pointer while dragging. Returns whether a drag is active. */
    public boolean drag(double mouseY, int trackTop, int trackHeight) {
        if (!dragging) return false;
        dragTo((int) Math.floor(mouseY), trackTop, trackHeight);
        return true;
    }

    private void dragTo(int mouseY, int trackTop, int trackHeight) {
        Thumb thumb = thumb(trackTop, trackHeight);
        if (thumb == null) return;
        int travel = trackHeight - thumb.height();
        if (travel <= 0) return;
        int thumbTop = mouseY - dragGrabOffset - trackTop;
        setOffset((int) Math.round((double) thumbTop * maxOffset() / travel));
    }

    public boolean isDragging() {
        return dragging;
    }

    public void endDrag() {
        dragging = false;
    }

    /**
     * Remembers where the bar is, so a list can pass presses, drags and releases straight to
     * {@link #pressBar}, {@link #dragBar} and {@link #releaseBar}. {@link #drawBar} does this.
     */
    public void placeBar(int barRight, int trackTop, int trackHeight) {
        placedBarRight = barRight;
        placedTrackTop = trackTop;
        placedTrackHeight = trackHeight;
    }

    /** Whether a point is on the grab area of the bar where it was last placed. */
    public boolean overBar(double mouseX, double mouseY) {
        return isOverBar(mouseX, mouseY, placedBarRight, placedTrackTop, placedTrackHeight);
    }

    /** Starts a thumb drag if the press is on the bar where it was last placed. */
    public boolean pressBar(double mouseX, double mouseY) {
        return overBar(mouseX, mouseY) && beginDrag(mouseY, placedTrackTop, placedTrackHeight);
    }

    /** Moves the thumb of a drag started by {@link #pressBar}. Returns whether a drag is active. */
    public boolean dragBar(double mouseY) {
        return drag(mouseY, placedTrackTop, placedTrackHeight);
    }

    /** Ends a thumb drag. Returns whether one was active. */
    public boolean releaseBar() {
        boolean wasDragging = dragging;
        dragging = false;
        return wasDragging;
    }

    /** Draws track and thumb with the bar's right edge at {@code barRight}. */
    public void drawBar(GuiGraphicsExtractor g, int barRight, int trackTop, int trackHeight, boolean hot) {
        placeBar(barRight, trackTop, trackHeight);
        Thumb thumb = thumb(trackTop, trackHeight);
        if (thumb == null) return;
        int x = barRight - BAR_W;
        g.fill(x, thumb.trackTop(), barRight, thumb.trackBottom(), Theme.BORDER);
        g.fill(x, thumb.top(), barRight, thumb.bottom(),
                hot || dragging ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
    }
}
