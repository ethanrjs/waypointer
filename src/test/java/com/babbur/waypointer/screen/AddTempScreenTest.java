package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.TempMode;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddTempScreenTest {
    @Test
    void onlyTheTimedModeUsesADuration() {
        assertTrue(AddTempScreen.TempMode.of(TempMode.TIME).usesDuration());
        assertFalse(AddTempScreen.TempMode.of(TempMode.UNTIL_REACHED).usesDuration());
        assertFalse(AddTempScreen.TempMode.of(TempMode.UNTIL_LEAVE).usesDuration());
        assertFalse(AddTempScreen.TempMode.of(TempMode.NONE).usesDuration());
    }

    @Test
    void modeCycleVisitsEveryTemporaryModeAndNeverNone() {
        AddTempScreen.TempMode mode = AddTempScreen.TempMode.TIME;
        for (int i = 0; i < AddTempScreen.TempMode.values().length; i++) {
            assertTrue(mode.waypointMode.isTemporary());
            mode = mode.next();
        }
        assertEquals(AddTempScreen.TempMode.TIME, mode);
        assertEquals(TempMode.UNTIL_LEAVE, AddTempScreen.TempMode.of(TempMode.NONE).waypointMode);
    }

    @Test
    void invalidDurationsAreRejectedRatherThanClampedOrKept() {
        assertEquals(OptionalInt.of(7), AddTempScreen.parseDurationSeconds(" 7 "));
        assertEquals(OptionalInt.of(24 * 60 * 60), AddTempScreen.parseDurationSeconds(String.valueOf(24 * 60 * 60)));
        for (String invalid : new String[]{"0", "-4", "99999", "", "abc", null}) {
            assertTrue(AddTempScreen.parseDurationSeconds(invalid).isEmpty(), String.valueOf(invalid));
        }
    }
}
