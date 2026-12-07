package com.babbur.waypointer.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.function.BooleanSupplier;
import com.babbur.waypointer.screen.ui.TextFit;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/** A large selectable option: icon, name and a short description, square-edged like the mod's controls. */
final class PublishChoiceTile extends AbstractButton {
    private static final int FILL = 0xE0181D22;
    private static final int FILL_HOVER = 0xF026343A;
    private static final int BORDER_IDLE = 0x5AFFFFFF;
    private static final int BORDER_HOVER = 0xB0FFFFFF;
    private static final int SELECTED_FILL = 0x264FB3C4;

    private final Icons.Icon icon;
    private final Component name;
    private final Component description;
    private final BooleanSupplier selected;
    private final Runnable onPress;
    private List<FormattedCharSequence> descriptionLines = List.of();
    private int descriptionWidth = -1;

    PublishChoiceTile(int x, int y, int width, int height, Icons.Icon icon, Component name,
                      Component description, BooleanSupplier selected, Runnable onPress) {
        super(x, y, width, height, name);
        this.icon = icon;
        this.name = name;
        this.description = description;
        this.selected = selected;
        this.onPress = onPress;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        onPress.run();
    }

    boolean selected() {
        return selected.getAsBoolean();
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        int x1 = getX();
        int y1 = getY();
        int x2 = x1 + getWidth();
        int y2 = y1 + getHeight();
        boolean chosen = selected();
        boolean highlighted = active && isHoveredOrFocused();
        int border = chosen ? ACCENT : highlighted ? BORDER_HOVER : BORDER_IDLE;
        graphics.fill(x1, y1, x2, y2, border);
        graphics.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, highlighted ? FILL_HOVER : FILL);
        if (chosen) {
            graphics.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, SELECTED_FILL);
            graphics.fill(x1 + 1, y1 + 1, x2 - 1, y1 + 2, ACCENT);
            graphics.fill(x1 + 1, y2 - 2, x2 - 1, y2 - 1, ACCENT);
            graphics.fill(x1 + 1, y1 + 2, x1 + 2, y2 - 2, ACCENT);
            graphics.fill(x2 - 2, y1 + 2, x2 - 1, y2 - 2, ACCENT);
            Icons.draw(graphics, Icons.Icon.CHECK, x2 - Icons.SIZE - GAP_TIGHT, y1 + GAP_TIGHT, ACCENT);
        }

        Font font = Minecraft.getInstance().font;
        int iconColor = !active ? TEXT_MUTED : chosen ? ACCENT : TEXT_DIM;
        if (getHeight() < Icons.SIZE + GAP + 9 + GAP) {
            // Too short to stack: icon and name side by side, the description left to narration.
            String name = TextFit.ellipsize(font, this.name.getString(),
                    Math.max(10, getWidth() - GAP * 2 - Icons.SIZE - GAP_TIGHT - (chosen ? Icons.SIZE : 0)));
            int rowW = Icons.SIZE + GAP_TIGHT + font.width(name);
            int rowX = x1 + (getWidth() - rowW) / 2;
            Icons.draw(graphics, icon, rowX, y1 + (getHeight() - Icons.SIZE) / 2, iconColor);
            graphics.text(font, name, rowX + Icons.SIZE + GAP_TIGHT, y1 + (getHeight() - 8) / 2,
                    chosen ? ACCENT : TEXT, false);
            return;
        }
        int textW = Math.max(10, getWidth() - GAP * 2);
        if (textW != descriptionWidth) {
            descriptionLines = font.split(description, textW);
            descriptionWidth = textW;
        }
        List<FormattedCharSequence> lines = descriptionLines;
        int iconScale = getHeight() >= 84 ? 2 : 1;
        int iconSize = Icons.SIZE * iconScale;
        int lineCount = Math.min(lines.size(), Math.max(0, (getHeight() - iconSize - 30) / 10));
        int contentH = iconSize + GAP + 9 + (lineCount > 0 ? GAP_TIGHT + lineCount * 10 : 0);
        int y = y1 + Math.max(GAP_TIGHT, (getHeight() - contentH) / 2);
        Icons.drawScaled(graphics, icon, x1 + (getWidth() - iconSize) / 2, y, iconScale, iconColor);
        y += iconSize + GAP;
        String title = TextFit.ellipsize(font, name.getString(), textW);
        graphics.text(font, title, x1 + (getWidth() - font.width(title)) / 2, y,
                chosen ? ACCENT : TEXT, false);
        y += 9 + GAP_TIGHT;
        for (int i = 0; i < lineCount; i++) {
            FormattedCharSequence line = lines.get(i);
            graphics.text(font, line, x1 + (getWidth() - font.width(line)) / 2, y + i * 10,
                    TEXT_DIM, false);
        }
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        MutableComponent message = Component.empty().append(name).append(". ").append(description);
        return selected()
                ? Component.translatable("waypointer.screen.route_publish.visibility.selected", message)
                : message;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
