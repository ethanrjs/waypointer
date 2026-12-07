package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.ui.FooterLayout;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BORDER_STRONG;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.LINE_H;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.ui.Theme.withAlpha;

public final class GuiTokens {

    public static final int SIDEBAR_W = 156;
    public static final int CHIP_H = 11;
    private static final int CHIP_PAD = 4;
    public static final int MINI_CHECK = 9;
    private static final int TIGHT_BUTTON_MIN_W = 36;
    private static final int MIN_FOOTER_BUTTON_W = 60;
    private static final int CONTROL_IDLE = 0xE0181D22;
    private static final int CONTROL_HOVER = 0xF026343A;
    private static final int CONTROL_DISABLED = 0xB0121519;
    private static final int CONTROL_BORDER = 0x5AFFFFFF;
    private static final int CONTROL_HIGHLIGHT = 0x24FFFFFF;

    private GuiTokens() {}

    static void drawDragOutline(GuiGraphicsExtractor graphics, int left, int top,
                                int right, int bottom, int color, boolean dashed) {
        int dash = dashed ? 4 : Math.max(right - left, bottom - top);
        if (dash <= 0) return;
        int step = dashed ? 7 : dash;
        for (int x = left; x < right; x += step) {
            graphics.fill(x, top, Math.min(x + dash, right), top + 1, color);
            graphics.fill(x, bottom - 1, Math.min(x + dash, right), bottom, color);
        }
        for (int y = top; y < bottom; y += step) {
            graphics.fill(left, y, left + 1, Math.min(y + dash, bottom), color);
            graphics.fill(right - 1, y, right, Math.min(y + dash, bottom), color);
        }
    }

    public static int chipWidth(Font font, String label) {
        return font.width(label) + CHIP_PAD * 2;
    }

    /**
     * A compact status badge (Public, Changed, Installed...): tinted fill, outline and text in
     * one status colour. Returns its width.
     */
    public static int drawChip(GuiGraphicsExtractor g, Font font, String label, int x, int y, int color) {
        int w = chipWidth(font, label);
        g.fill(x + 1, y + 1, x + w - 1, y + CHIP_H - 1, withAlpha(color, 0x26));
        Surfaces.outline(g, x, y, x + w, y + CHIP_H, withAlpha(color, 0xC0));
        g.text(font, label, x + CHIP_PAD, y + 2, color, false);
        return w;
    }

    /** Empty or waiting content (a map, a list): a quiet frame with an icon and one line. */
    public static void drawPlaceholder(GuiGraphicsExtractor g, Font font, int x1, int y1, int x2, int y2,
                                       Icons.Icon icon, Component message, int color) {
        g.fill(x1, y1, x2, y2, 0x40000000);
        Surfaces.outline(g, x1, y1, x2, y2, BORDER);
        int scale = y2 - y1 >= 72 && x2 - x1 >= 96 ? 2 : 1;
        int iconSize = Icons.SIZE * scale;
        boolean showIcon = icon != null && y2 - y1 >= iconSize + 24;
        String text = message == null ? "" : TextFit.ellipsize(font, message.getString(), Math.max(10, x2 - x1 - GAP * 2));
        int blockH = (showIcon ? iconSize + GAP_TIGHT + 2 : 0) + (text.isEmpty() ? 0 : 9);
        int y = y1 + (y2 - y1 - blockH) / 2;
        if (showIcon) {
            Icons.drawScaled(g, icon, x1 + (x2 - x1 - iconSize) / 2, y, scale, withAlpha(color, 0xC0));
            y += iconSize + GAP_TIGHT + 2;
        }
        if (!text.isEmpty()) g.text(font, text, x1 + (x2 - x1 - font.width(text)) / 2, y, color, false);
    }

