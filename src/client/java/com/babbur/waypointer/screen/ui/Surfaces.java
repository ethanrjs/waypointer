package com.babbur.waypointer.screen.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.function.DoubleSupplier;

/**
 * Backgrounds every dialog shares: the scrim behind it, its panel and outline. All of them honour
 * the menu-opacity setting, so a see-through menu stays see-through in every dialog.
 */
public final class Surfaces {

    /** The menu-opacity setting; fully opaque until the client hands over its config. */
    private static volatile DoubleSupplier menuOpacity = () -> 1.0;

    private Surfaces() {}

    /** Called once by the client: dialogs follow this menu-opacity setting from then on. */
    public static void useMenuOpacity(DoubleSupplier setting) {
        menuOpacity = setting;
    }

    public static float menuOpacity() {
        return (float) menuOpacity.getAsDouble();
    }

    /** Scales a fill's alpha by the menu-opacity setting. */
    public static int translucent(int argb) {
        return scaleAlpha(argb, menuOpacity());
    }

    static int scaleAlpha(int argb, float opacity) {
        if (opacity >= 1.0f) return argb;
        int alpha = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, opacity));
        return (alpha << 24) | (argb & 0xFFFFFF);
    }

    /** Dims the whole screen behind a dialog. */
    public static void scrim(GuiGraphicsExtractor g, int width, int height) {
        g.fill(0, 0, width, height, translucent(Theme.SCRIM));
    }

    /** A dialog panel: translucent surface with a one-pixel border. */
    public static void panel(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, translucent(Theme.SURFACE));
        outline(g, x1, y1, x2, y2, Theme.BORDER);
    }

    /** Scrim over the whole screen, then a panel. */
    public static void dialog(GuiGraphicsExtractor g, int screenWidth, int screenHeight,
                              int x1, int y1, int x2, int y2) {
        scrim(g, screenWidth, screenHeight);
        panel(g, x1, y1, x2, y2);
    }

    /** A one-pixel, square-cornered outline inside {@code [x1, x2) x [y1, y2)}. */
    public static void outline(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1, y1, x2, y1 + 1, color);
        g.fill(x1, y2 - 1, x2, y2, color);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, color);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, color);
    }

    /**
     * In a world with a see-through menu, replaces the vanilla blur with a light tint so the
     * world shows through. Returns false when the vanilla background should be drawn instead.
     */
    public static boolean seeThroughBackground(GuiGraphicsExtractor g, int width, int height) {
        float opacity = menuOpacity();
        if (opacity >= 1.0f || Minecraft.getInstance().level == null) return false;
        g.fill(0, 0, width, height, Math.round(0x50 * opacity) << 24);
        return true;
    }
}
