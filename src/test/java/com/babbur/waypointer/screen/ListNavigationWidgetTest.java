package com.babbur.waypointer.screen;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import com.babbur.waypointer.compat.InputCompat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ListNavigationWidgetTest {

    @Test
    void keyboardMovementClampsToTheAvailableRows() {
        assertEquals(-1, ListNavigationWidget.moveIndex(0, 0, 1));
        assertEquals(0, ListNavigationWidget.moveIndex(-1, 4, -1));
        assertEquals(0, ListNavigationWidget.moveIndex(-1, 4, 1));
        assertEquals(0, ListNavigationWidget.moveIndex(0, 4, -10));
        assertEquals(3, ListNavigationWidget.moveIndex(2, 4, 10));
    }

    @Test
    void keyboardLayerIsPointerTransparentForThePaintedRowsBelowIt() {
        ListNavigationWidget widget = new ListNavigationWidget(
                10, 20, 100, 80, METRICS, rows(0, null));

        assertFalse(widget.isMouseOver(50, 50));
    }

    @Test
    void spaceRunsTheSecondaryActionInsteadOfActivatingTheRow() {
        AtomicInteger toggled =
                new AtomicInteger(-1);
        ListNavigationWidget widget = new ListNavigationWidget(
                10, 20, 100, 80, METRICS, rows(1, toggled::set));
        widget.active = true;
        widget.visible = true;

        assertEquals(true, widget.keyPressed(new KeyEvent(
                InputCompat.KEY_SPACE, 0, 0)));
        assertEquals(1, toggled.get(),
                "space must act on the cursor row without pressing the widget");
    }

    private static final ListNavigationWidget.Metrics METRICS = new ListNavigationWidget.Metrics(0, 22, 20);

    /** Three rows starting on {@code initial}; {@code secondary} handles Space, or null for none. */
    private static ListNavigationWidget.Rows rows(int initial, java.util.function.IntConsumer secondary) {
        return new ListNavigationWidget.Rows() {
            @Override
            public int count() {
                return 3;
            }

            @Override
            public int initialIndex() {
                return initial;
            }

            @Override
            public Component narration(int index) {
                return Component.empty();
            }

            @Override
            public void activate(int index) {
            }

            @Override
            public int scrollOffset() {
                return 0;
            }

            @Override
            public void reveal(int index) {
            }

            @Override
            public boolean hasSecondaryAction() {
                return secondary != null;
            }

            @Override
            public void secondaryAction(int index) {
                if (secondary != null) secondary.accept(index);
            }
        };
    }
}