    /**
     * A callout: a coloured edge, a faint tint, an icon and wrapped text. Returns its height, or 0
     * when {@code maxLines} leaves no room.
     */
    public static int drawNotice(GuiGraphicsExtractor g, Font font, int x, int y, int width,
                                 Icons.Icon icon, Component text, int color, int maxLines) {
        int textX = x + GAP + (icon == null ? 0 : Icons.SIZE + GAP_TIGHT);
        var lines = font.split(text, Math.max(10, x + width - GAP - textX));
        int count = Math.min(lines.size(), maxLines);
        if (count <= 0) return 0;
        int h = Math.max(Icons.SIZE + GAP_TIGHT * 2, count * LINE_H + GAP_TIGHT * 2 + 1);
        g.fill(x, y, x + width, y + h, withAlpha(color, 0x18));
        g.fill(x, y, x + 2, y + h, color);
        if (icon != null) Icons.draw(g, icon, x + GAP, y + (h - Icons.SIZE) / 2, color);
        int textY = y + (h - count * LINE_H) / 2 + 1;
        for (int i = 0; i < count; i++) g.text(font, lines.get(i), textX, textY + i * LINE_H, color, false);
        return h;
    }

    /** A destructive action: red label and icon, so it never reads like its neighbours. */
    public static StyledButton dangerButton(int x, int y, int width, int height, Component message,
                                      Button.OnPress onPress) {
        return styledButton(x, y, width, height, colored(message, DANGER), onPress, null, Icons.Icon.TRASH);
    }

    public static MutableComponent colored(Component message, int argb) {
        return message.copy().withStyle(
                style -> style.withColor(TextColor.fromRgb(argb & 0xFFFFFF)));
    }

    public static class StyledButton extends Button {
        private static final int VISIBLE_GLYPH_HEIGHT = 8;
        static final int ICON_GAP = 4;

        private Icons.Icon icon;
        private boolean iconOnly;
        private boolean iconAfterLabel;

        public StyledButton(int x, int y, int width, int height,
                            Component message, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        }

        public StyledButton icon(Icons.Icon icon) {
            this.icon = icon;
            return this;
        }

        public Icons.Icon icon() {
            return icon;
        }

        /** Draws the icon after the label, for forward actions such as Next. */
        public StyledButton iconAfterLabel() {
            this.iconAfterLabel = true;
            return this;
        }

        public void setIconOnly(boolean iconOnly) {
            this.iconOnly = iconOnly && icon != null;
        }

        /** When the label cannot fit, shows just the icon and moves the label into a tooltip. */
        public StyledButton fitLabel(Font font) {
            if (icon != null && font.width(getMessage()) + 10 > getWidth()) {
                setIconOnly(true);
                setTooltip(Tooltip.create(getMessage()));
            }
            return this;
        }

        boolean showsIcon(Font font, String label) {
            if (icon == null || getHeight() < Icons.SIZE) return false;
            int needed = Icons.SIZE + (label.isEmpty() ? 0 : ICON_GAP + font.width(label));
            return needed <= getWidth() - 10;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int x1 = getX();
            int y1 = getY();
            boolean highlighted = active && isHoveredOrFocused();
            drawControlFrame(g, x1, y1, getWidth(), getHeight(), active, highlighted, isFocused());

            var font = Minecraft.getInstance().font;
            int styledText = getMessage().getStyle().getColor() == null
                    ? TEXT
                    : 0xFF000000 | getMessage().getStyle().getColor().getValue();
            int color = active ? styledText : TEXT_MUTED;
            String label = iconOnly ? "" : getMessage().getString();
            boolean showIcon = iconOnly || showsIcon(font, label);
            int iconW = showIcon ? Icons.SIZE : 0;
            int gap = showIcon && !label.isEmpty() ? ICON_GAP : 0;
            String clipped = font.plainSubstrByWidth(label, Math.max(0, getWidth() - 10 - iconW - gap));
            int contentW = iconW + gap + font.width(clipped);
            int contentX = x1 + (getWidth() - contentW) / 2;
            int textX = iconAfterLabel ? contentX : contentX + iconW + gap;
            if (showIcon) {
                int iconColor = !active ? TEXT_MUTED : highlighted ? ACCENT : styledText;
                int iconX = iconAfterLabel ? contentX + font.width(clipped) + gap : contentX;
                Icons.draw(g, icon, iconX, y1 + (getHeight() - Icons.SIZE) / 2, iconColor);
            }
            g.text(font, clipped, textX, opticalTextY(y1, getHeight()), color, false);
        }
    }

    /**
     * A select control: its value on the left and an arrow on the right that points up while its
     * menu is open, like the catalog's zone and sort pickers.
     */
    public static final class SelectButton extends StyledButton {
        private final java.util.function.BooleanSupplier open;

        public SelectButton(int x, int y, int width, int height, Component value, OnPress onPress,
                            java.util.function.BooleanSupplier open) {
            super(x, y, width, height, value, onPress);
            this.open = open;
        }

