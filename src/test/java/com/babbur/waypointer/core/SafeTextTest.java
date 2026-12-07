package com.babbur.waypointer.core;

import com.babbur.waypointer.codec.WaypointCodec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafeTextTest {

    @Test
    void formattingCodesControlsAndDirectionOverridesNeverReachTheScreen() {
        assertEquals("cFree coins", SafeText.line("\u00A7cFree coins"));
        assertEquals("Route evil", SafeText.line("Route\u202E evil"));
        assertEquals("ab", SafeText.line("a\u200Bb\u2066"));
        assertEquals("a b", SafeText.line(" a\u0007 b\u0085 "));
        assertEquals("line one\nline two", SafeText.paragraph("line one\nline two\r"));
        assertEquals("line oneline two", SafeText.line("line one\nline two"));
    }

    @Test
    void invisibleAndDirectionCharactersAreHiddenAndTheirNeighboursAreNot() {
        for (char hidden : new char[] {'\u061C', '\u200B', '\u200E', '\u200F', '\u202A',
                '\u202E', '\u2060', '\u2069', '\uFEFF'}) {
            assertTrue(SafeText.isHidden(hidden), Integer.toHexString(hidden));
        }
        for (char kept : new char[] {'\u061B', '\u200A', '\u200C', '\u200D', '\u2029',
                '\u202F', '\u205F', '\u206A', '\uFEFE'}) {
            assertFalse(SafeText.isHidden(kept), Integer.toHexString(kept));
        }
    }

    @Test
    void ordinaryTextAndEmojiSurvive() {
        assertEquals("Mines of Divan → Jungle ⛏", SafeText.line("Mines of Divan → Jungle ⛏"));
        assertEquals("👨\u200D👩", SafeText.line("👨\u200D👩"), "joined emoji keep their joiner");
        assertEquals("日本語のルート", SafeText.line("日本語のルート"));
    }

    @Test
    void waypointNamesFromSharesDropDirectionOverridesToo() {
        assertEquals("Chest", WaypointCodec.Options.sanitizeLabel("\u202EChest"));
    }
}
