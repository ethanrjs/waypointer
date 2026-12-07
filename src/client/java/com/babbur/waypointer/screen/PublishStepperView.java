package com.babbur.waypointer.screen;
import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.withAlpha;

/** Draws the upload, review and published tiles for both a first publish and an update. */
final class PublishStepperView {
    private static final int OK = Theme.SUCCESS;
    private static final int ERROR = Theme.DANGER;
    private static final int PENDING_BORDER = 0x48FFFFFF;
    private static final int PENDING_LINE = 0x40FFFFFF;
    private static final int PENDING_FILL = 0x50000000;
    private static final int PENDING_ICON = 0xA080868E;
    private static final long PULSE_MS = 1_400L;
    private static final int LINE_H = Theme.LINE_H;

    private PublishStepperView() {
    }

    /** The row is centred in {@code [x, x + width)} with its tiles' top edge at {@code y}. */
    static void draw(GuiGraphicsExtractor graphics, Font font, PublishStepper.View view,
                     PublishStepper.Size size, int x, int width, int y) {
        int tile = size.tile;
        int stride = tile + size.connector;
        int left = x + (width - size.width()) / 2;
        int lineH = size == PublishStepper.Size.COMPACT ? 1 : 2;
        int lineY = y + (tile - lineH) / 2;
        PublishStepper.Step[] steps = PublishStepper.Step.values();
        for (int i = 0; i < steps.length; i++) {
            int tileX = left + i * stride;
            if (i + 1 < steps.length) {
                // Edge to edge: the line meets both tiles' borders with no gap.
                int color = view.connectorReached(steps[i]) ? OK : PENDING_LINE;
                graphics.fill(tileX + tile, lineY, tileX + stride, lineY + lineH, color);
            }
            PublishStepper.StepState state = view.state(steps[i]);
            drawTile(graphics, steps[i], state, tileX, y, size,
                    view.live() && state == PublishStepper.StepState.ACTIVE);
        }
        Component label = label(view.label());
        if (label == null || view.labelStep() == null) return;
        String text = TextFit.ellipsize(font, label.getString(), width);
        int textW = font.width(text);
        int center = left + view.labelStep().ordinal() * stride + tile / 2;
        int textX = MathUtil.clampLowWins(center - textW / 2, x, x + width - textW);
        int color = view.state(view.labelStep()) == PublishStepper.StepState.FAILED ? ERROR : OK;
        graphics.text(font, text, textX, y + tile + PublishStepper.Size.LABEL_GAP, color, false);
    }

    /** Centred message lines under the steps; returns how many were drawn. */
    static int drawMessage(GuiGraphicsExtractor graphics, Font font, Component message, int color,
                           int x, int width, int y, int maxLines) {
        if (message == null || message.getString().isBlank()) return 0;
        List<FormattedCharSequence> lines = font.split(message, width);
        int count = Math.min(lines.size(), maxLines);
        for (int i = 0; i < count; i++) {
            FormattedCharSequence line = lines.get(i);
            graphics.text(font, line, x + (width - font.width(line)) / 2, y + i * LINE_H, color, false);
        }
        return count;
    }

    static int messageLines(Font font, Component message, int width, int maxLines) {
        if (message == null || message.getString().isBlank()) return 0;
        return Math.min(font.split(message, width).size(), maxLines);
    }

    private static void drawTile(GuiGraphicsExtractor graphics, PublishStepper.Step step,
                                 PublishStepper.StepState state, int x, int y,
                                 PublishStepper.Size size, boolean pulsing) {
        int border;
        int fill;
        int icon;
        switch (state) {
            case ACTIVE -> {
                border = withAlpha(OK, pulsing ? pulseAlpha() : 0xFF);
                fill = withAlpha(OK, 0x2C);
                icon = OK;
            }
            case DONE -> {
                border = withAlpha(OK, 0x90);
                fill = withAlpha(OK, 0x14);
                icon = withAlpha(OK, 0xB0);
            }
            case FAILED -> {
                border = ERROR;
                fill = withAlpha(ERROR, 0x2C);
                icon = ERROR;
            }
            default -> {
                border = PENDING_BORDER;
                fill = PENDING_FILL;
                icon = PENDING_ICON;
            }
        }
        int x2 = x + size.tile;
        int y2 = y + size.tile;
        graphics.fill(x + 1, y + 1, x2 - 1, y2 - 1, Theme.OVERLAY);
        graphics.fill(x + 1, y + 1, x2 - 1, y2 - 1, fill);
        Surfaces.outline(graphics, x, y, x2, y2, border);
        int iconSize = Icons.SIZE * size.iconScale;
        Icons.drawScaled(graphics, icon(step), x + (size.tile - iconSize) / 2,
                y + (size.tile - iconSize) / 2, size.iconScale, icon);
    }

    private static Icons.Icon icon(PublishStepper.Step step) {
        return switch (step) {
            case UPLOAD -> Icons.Icon.UPLOAD;
            case REVIEW -> Icons.Icon.SEARCH;
            case PUBLISHED -> Icons.Icon.CHECK;
        };
    }

    static Component label(PublishStepper.Label label) {
        return switch (label) {
            case NONE -> null;
            case VERIFYING -> Component.translatable(
                    "waypointer.screen.route_publish.step.verifying");
            case PUBLISHING -> Component.translatable(
                    "waypointer.screen.route_publish.step.publishing");
            case WAITING_FOR_REVIEW -> Component.translatable(
                    "waypointer.screen.route_publish.step.reviewing");
            case PUBLISHED -> Component.translatable(
                    "waypointer.screen.route_publish.step.published");
            case FLAGGED -> Component.translatable(
                    "waypointer.screen.route_publish.step.flagged");
            case REJECTED -> Component.translatable(
                    "waypointer.screen.route_publish.step.rejected");
            case NO_RESPONSE -> Component.translatable(
                    "waypointer.screen.route_publish.step.no_response");
            case UNCONFIRMED -> Component.translatable(
                    "waypointer.screen.route_publish.step.unconfirmed");
            case UNVERIFIED -> Component.translatable(
                    "waypointer.screen.route_publish.step.unverified");
            case FAILED -> Component.translatable(
                    "waypointer.screen.route_publish.step.failed");
        };
    }

    private static int pulseAlpha() {
        long now = System.nanoTime() / 1_000_000L;
        double phase = (now % PULSE_MS) / (double) PULSE_MS;
        return 0x90 + (int) Math.round(0x6F * (0.5 + 0.5 * Math.cos(phase * Math.PI * 2)));
    }
}