        /** The width that shows {@code value} whole, with room for the arrow. */
        public static int naturalWidth(Font font, Component value) {
            return font.width(value) + GAP + 22;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            boolean highlighted = active && isHoveredOrFocused();
            boolean shown = open.getAsBoolean();
            drawControlFrame(g, getX(), getY(), getWidth(), getHeight(), active, highlighted, isFocused());
            var font = Minecraft.getInstance().font;
            g.text(font, TextFit.ellipsize(font, getMessage().getString(), Math.max(12, getWidth() - GAP - 18)),
                    getX() + GAP, opticalTextY(getY(), getHeight()), active ? TEXT : TEXT_MUTED, false);
            drawDirectionGlyph(g, shown ? Direction.UP : Direction.DOWN, getX() + getWidth() - 13,
                    getY() + getHeight() / 2 - 1, shown ? ACCENT : highlighted ? TEXT : TEXT_DIM);
        }
    }

    public enum Direction {
        UP,
        DOWN,
        LEFT,
        RIGHT
    }

    /** A button that shows only an arrow; its message is the narration and tooltip. */
    public static final class DirectionButton extends StyledButton {
        private final Direction direction;

        private DirectionButton(int x, int y, int width, int height,
                                Component message, Direction direction, OnPress onPress) {
            super(x, y, width, height, message, onPress);
            this.direction = direction;
        }

        @Override
        protected void extractContents(
                GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int x = getX();
            int y = getY();
            boolean highlighted = active && isHoveredOrFocused();
            drawControlFrame(g, x, y, getWidth(), getHeight(),
                    active, highlighted, isFocused());
            int color = !active ? TEXT_MUTED : highlighted ? ACCENT : TEXT;
            drawDirectionGlyph(g, direction,
                    x + getWidth() / 2, y + getHeight() / 2, color);
        }
    }

    public static final class StyledCheckbox extends Checkbox {
        private static final InputWithModifiers NO_MODIFIERS = new InputWithModifiers() {
            @Override
            public int input() {
                return 0;
            }

            @Override
            public int modifiers() {
                return 0;
            }
        };

        private StyledCheckbox(int x, int y, int size, Component label, boolean selected,
                               Consumer<Boolean> onValueChange) {
            super(x, y, size, label, Minecraft.getInstance().font, selected,
                    (checkbox, value) -> onValueChange.accept(value));
            width = size;
            height = size;
        }

        /** Sets the box as if the user had toggled it, so its change callback runs too. */
        public void setSelected(boolean value) {
            if (selected() != value) onPress(NO_MODIFIERS);
        }

        @Override
        public void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int x = getX();
            int y = getY();
            boolean highlighted = active && isHoveredOrFocused();
            drawControlFrame(g, x, y, getWidth(), getHeight(), active, highlighted, isFocused());
            if (!selected()) return;

