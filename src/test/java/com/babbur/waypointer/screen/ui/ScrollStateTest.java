package com.babbur.waypointer.screen.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScrollStateTest {

    @Test
    void shrinkingContentClampsTheOffset() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 1000);
        scroll.setOffset(900);
        assertEquals(900, scroll.offset());

        scroll.setBounds(100, 300);
        assertEquals(200, scroll.offset());

        scroll.setBounds(400, 300);
        assertEquals(0, scroll.offset());
        assertFalse(scroll.canScroll());
    }

    @Test
    void fractionalTrackpadDeltasAddUpInsteadOfBeingDropped() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 1000);
        scroll.setOffset(500);
        for (int i = 0; i < 10; i++) scroll.scroll(-0.05, 20);
        assertEquals(510, scroll.offset());
    }

    @Test
    void wheelStepsMoveByWholeStepsAndStopAtTheEnds() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 160);
        assertTrue(scroll.scroll(-1, 22));
        assertEquals(22, scroll.offset());
        scroll.scroll(-5, 22);
        assertEquals(60, scroll.offset());
        assertFalse(scroll.scroll(-1, 22));
        scroll.scroll(10, 22);
        assertEquals(0, scroll.offset());
    }

    @Test
    void ensureVisibleScrollsTheLeastDistance() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 1000);
        scroll.ensureVisible(150, 170);
        assertEquals(70, scroll.offset());
        scroll.ensureVisible(80, 100);
        assertEquals(70, scroll.offset());
        scroll.ensureVisible(10, 30);
        assertEquals(10, scroll.offset());
    }

    @Test
    void thumbStaysInsideTheTrackAndRespectsTheMinimumHeight() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 100_000);
        scroll.setOffset(scroll.maxOffset());
        ScrollState.Thumb thumb = scroll.thumb(10, 100);
        assertNotNull(thumb);
        assertEquals(ScrollState.MIN_THUMB_H, thumb.height());
        assertEquals(110, thumb.bottom());

        scroll.setBounds(100, 50);
        assertNull(scroll.thumb(10, 100));
    }

    @Test
    void draggingTheThumbToTheTrackEndReachesTheLastRow() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 400);
        assertTrue(scroll.beginDrag(10, 0, 100));
        scroll.drag(500, 0, 100);
        assertEquals(scroll.maxOffset(), scroll.offset());
        scroll.drag(-500, 0, 100);
        assertEquals(0, scroll.offset());
        scroll.endDrag();
        assertFalse(scroll.drag(50, 0, 100));
    }

    @Test
    void aPlacedBarTakesPressDragAndReleaseWithoutItsGeometry() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 400);
        assertFalse(scroll.pressBar(198, 50), "a bar that was never placed takes no press");

        scroll.placeBar(200, 20, 100);
        assertFalse(scroll.pressBar(150, 50), "left of the grab area");
        assertFalse(scroll.pressBar(198, 10), "above the track");
        assertFalse(scroll.dragBar(110));

        assertTrue(scroll.overBar(198, 50));
        assertTrue(scroll.pressBar(198, 50));
        assertTrue(scroll.dragBar(1000));
        assertEquals(scroll.maxOffset(), scroll.offset());
        assertTrue(scroll.releaseBar());
        assertFalse(scroll.releaseBar());
        assertFalse(scroll.dragBar(20));
        assertEquals(scroll.maxOffset(), scroll.offset());
    }

    @Test
    void aBarWithNothingToScrollTakesNoPress() {
        ScrollState scroll = new ScrollState();
        scroll.setBounds(100, 80);
        scroll.placeBar(200, 20, 100);
        assertFalse(scroll.pressBar(198, 50));
    }

    @Test
    void hitTestsAreHalfOpen() {
        Rect rect = new Rect(10, 10, 20, 20);
        assertTrue(rect.contains(10, 10));
        assertTrue(rect.contains(29.9, 29.9));
        assertFalse(rect.contains(30, 20));
        assertFalse(rect.contains(20, 30));
    }
}
