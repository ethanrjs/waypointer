package com.babbur.waypointer.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import com.babbur.waypointer.screen.ui.Theme;

/** The undo or redo arrow beside an editor's name field. */
final class HistoryButton extends AbstractButton {
    static final int WIDTH = 22;
    static final int HEIGHT = Theme.BTN_H;

    private final boolean redo;
    private final Runnable action;

    HistoryButton(int x, int y, boolean redo, Runnable action) {
        super(x, y, WIDTH, HEIGHT, Component.translatable(redo ? "waypointer.edit.redo" : "waypointer.edit.undo"));
        this.redo = redo;
        this.action = action;
        setTooltip(Tooltip.create(getMessage()));
    }

    @Override public void onPress(InputWithModifiers input) { action.run(); }

    @Override protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        boolean highlighted = active && isHoveredOrFocused();
        int color = !active ? Theme.TEXT_MUTED : highlighted ? Theme.ACCENT : Theme.TEXT;
        g.fill(getX(), getY(), getX() + width, getY() + height,
                highlighted ? Theme.HOVER : Theme.SURFACE_SUBTLE);
        Icons.drawCentered(g, redo ? Icons.Icon.REDO : Icons.Icon.UNDO,
                getX(), getY(), width, height, color);
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
