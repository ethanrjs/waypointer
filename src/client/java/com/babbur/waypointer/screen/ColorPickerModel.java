package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.HexColor;
import com.babbur.waypointer.util.MathUtil;

/**
 * The colour picker's state. Hue, saturation and value are the source of truth; RGB is derived.
 * Setting an RGB value that does not carry a hue (a grey) or a saturation (black) keeps the
 * previous one, so the sliders do not jump while the user picks greys.
 */
final class ColorPickerModel {

    private static final float MAX_HUE = 359.9999f;

    private float hue;
    private float saturation;
    private float value;

    ColorPickerModel(int rgb) {
        float[] hsv = rgbToHsv(rgb & 0xFFFFFF);
        hue = hsv[0];
        saturation = hsv[1];
        value = hsv[2];
    }

    float hue() {
        return hue;
    }

    float saturation() {
        return saturation;
    }

    float value() {
        return value;
    }

    int rgb() {
        return hsvToRgb(hue, saturation, value);
    }

    String hex() {
        return HexColor.format(rgb());
    }

    void setHue(float hue) {
        this.hue = clampHue(hue);
    }

    void setSaturationValue(float saturation, float value) {
        this.saturation = clamp01(saturation);
        this.value = clamp01(value);
    }

    /** Takes a typed colour. A grey keeps the current hue; black also keeps the current saturation. */
    void setRgb(int rgb) {
        rgb &= 0xFFFFFF;
        if (rgb == rgb()) return;
        float[] hsv = rgbToHsv(rgb);
        if (hsv[2] > 0f && hsv[1] > 0f) hue = hsv[0];
        if (hsv[2] > 0f) saturation = hsv[1];
        value = hsv[2];
    }

    static int hsvToRgb(float h, float s, float v) {
        float c = v * s;
        float hp = h / 60f;
        float x = c * (1f - Math.abs((hp % 2f) - 1f));
        float r;
        float g;
        float b;
        if (hp < 1)      { r = c; g = x; b = 0; }
        else if (hp < 2) { r = x; g = c; b = 0; }
        else if (hp < 3) { r = 0; g = c; b = x; }
        else if (hp < 4) { r = 0; g = x; b = c; }
        else if (hp < 5) { r = x; g = 0; b = c; }
        else             { r = c; g = 0; b = x; }
        float m = v - c;
        int ri = Math.round((r + m) * 255f);
        int gi = Math.round((g + m) * 255f);
        int bi = Math.round((b + m) * 255f);
        return (MathUtil.clampByte(ri) << 16) | (MathUtil.clampByte(gi) << 8) | MathUtil.clampByte(bi);
    }

    static float[] rgbToHsv(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255f;
        float g = ((rgb >> 8) & 0xFF) / 255f;
        float b = (rgb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float h;
        if (delta < 1e-6f)      h = 0f;
        else if (max == r)      h = 60f * (((g - b) / delta) % 6f);
        else if (max == g)      h = 60f * (((b - r) / delta) + 2f);
        else                    h = 60f * (((r - g) / delta) + 4f);
        if (h < 0f) h += 360f;
        float s = max < 1e-6f ? 0f : delta / max;
        return new float[] { h, s, max };
    }

    private static float clampHue(float hue) {
        if (!Float.isFinite(hue)) return 0f;
        return MathUtil.clampLowWins(hue, 0f, MAX_HUE);
    }

    private static float clamp01(float v) {
        return Float.isFinite(v) ? MathUtil.clampLowWins(v, 0f, 1f) : 0f;
    }
}
