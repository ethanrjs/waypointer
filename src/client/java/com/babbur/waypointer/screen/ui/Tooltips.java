package com.babbur.waypointer.screen.ui;

import com.babbur.waypointer.util.MathUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Tooltips drawn the same way in every screen: vanilla deferred tooltips for hover text, and one
 * panel style for the custom ones (legends, context menus, info popovers).
 */
public final class Tooltips {

    /** Width at which hover tooltips wrap. */
    public static final int WRAP_W = 220;

    private static final int INFO_FILL = 0xFF1A1F24;
    private static final int INFO_FILL_HOVER = 0xFF26343A;
    private static final int SEPARATOR = 0x55FFFFFF;
    private static final int INFO_LINE_GAP = 3;

    private Tooltips() {}

    /** Shows wrapped hover text after the frame, above everything else. */
    public static void show(GuiGraphicsExtractor g, Font font, Component text, int mouseX, int mouseY) {
        if (text == null || text.getString().isEmpty()) return;
        g.setTooltipForNextFrame(font, font.split(text, WRAP_W), mouseX, mouseY);
    }

    /** Draws text cut to {@code maxWidth} and, when it was cut and is hovered, its full text as a tooltip. */
    public static void fittedText(GuiGraphicsExtractor g, Font font, String text, int x, int y, int maxWidth,
                                  int color, int mouseX, int mouseY) {
        TextFit.Fitted fitted = TextFit.fit(font, text, maxWidth);
        g.text(font, fitted.text(), x, y, color, false);
        if (fitted.truncated() && Rect.contains(x, y - 1, maxWidth, font.lineHeight + 2, mouseX, mouseY)) {
            show(g, font, Component.literal(text), mouseX, mouseY);
        }
    }

    /** The panel behind a custom tooltip or popover. */
    public static void drawPanel(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, Theme.OVERLAY);
        Surfaces.outline(g, x1, y1, x2, y2, Theme.BORDER);
    }

    /** The small "i" button that opens an info popover. */
    public static void drawInfoButton(GuiGraphicsExtractor g, Font font, int x, int y, int size, boolean hovered) {
        g.fill(x, y, x + size, y + size, hovered ? Theme.BORDER_STRONG : Theme.BORDER);
        g.fill(x + 1, y + 1, x + size - 1, y + size - 1, hovered ? INFO_FILL_HOVER : INFO_FILL);
        int glyphX = x + (size - (font.width("i") - 1)) / 2;
        g.text(font, "i", glyphX, y + (size - 7) / 2, hovered ? Theme.ACCENT : Theme.TEXT_DIM, false);
    }

    /** A titled two-column legend (label, description), scaled down to fit small screens. */
    public static void drawInfo(GuiGraphicsExtractor g, Font font, String title, String[] labels,
                                String[] descriptions, int[] labelColors, int mouseX, int mouseY,
                                int maxRight, int maxBottom) {
        int lineCount = Math.min(labels.length, descriptions.length);
        int pad = Theme.GAP;
        int maxLabelWidth = 0;
        int maxLineWidth = font.width(title);
        for (int i = 0; i < lineCount; i++) {
            maxLabelWidth = Math.max(maxLabelWidth, font.width(labels[i]));
        }
        for (int i = 0; i < lineCount; i++) {
            maxLineWidth = Math.max(maxLineWidth, maxLabelWidth + Theme.GAP + font.width(descriptions[i]));
        }

        int w = maxLineWidth + pad * 2;
        int h = pad * 2 + font.lineHeight + 5
                + lineCount * font.lineHeight + Math.max(0, lineCount - 1) * INFO_LINE_GAP;
        float scale = infoScale(w, h, maxRight, maxBottom);
        int x = MathUtil.clampLowWins(mouseX + 12, Theme.PAD_OUTER, (int) (maxRight - w * scale));
        int y = MathUtil.clampLowWins(mouseY + 12, Theme.PAD_OUTER, (int) (maxBottom - h * scale));
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        drawPanel(g, 0, 0, w, h);

        g.text(font, title, pad, pad, Theme.ACCENT, false);
        int separatorY = pad + font.lineHeight + 2;
        g.fill(pad, separatorY, w - pad, separatorY + 1, SEPARATOR);
        int rowY = separatorY + 4;
        for (int i = 0; i < lineCount; i++) {
            int labelColor = labelColors != null && i < labelColors.length ? labelColors[i] : Theme.TEXT;
            g.text(font, labels[i], pad, rowY, labelColor, false);
            g.text(font, descriptions[i], pad + maxLabelWidth + Theme.GAP, rowY, Theme.TEXT_DIM, false);
            rowY += font.lineHeight + INFO_LINE_GAP;
        }
        g.pose().popMatrix();
    }

    /** Scale that fits a {@code width x height} popover inside the screen, never above 1. */
    public static float infoScale(int width, int height, int maxRight, int maxBottom) {
        return Math.min(1.0f, Math.min(
                Math.max(1, maxRight - Theme.PAD_OUTER) / (float) width,
                Math.max(1, maxBottom - Theme.PAD_OUTER) / (float) height));
    }
}
