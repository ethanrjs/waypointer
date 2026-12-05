package com.babbur.waypointer.commands;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoordinateInputTest {

    private static final int[] HERE = { 100, 64, -20 };

    @Test
    void absoluteCoordinatesNeedNoPlayerAndKeepTheName() {
        CoordinateInput.Parsed parsed = CoordinateInput.parse("12 70 -4 Secret Lever");
        assertEquals(CoordinateInput.Kind.COORDINATES, parsed.kind());
        assertFalse(parsed.relative());
        assertArrayEquals(new int[]{ 12, 70, -4 }, parsed.resolve(null));
        assertEquals("Secret Lever", parsed.rest());
    }

    @Test
    void tildesAreOffsetsFromThePlayerPerAxis() {
        CoordinateInput.Parsed parsed = CoordinateInput.parse("~3 ~ ~-22");
        assertTrue(parsed.relative());
        assertArrayEquals(new int[]{ 103, 64, -42 }, parsed.resolve(HERE));
        assertEquals("", parsed.rest());

        assertArrayEquals(new int[]{ 103, 70, -20 },
                CoordinateInput.parse("~3 70 ~").resolve(HERE));
    }

    @Test
    void relMakesEveryAxisAnOffset() {
        CoordinateInput.Parsed parsed = CoordinateInput.parse("rel 3 5 -22 Chest");
        assertTrue(parsed.relative());
        assertArrayEquals(new int[]{ 103, 69, -42 }, parsed.resolve(HERE));
        assertEquals("Chest", parsed.rest());
        assertArrayEquals(new int[]{ 101, 64, -20 },
                CoordinateInput.parse("RELATIVE 1, 0, 0").resolve(HERE));
    }

    @Test
    void commasAndDecimalsAreAccepted() {
        CoordinateInput.Parsed parsed = CoordinateInput.parse("12, 70, -4.5, Lever");
        assertArrayEquals(new int[]{ 12, 70, -5 }, parsed.resolve(null));
        assertEquals("Lever", parsed.rest());
    }

    @Test
    void namesStayNames() {
        for (String name : new String[]{ "", "Secret Lever", "3", "2 chests", "1st floor",
                "rel ic", "relative path", "12 70 hi" }) {
            assertEquals(CoordinateInput.Kind.NONE, CoordinateInput.parse(name).kind(), name);
        }
    }

    @Test
    void halfTypedCoordinatesAreNotTurnedIntoNames() {
        for (String typo : new String[]{ "12 70", "~3 ~5", "~ Lever", "rel", "rel 3 5" }) {
            assertEquals(CoordinateInput.Kind.INCOMPLETE, CoordinateInput.parse(typo).kind(), typo);
        }
    }

    @Test
    void longNumberTyposAreOutOfRangeRatherThanNames() {
        assertEquals(CoordinateInput.Kind.OUT_OF_RANGE, CoordinateInput.parse("1234567890 64 0").kind());
        assertEquals(CoordinateInput.Kind.OUT_OF_RANGE, CoordinateInput.parse("12 64 40000000000").kind());
    }

    @Test
    void offsetsThatLeaveTheWorldAreCaughtAfterResolving() {
        int[] block = CoordinateInput.parse("~30000000 ~ ~").resolve(new int[]{ 29_999_999, 64, 0 });
        assertFalse(CoordinateInput.inWorld(block));
        assertTrue(CoordinateInput.inWorld(CoordinateInput.parse("~1 ~ ~").resolve(HERE)));
        int[] saturated = CoordinateInput.parse("~30000000 ~ ~").resolve(new int[]{ Integer.MAX_VALUE, 0, 0 });
        assertEquals(Integer.MAX_VALUE, saturated[0]);
    }

    @Test
    void coordinatesOutsideTheWorldAreRejected() {
        assertEquals(CoordinateInput.Kind.OUT_OF_RANGE,
                CoordinateInput.parse("40000000 64 0").kind());
        assertEquals(CoordinateInput.Kind.OUT_OF_RANGE,
                CoordinateInput.parse("0 999999 0").kind());
    }
}
