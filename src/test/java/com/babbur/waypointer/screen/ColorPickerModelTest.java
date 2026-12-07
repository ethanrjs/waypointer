package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.HexColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorPickerModelTest {

    @Test
    void draggingToGreyKeepsTheChosenHue() {
        ColorPickerModel color = new ColorPickerModel(0x3366FF);
        float hue = color.hue();
        color.setSaturationValue(0f, 0.8f);
        color.setRgb(HexColor.parseRgb(color.hex()).orElseThrow());
        assertEquals(hue, color.hue(), 0.001f, "re-reading a grey hex must not snap the hue to red");
    }

    @Test
    void typingAGreyOrBlackKeepsHueAndSaturation() {
        ColorPickerModel color = new ColorPickerModel(0x20C060);
        float hue = color.hue();
        float saturation = color.saturation();

        color.setRgb(0x808080);
        assertEquals(hue, color.hue(), 0.001f);
        assertEquals(0f, color.saturation(), 0.001f);

        color.setRgb(0x000000);
        assertEquals(hue, color.hue(), 0.001f);
        color.setRgb(0x20C060);
        assertEquals(saturation, color.saturation(), 0.01f);
    }

    @Test
    void typedColoursRoundTripThroughHsv() {
        for (int rgb : new int[] {0xFF0000, 0x00FF00, 0x0000FF, 0x123456, 0xFEDCBA, 0xFFFFFF}) {
            ColorPickerModel color = new ColorPickerModel(0);
            color.setRgb(rgb);
            assertEquals(rgb, color.rgb());
        }
    }

    @Test
    void theHexFieldReadsWhatItShows() {
        assertEquals(0x4FB3C4, HexColor.parseRgb("#4fb3c4").orElseThrow());
        assertEquals(0x4FB3C4, HexColor.parseRgb(" 4FB3C4 ").orElseThrow());
        assertTrue(HexColor.parseRgb("+12345").isEmpty());
        assertTrue(HexColor.parseRgb("#FFF").isEmpty());
        assertTrue(HexColor.parseRgb(null).isEmpty());
        assertEquals("#0A0B0C", new ColorPickerModel(0x0A0B0C).hex());
    }
}