            Icons.drawCentered(g, Icons.Icon.CHECK, x, y, getWidth(), getHeight(),
                    active ? ACCENT : TEXT_MUTED);
        }
    }

    static void drawControlFrame(GuiGraphicsExtractor g, int x, int y, int width, int height,
                                 boolean active, boolean highlighted, boolean focused) {
        int x2 = x + width;
        int y2 = y + height;
        int border = active && focused ? ACCENT
                : highlighted ? BORDER_STRONG : CONTROL_BORDER;
        int fill = !active ? CONTROL_DISABLED : highlighted ? CONTROL_HOVER : CONTROL_IDLE;

        g.fill(x, y, x2, y2, border);
        g.fill(x + 1, y + 1, x2 - 1, y2 - 1, fill);
        g.fill(x + 1, y + 1, x2 - 1, y + 2, CONTROL_HIGHLIGHT);
        if (highlighted) {
            g.fill(x + 1, y2 - 2, x2 - 1, y2 - 1, ACCENT);
        }
    }

    public static void drawMiniCheck(GuiGraphicsExtractor g, int x, int y, boolean on, boolean available) {
        int border = !available ? TEXT_MUTED & 0x80FFFFFF : on ? ACCENT : TEXT_MUTED;
        g.fill(x, y, x + MINI_CHECK, y + MINI_CHECK, border);
        g.fill(x + 1, y + 1, x + MINI_CHECK - 1, y + MINI_CHECK - 1, 0xFF0C0E11);
        if (!available) {
            g.fill(x + 2, y + 4, x + MINI_CHECK - 2, y + 5, TEXT_MUTED);
        } else if (on) {
            g.fill(x + 2, y + 2, x + MINI_CHECK - 2, y + MINI_CHECK - 2, ACCENT);
        }
    }

    public static int opticalTextY(int controlY, int controlHeight) {
        return controlY + (controlHeight - StyledButton.VISIBLE_GLYPH_HEIGHT) / 2;
    }

    static int opticalInfoButtonY(int titleY) {
        return titleY - 2;
    }

    public static StyledButton styledButton(int x, int y, int width, int height,
                                            Component message, Button.OnPress onPress,
                                            Tooltip tooltip) {
        return styledButton(x, y, width, height, message, onPress, tooltip, null);
    }

    public static StyledButton styledButton(int x, int y, int width, int height,
                                            Component message, Button.OnPress onPress,
                                            Tooltip tooltip, Icons.Icon icon) {
        StyledButton button = new StyledButton(x, y, width, height, message, onPress).icon(icon);
        if (tooltip != null) button.setTooltip(tooltip);
        return button;
    }

    /**
     * An arrow-only button. {@code narration} is read by the narrator and shown as the tooltip,
     * since the arrow alone does not say what moves.
     */
    public static DirectionButton directionButton(int x, int y, int width, int height, Direction direction,
                                                  Component narration, Button.OnPress onPress) {
        DirectionButton button = new DirectionButton(x, y, width, height, narration, direction, onPress);
        button.setTooltip(Tooltip.create(narration));
        return button;
    }

    public static int iconButtonWidth(Font font, Component label, Icons.Icon icon) {
        int text = font.width(label);
        if (icon == null) return text + 16;
        return Icons.SIZE + (text > 0 ? StyledButton.ICON_GAP + text : 0) + 16;
    }

    public static void drawDirectionGlyph(
            GuiGraphicsExtractor g, Direction direction,
            int centerX, int centerY, int color) {
        for (int step = 0; step < 5; step++) {
            int span = step * 2 + 1;
            switch (direction) {
                case UP -> g.fill(centerX - step, centerY - 2 + step,
                        centerX - step + span, centerY - 1 + step, color);
                case DOWN -> g.fill(centerX - step, centerY + 2 - step,
                        centerX - step + span, centerY + 3 - step, color);
                case LEFT -> g.fill(centerX - 2 + step, centerY - step,
                        centerX - 1 + step, centerY - step + span, color);
                case RIGHT -> g.fill(centerX + 2 - step, centerY - step,
                        centerX + 3 - step, centerY - step + span, color);
            }
        }
    }

    public static StyledCheckbox styledCheckbox(int x, int y, int size, Component label,
                                                boolean selected, Consumer<Boolean> onValueChange,
                                                Tooltip tooltip) {
        StyledCheckbox checkbox = new StyledCheckbox(x, y, size, label, selected, onValueChange);
        if (tooltip != null) checkbox.setTooltip(tooltip);
        return checkbox;
    }

    /**
     * One footer action. A spec with a {@code direction} becomes an arrow-only button whose label is
     * its narration and tooltip.
     */
    public record ButtonSpec(String label, int width, Runnable onClick, Tooltip tooltip, Icons.Icon icon,
                             Direction direction) {
        public ButtonSpec(String label, int width, Runnable onClick, Tooltip tooltip, Icons.Icon icon) {
            this(label, width, onClick, tooltip, icon, null);
        }
        public ButtonSpec(String label, int width, Runnable onClick, Tooltip tooltip) {
            this(label, width, onClick, tooltip, null, null);
        }
        public ButtonSpec(String label, Runnable onClick) {
            this(label, -1, onClick, null, null, null);
        }
        public ButtonSpec(String label, int width, Runnable onClick) {
            this(label, width, onClick, null, null, null);
        }
        public static ButtonSpec arrow(Direction direction, String narration, int width, Runnable onClick) {
            return new ButtonSpec(narration, width, onClick, null, null, direction);
        }
        public ButtonSpec withIcon(Icons.Icon icon) {
            return new ButtonSpec(label, width, onClick, tooltip, icon, direction);
        }
    }

    record FooterPlacement(ButtonSpec spec, int x, int y, int width) {
    }

    public static void layoutFooter(int screenW, int footerY,
                                    List<ButtonSpec> left, ButtonSpec right,
                                    Consumer<Button> sink,
                                    Font font) {
        layoutFooter(screenW, footerY, left, right, sink, font, PAD_OUTER, GAP_SECTION);
    }

    public static int footerHeight(int screenW, List<ButtonSpec> left, ButtonSpec right,
                                   Font font) {
        return footerHeight(screenW, left, right, font, PAD_OUTER, GAP_SECTION);
    }

    public static int footerHeight(int screenW, List<ButtonSpec> left, ButtonSpec right,
                                   Font font,
                                   int startX, int rightInset) {
        left = fittedSpecs(screenW, left, right, font, startX, rightInset);
        return FooterLayout.height(FooterLayout.needsWrap(screenW, widths(left, font),
                right == null ? -1 : measureWidth(right, font), startX, rightInset));
    }

    public static void layoutFooter(int screenW, int footerY,
                                    List<ButtonSpec> left, ButtonSpec right,
                                    Consumer<Button> sink,
                                    Font font,
                                    int startX, int rightInset) {
        for (FooterPlacement placement : footerPlacements(
                screenW, footerY, left, right, font, startX, rightInset)) {
            sink.accept(buildButton(placement.spec(), placement.x(), placement.y(), placement.width()));
        }
    }

    static List<FooterPlacement> footerPlacements(int screenW, int footerY,
                                                  List<ButtonSpec> left, ButtonSpec right,
                                                  Font font,
                                                  int startX, int rightInset) {
        List<ButtonSpec> fitted = fittedSpecs(screenW, left, right, font, startX, rightInset);
        int rightW = right == null ? -1 : measureWidth(right, font);
        List<FooterLayout.Slot> slots = FooterLayout.place(
                screenW, footerY, widths(fitted, font), rightW, startX, rightInset);
        List<FooterPlacement> placements = new ArrayList<>(slots.size());
        for (FooterLayout.Slot slot : slots) {
            ButtonSpec spec = slot.index() == FooterLayout.RIGHT ? right : fitted.get(slot.index());
            placements.add(new FooterPlacement(spec, slot.x(), slot.y(), slot.width()));
        }
        return placements;
    }

    /** Drops icons first, then shrinks auto-width buttons, until the footer fits on one row. */
    static List<ButtonSpec> fittedSpecs(int screenW, List<ButtonSpec> left, ButtonSpec right,
                                        Font font,
                                        int startX, int rightInset) {
        int rightW = right == null ? -1 : measureWidth(right, font);
        if (!FooterLayout.needsWrap(screenW, widths(left, font), rightW, startX, rightInset)) return left;
        List<ButtonSpec> plain = left.stream()
                .map(spec -> spec.icon() == null ? spec : spec.withIcon(null)).toList();
        if (!FooterLayout.needsWrap(screenW, widths(plain, font), rightW, startX, rightInset)) return plain;
        return plain.stream().map(spec -> spec.width() > 0 ? spec : new ButtonSpec(spec.label(),
                Math.max(TIGHT_BUTTON_MIN_W, font.width(spec.label()) + 16),
                spec.onClick(), spec.tooltip(), null, spec.direction())).toList();
    }

    private static int[] widths(List<ButtonSpec> specs, Font font) {
        int[] widths = new int[specs.size()];
        for (int i = 0; i < widths.length; i++) widths[i] = measureWidth(specs.get(i), font);
        return widths;
    }

    private static int measureWidth(ButtonSpec spec, Font font) {
        if (spec.width() > 0) return spec.width();
        int icon = spec.icon() == null ? 0 : Icons.SIZE + (spec.label().isEmpty() ? 0 : StyledButton.ICON_GAP);
        return Math.max(MIN_FOOTER_BUTTON_W, font.width(spec.label()) + icon + 16);
    }

    private static Button buildButton(ButtonSpec spec, int x, int y, int w) {
        Button.OnPress press = b -> spec.onClick().run();
        if (spec.direction() != null) {
            return directionButton(x, y, w, BTN_H, spec.direction(), Component.literal(spec.label()), press);
        }
        return styledButton(x, y, w, BTN_H, Component.literal(spec.label()), press, spec.tooltip(), spec.icon());
    }
}
