package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Tooltips;
import com.babbur.waypointer.screen.ui.Theme;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_END;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_ESCAPE;
import static com.babbur.waypointer.compat.InputCompat.KEY_HOME;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_SPACE;
import static com.babbur.waypointer.compat.InputCompat.KEY_TAB;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;

/**
 * A popup menu drawn over a screen. While open it owns the keyboard: keys it does not use are
 * swallowed rather than reaching the screen underneath, and only Esc, Tab, a click outside or
 * choosing an item closes it.
 */
final class ContextMenuOverlay {

    private static final int ICON_COLUMN = Icons.SIZE + 4;
    private static final int MIN_W = 130;
    private static final int MAX_W = 250;
    private static final int MIN_FITTED_W = 40;
    private static final int MIN_LABEL_W = 12;
    private static final int TEXT_INSET_Y = 7;
    private static final int MIN_THUMB_H = 8;
    private static final int SCROLLBAR_W = 2;

    record Item(Component label, String hint, boolean enabled, Runnable action, Icons.Icon icon) {
        Item(Component label, String hint, boolean enabled, Runnable action) {
            this(label, hint, enabled, action, null);
        }

        static Item of(Component label, String hint, Runnable action) {
            return new Item(label, hint, true, action);
        }

        static Item of(Component label, Runnable action) {
            return new Item(label, null, true, action);
        }

        static Item disabled(Component label, String hint) {
            return new Item(label, hint, false, null);
        }

        Item withIcon(Icons.Icon icon) {
            return new Item(label, hint, enabled, action, icon);
        }
    }

    private List<Item> items = List.of();
    private boolean open;
    private int x;
    private int y;
    private int width;
    private int height;
    private int cursor = -1;
    private int firstVisible;
    private int visibleRows;
    private boolean hintsHidden;

    static String hint(String id) {
        return Component.translatable("waypointer.screen.menu.hint." + id).getString();
    }

    boolean isOpen() {
        return open;
    }

    void close() {
        open = false;
        hintsHidden = false;
        items = List.of();
        cursor = -1;
    }

    void openAt(Font font, List<Item> menuItems, double anchorX, double anchorY,
                int minX, int minY, int maxRight, int maxBottom) {
        int widest = fittedWidest(font, menuItems, maxRight - minX);
        openMeasured(menuItems, widest, anchorX, anchorY, minX, minY, maxRight, maxBottom);
        fitWidth(minX, maxRight);
    }

    void openUnder(Font font, List<Item> menuItems, int anchorX, int anchorBottomY, int anchorWidth,
                   int minX, int minY, int maxRight, int maxBottom) {
        openAt(font, menuItems, anchorX, anchorBottomY, minX, minY, maxRight, maxBottom);
        if (!open) return;
        width = Math.min(Math.max(width, anchorWidth), maxRight - minX);
        x = clampedX(anchorX, minX, maxRight, width);
    }

    static int naturalWidth(Font font, List<Item> menuItems) {
        return menuWidth(measureWidest(font, menuItems, true));
    }

    private int fittedWidest(Font font, List<Item> menuItems, int room) {
        int widest = measureWidest(font, menuItems, true);
        boolean hide = menuWidth(widest) > room;
        int result = hide ? measureWidest(font, menuItems, false) : widest;
        hintsHidden = hide;
        return result;
    }

    private void fitWidth(int minX, int maxRight) {
        if (!open || width <= maxRight - minX) return;
        width = Math.max(MIN_FITTED_W, maxRight - minX);
        x = minX;
    }

    void openMeasured(List<Item> menuItems, int widestItemWidth,
                      double anchorX, double anchorY,
                      int minX, int minY, int maxRight, int maxBottom) {
        if (menuItems == null || menuItems.isEmpty()) return;
        items = List.copyOf(menuItems);
        width = menuWidth(widestItemWidth);
        visibleRows = MathUtil.clampLowWins((maxBottom - minY - 2) / ROW_H, 1, items.size());
        firstVisible = 0;
        height = menuHeight(visibleRows);
        x = clampedX(anchorX, minX, maxRight, width);
        y = openY(anchorY, height, minY, maxBottom);
        cursor = -1;
        open = true;
    }

    void openAbove(Font font, List<Item> menuItems, int anchorX, int anchorBottomY,
                   int minX, int minY, int maxRight) {
        int widest = fittedWidest(font, menuItems, maxRight - minX);
        openAboveMeasured(menuItems, widest, anchorX, anchorBottomY, minX, minY, maxRight);
        fitWidth(minX, maxRight);
    }

    void openAboveMeasured(List<Item> menuItems, int widestItemWidth,
                           int anchorX, int anchorBottomY,
                           int minX, int minY, int maxRight) {
        if (menuItems == null || menuItems.isEmpty()) return;
        items = List.copyOf(menuItems);
        width = menuWidth(widestItemWidth);
        visibleRows = MathUtil.clampLowWins((anchorBottomY - minY - 2) / ROW_H, 1, items.size());
        firstVisible = 0;
        height = menuHeight(visibleRows);
        x = clampedX(anchorX, minX, maxRight, width);
        y = Math.max(minY, anchorBottomY - height);
        cursor = -1;
        open = true;
    }

    private static int measureWidest(Font font, List<Item> menuItems, boolean withHints) {
        int widest = 0;
        if (menuItems == null) return widest;
        for (Item item : menuItems) {
            int w = font.width(item.label());
            if (withHints && item.hint() != null) w += GAP_SECTION + font.width(item.hint());
            widest = Math.max(widest, w);
        }
        return widest + (hasIcons(menuItems) ? ICON_COLUMN : 0);
    }

