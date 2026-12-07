package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;

import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_END;
import static com.babbur.waypointer.compat.InputCompat.KEY_HOME;
import static com.babbur.waypointer.compat.InputCompat.KEY_PAGE_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_PAGE_UP;
import static com.babbur.waypointer.compat.InputCompat.KEY_SPACE;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;

/**
 * An invisible, keyboard-only layer over a painted list: arrow keys, Page Up/Down, Home/End move a
 * cursor, Enter activates the row and Space runs the row's secondary action. Clicks pass through.
 */
final class ListNavigationWidget extends AbstractButton {

    /** Row geometry: offset of the first row inside the widget, distance between rows, row height. */
    record Metrics(int inset, int pitch, int height) {
        Metrics {
            pitch = Math.max(1, pitch);
            height = Math.max(1, height);
        }
    }

    /** The list the widget navigates. */
    interface Rows {
        int count();

        /** The row the cursor starts on (for example the selected one). */
        int initialIndex();

        Component narration(int index);

        void activate(int index);

        int scrollOffset();

        /** Scrolls the row into view. */
        void reveal(int index);

        default boolean hasSecondaryAction() {
            return false;
        }

        default void secondaryAction(int index) {
        }
    }

    private final Metrics metrics;
    private final Rows rows;
    private int cursor = -1;

    ListNavigationWidget(int x, int y, int width, int height, Metrics metrics, Rows rows) {
        super(x, y, width, height, Component.empty());
        this.metrics = metrics;
        this.rows = rows;
    }

    void setCursor(int index) {
        int count = count();
        int next = count == 0 ? -1 : MathUtil.clampLowWins(index, 0, count - 1);
        if (next == cursor) return;
        cursor = next;
        if (cursor >= 0) rows.reveal(cursor);
        refreshMessage();
    }

    int cursor() {
        syncCursor();
        return cursor;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        if (!active || !visible) return;
        syncCursor();
        if (cursor >= 0) rows.activate(cursor);
        refreshMessage();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!active || !visible) return false;
        syncCursor();
        int count = count();
        if (count == 0) return false;
        if (event.key() == KEY_SPACE && rows.hasSecondaryAction()) {
            if (cursor >= 0) {
                rows.secondaryAction(cursor);
                refreshMessage();
            }
            return true;
        }
        int page = Math.max(1, getHeight() / metrics.pitch());
        int next = switch (event.key()) {
            case KEY_UP -> moveIndex(cursor, count, -1);
            case KEY_DOWN -> moveIndex(cursor, count, 1);
            case KEY_PAGE_UP -> moveIndex(cursor, count, -page);
            case KEY_PAGE_DOWN -> moveIndex(cursor, count, page);
            case KEY_HOME -> 0;
            case KEY_END -> count - 1;
            default -> -1;
        };
        if (next >= 0) {
            setCursor(next);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return false;
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return false;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                   float partialTick) {
        if (!isFocused()) return;
        syncCursor();
        if (cursor < 0) return;
        int top = getY() + metrics.inset() - rows.scrollOffset() + cursor * metrics.pitch();
        int bottom = top + metrics.height();
        int clipTop = Math.max(getY(), top);
        int clipBottom = Math.min(getY() + getHeight(), bottom);
        if (clipBottom <= clipTop) return;
        int left = getX();
        int right = getX() + getWidth();
        Surfaces.outline(graphics, left, clipTop, right, clipBottom, Theme.ACCENT);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        syncCursor();
        refreshMessage();
        defaultButtonNarrationText(output);
    }

    static int moveIndex(int current, int count, int delta) {
        if (count <= 0) return -1;
        int safeCurrent = current < 0 ? (delta > 0 ? -1 : 0) : Math.min(current, count - 1);
        return MathUtil.clampLowWins(safeCurrent + delta, 0, count - 1);
    }

    private void syncCursor() {
        int count = count();
        if (count == 0) {
            cursor = -1;
        } else if (cursor < 0 || cursor >= count) {
            int preferred = rows.initialIndex();
            cursor = preferred >= 0 && preferred < count ? preferred : 0;
        }
    }

    private void refreshMessage() {
        int count = count();
        if (cursor < 0 || cursor >= count) {
            setMessage(Component.empty());
            return;
        }
        Component item = rows.narration(cursor);
        setMessage((item == null ? Component.empty() : item.copy())
                .append(Component.literal(". "))
                .append(Component.translatable(
                        "waypointer.screen.list.position", cursor + 1, count)));
    }

    private int count() {
        return Math.max(0, rows.count());
    }
}
