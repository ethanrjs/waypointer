package com.babbur.waypointer.screen;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import com.babbur.waypointer.screen.ui.Theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static com.babbur.waypointer.compat.InputCompat.KEY_A;
import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_ESCAPE;
import static com.babbur.waypointer.compat.InputCompat.KEY_LEFT_SHIFT;
import static com.babbur.waypointer.compat.InputCompat.KEY_TAB;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;

class ContextMenuOverlayTest {

    @Test
    void tallMenusScrollAndKeyboardNavigationRevealsTheLastAction() {
        AtomicInteger picked = new AtomicInteger(-1);
        List<ContextMenuOverlay.Item> items = IntStream.range(0, 12)
                .mapToObj(i -> item("Item " + i, () -> picked.set(i))).toList();
        ContextMenuOverlay menu = new ContextMenuOverlay();
        menu.openMeasured(items, 100, 40, 40, 0, 0, 400, 90);
        assertTrue(menu.mouseScrolled(-1));
        assertTrue(menu.mouseClicked(45, 4), "the top visible row follows scrolling");
        assertEquals(1, picked.get());
        menu.openMeasured(items, 100, 40, 40, 0, 0, 400, 90);
        assertTrue(menu.keyPressed(KEY_UP));
        assertTrue(menu.keyPressed(KEY_ENTER));
        assertEquals(11, picked.get(), "the last row remains keyboard accessible");
        menu.openMeasured(items, 100, 40, 40, 0, 0, 400, 90);
        assertTrue(menu.mouseClicked(45, 94));
        assertFalse(menu.isOpen(), "clicking below the visible menu dismisses it");
        assertEquals(11, picked.get(), "invisible rows cannot be clicked");
    }

    private static ContextMenuOverlay.Item item(String label, Runnable action) {
        ContextMenuOverlay.Item hinted = ContextMenuOverlay.Item.of(
                Component.literal(label), "Space", action);
        assertTrue(hinted.enabled());
        return ContextMenuOverlay.Item.of(Component.literal(label), action);
    }

    private static ContextMenuOverlay openedMenu(List<ContextMenuOverlay.Item> items) {
        ContextMenuOverlay menu = new ContextMenuOverlay();
        menu.openMeasured(items, 100, 40, 40, 0, 0, 400, 300);
        return menu;
    }

    @Test
    void menuGeometryClampsWidthAndFlipsAboveWhenClippingTheBottom() {
        assertTrue(ContextMenuOverlay.menuWidth(164) > 164, "items keep their padding");
        assertEquals(ContextMenuOverlay.menuWidth(900), ContextMenuOverlay.menuWidth(5000), "width is capped");
        assertEquals(ContextMenuOverlay.menuWidth(1), ContextMenuOverlay.menuWidth(20), "short menus get a minimum width");

        assertEquals(16, ContextMenuOverlay.clampedX(16.0, 16, 400, 130));
        assertEquals(270, ContextMenuOverlay.clampedX(390.0, 16, 400, 130));

        assertEquals(100, ContextMenuOverlay.openY(100.0, 68, 16, 300));
        assertEquals(242, ContextMenuOverlay.openY(290.0, 58, 16, 300));
        assertEquals(16, ContextMenuOverlay.openY(20.0, 500, 16, 300));
    }

    @Test
    void openingRequiresItemsAndOpenAboveSitsOnTheAnchor() {
        ContextMenuOverlay menu = new ContextMenuOverlay();
        menu.openMeasured(List.of(), 100, 0, 0, 0, 0, 400, 300);
        assertFalse(menu.isOpen());

        menu.openAboveMeasured(List.of(item("a", () -> {})), 60,
                20, 200, 16, 16, 400);
        assertTrue(menu.isOpen());
        menu.close();
        assertFalse(menu.isOpen());
    }

    @Test
    void clicksRunEnabledItemsAndAlwaysConsumeWhileOpen() {
        AtomicInteger ran = new AtomicInteger();
        ContextMenuOverlay menu = openedMenu(List.of(
                item("first", ran::incrementAndGet),
                ContextMenuOverlay.Item.disabled(Component.literal("second"), null)));

        assertTrue(menu.mouseClicked(45, 40 + 1 + Theme.ROW_H + 4));
        assertEquals(0, ran.get(), "disabled rows must not run");
        assertTrue(menu.isOpen(), "disabled rows keep the menu open");

        assertTrue(menu.mouseClicked(45, 44));
        assertEquals(1, ran.get());
        assertFalse(menu.isOpen(), "running an item closes the menu");

        assertFalse(menu.mouseClicked(45, 44), "closed menus ignore clicks");

        menu = openedMenu(List.of(item("only", ran::incrementAndGet)));
        assertTrue(menu.mouseClicked(5, 5), "outside clicks are consumed");
        assertFalse(menu.isOpen(), "outside clicks dismiss");
        assertEquals(1, ran.get());
    }

    @Test
    void keyboardCursorSkipsDisabledRowsAndWrapsInBothDirections() {
        AtomicInteger ran = new AtomicInteger();
        ContextMenuOverlay menu = openedMenu(List.of(
                item("first", ran::incrementAndGet),
                ContextMenuOverlay.Item.disabled(Component.literal("second"), null),
                item("third", () -> ran.addAndGet(10))));

        assertTrue(menu.keyPressed(KEY_UP), "up from nowhere lands on the last enabled row");
        assertTrue(menu.keyPressed(KEY_ENTER));
        assertEquals(10, ran.get());
        assertFalse(menu.isOpen());

        menu = openedMenu(List.of(
                item("first", ran::incrementAndGet),
                ContextMenuOverlay.Item.disabled(Component.literal("second"), null),
                item("third", () -> ran.addAndGet(10))));
        assertTrue(menu.keyPressed(KEY_DOWN));
        assertTrue(menu.keyPressed(KEY_DOWN));
        assertTrue(menu.keyPressed(KEY_ENTER), "down skips the disabled middle row");
        assertEquals(20, ran.get());

        menu = openedMenu(List.of(item("only", ran::incrementAndGet)));
        assertTrue(menu.keyPressed(KEY_ESCAPE));
        assertFalse(menu.isOpen());

        menu = openedMenu(List.of(item("only", ran::incrementAndGet)));
        assertTrue(menu.keyPressed(KEY_ENTER),
                "enter with no cursor just dismisses");
        assertFalse(menu.isOpen());
        assertEquals(20, ran.get(), "nothing runs without a cursor");

        menu = openedMenu(List.of(item("only", ran::incrementAndGet)));
        assertTrue(menu.keyPressed(KEY_LEFT_SHIFT), "a bare modifier is not passed to the screen underneath");
        assertTrue(menu.isOpen(), "a bare modifier keeps the menu open");
        assertTrue(menu.keyPressed(KEY_A), "unhandled keys are not passed to the screen underneath");
        assertTrue(menu.isOpen(), "unhandled keys keep the menu open");
        assertTrue(menu.keyPressed(KEY_TAB));
        assertFalse(menu.isOpen(), "tab leaves the menu");
        assertFalse(menu.keyPressed(KEY_ENTER), "closed menus ignore keys");
    }
}