    private static boolean hasIcons(List<Item> menuItems) {
        for (Item item : menuItems) if (item.icon() != null) return true;
        return false;
    }

    static int menuWidth(int widestItemWidth) {
        return MathUtil.clamp(widestItemWidth + GAP * 2, MIN_W, MAX_W);
    }

    static int menuHeight(int itemCount) {
        return itemCount * ROW_H + 2;
    }

    static int clampedX(double anchorX, int minX, int maxRight, int width) {
        return (int) MathUtil.clampLowWins(anchorX, minX, maxRight - width);
    }

    static int openY(double anchorY, int height, int minY, int maxBottom) {
        return MathUtil.clampLowWins((int) anchorY, minY, maxBottom - height);
    }

    void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        if (!open) return;
        Tooltips.drawPanel(g, x, y, x + width, y + height);
        int hovered = itemIndexAt(mouseX, mouseY);
        int labelX = x + GAP + (hasIcons(items) ? ICON_COLUMN : 0);
        for (int i = firstVisible; i < Math.min(items.size(), firstVisible + visibleRows); i++) {
            Item item = items.get(i);
            int rowY = y + 1 + (i - firstVisible) * ROW_H;
            boolean isCursor = i == cursor;
            boolean isHovered = i == hovered && item.enabled();
            if (isCursor) {
                g.fill(x + 1, rowY, x + width - 1, rowY + ROW_H, SELECTED);
            } else if (isHovered) {
                g.fill(x + 1, rowY, x + width - 1, rowY + ROW_H, HOVER);
            }
            if (isHovered) g.requestCursor(CursorTypes.POINTING_HAND);

            int labelColor = !item.enabled() ? TEXT_MUTED
                    : isHovered || isCursor ? TEXT : TEXT_DIM;
            int hintX = x + width - GAP;
            if (item.hint() != null && !hintsHidden) {
                int hintW = font.width(item.hint());
                g.text(font, item.hint(), hintX - hintW, rowY + TEXT_INSET_Y, TEXT_MUTED, false);
                hintX -= hintW + GAP;
            }
            if (item.icon() != null) {
                int iconColor = !item.enabled() ? TEXT_MUTED : isHovered || isCursor ? ACCENT : TEXT_DIM;
                Icons.draw(g, item.icon(), x + GAP, rowY + (ROW_H - Icons.SIZE) / 2, iconColor);
            }
            int labelMaxW = Math.max(MIN_LABEL_W, hintX - labelX);
            g.text(font, TextFit.ellipsize(font, item.label().getString(), labelMaxW),
                    labelX, rowY + TEXT_INSET_Y, labelColor, false);
        }
        if (visibleRows < items.size()) {
            int track = height - 2;
            int thumb = Math.max(MIN_THUMB_H, track * visibleRows / items.size());
            int top = y + 1 + (track - thumb) * firstVisible / (items.size() - visibleRows);
            int barLeft = x + width - 1 - SCROLLBAR_W;
            g.fill(barLeft, y + 1, x + width - 1, y + height - 1, Theme.withAlpha(TEXT_MUTED, 0x40));
            g.fill(barLeft, top, x + width - 1, top + thumb, TEXT_DIM);
        }
    }

    boolean mouseScrolled(double delta) {
        if (!open) return false;
        cursor = -1;
        firstVisible = MathUtil.clampLowWins(firstVisible + (delta > 0 ? -1 : delta < 0 ? 1 : 0), 0, items.size() - visibleRows);
        return true;
    }

    boolean mouseClicked(double mouseX, double mouseY) {
        if (!open) return false;
        int index = itemIndexAt(mouseX, mouseY);
        if (index < 0) {
            close();
            return true;
        }
        Item item = items.get(index);
        if (!item.enabled()) return true;
        Runnable action = item.action();
        close();
        action.run();
        return true;
    }

    /** Handles a key while open. Always consumes the key when open, so nothing leaks to the screen below. */
    boolean keyPressed(int keyCode) {
        if (!open) return false;
        switch (keyCode) {
            case KEY_ESCAPE, KEY_TAB -> close();
            case KEY_UP -> moveCursor(-1);
            case KEY_DOWN -> moveCursor(1);
            case KEY_HOME -> {
                cursor = -1;
                moveCursor(1);
            }
            case KEY_END -> {
                cursor = -1;
                moveCursor(-1);
            }
            case KEY_ENTER, KEY_KP_ENTER, KEY_SPACE -> {
                Item chosen = cursor >= 0 && cursor < items.size() && items.get(cursor).enabled()
                        ? items.get(cursor) : null;
                close();
                if (chosen != null) chosen.action().run();
            }
            default -> {
                // Modifiers, letters and everything else: keep the menu open and do not pass them on.
            }
        }
        return true;
    }

    private void moveCursor(int delta) {
        if (items.isEmpty()) return;
        int next = cursor;
        for (int step = 0; step < items.size(); step++) {
            next = next < 0
                    ? (delta > 0 ? 0 : items.size() - 1)
                    : Math.floorMod(next + delta, items.size());
            if (items.get(next).enabled()) {
                cursor = next;
                if (cursor < firstVisible) firstVisible = cursor;
                if (cursor >= firstVisible + visibleRows) firstVisible = cursor - visibleRows + 1;
                return;
            }
        }
    }

    private int itemIndexAt(double mouseX, double mouseY) {
        if (!Rect.containsEdges(x, y + 1, x + width, y + height - 1, mouseX, mouseY)) return -1;
        int index = firstVisible + (int) ((mouseY - y - 1) / ROW_H);
        return index < Math.min(items.size(), firstVisible + visibleRows) ? index : -1;
    }
}
