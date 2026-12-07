package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.screen.ui.Surfaces;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;

/**
 * A small dialog listing one checkbox per row under a title, with buttons at the bottom. Rows are
 * striped, and a click anywhere on a row toggles its checkbox.
 */
abstract class CheckboxListDialog extends Screen {
    static final int CHECKBOX_SIZE = 16;
    private static final int PANEL_MIN_W = 260;
    private static final int PANEL_MARGIN = 8;

    private final Screen parent;
    private final List<GuiTokens.StyledCheckbox> rowCheckboxes = new ArrayList<>();
    protected int panelX;
    protected int panelY;
    protected int panelW;
    protected int panelH;
    protected int entriesTop;
    protected int entryH;

    protected CheckboxListDialog(Component title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    /**
     * Sizes and centres the panel for {@code rows} rows below a {@code headerH} header, with
     * {@code spacing} more around the rows and buttons, and spaces the rows between the two heights.
     */
    protected final void layoutPanel(int rows, int maxWidth, int headerH, int spacing, int entryMinH, int entryMaxH) {
        rowCheckboxes.clear();
        panelW = Math.min(maxWidth, Math.max(PANEL_MIN_W, width - PANEL_MARGIN * 2));
        panelH = Math.min(height - PANEL_MARGIN * 2, headerH + spacing + rows * entryMaxH + BTN_H);
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        entriesTop = panelY + headerH;
        int footerSpace = BTN_H + GAP + GAP_TIGHT;
        entryH = MathUtil.clampLowWins((panelH - headerH - footerSpace) / Math.max(1, rows), entryMinH, entryMaxH);
    }

    protected final int rowY(int row) {
        return entriesTop + row * entryH;
    }

    /** Where a row's label starts, right of its checkbox. */
    protected final int textX() {
        return panelX + GAP_SECTION + CHECKBOX_SIZE + GAP;
    }

    /** Adds the next row's checkbox; rows are numbered in the order they are added. */
    protected final void addRowCheckbox(GuiTokens.StyledCheckbox checkbox) {
        rowCheckboxes.add(checkbox);
        addRenderableWidget(checkbox);
    }

    protected final GuiTokens.StyledCheckbox rowCheckbox(int row) {
        return rowCheckboxes.get(row);
    }

    /** The scrim, panel, title and its accent rule, and the row stripes; returns the title's y. */
    protected final int drawFrame(GuiGraphicsExtractor g) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        int titleX = panelX + GAP_SECTION;
        int titleY = panelY + GAP;
        g.text(font, getTitle(), titleX, titleY, TEXT, false);
        g.fill(titleX, titleY + font.lineHeight + GAP_TIGHT,
                panelX + panelW - GAP_SECTION, titleY + font.lineHeight + GAP_TIGHT + 1, ACCENT);
        for (int i = 1; i < rowCheckboxes.size(); i += 2) {
            g.fill(panelX + GAP, rowY(i), panelX + panelW - GAP, rowY(i) + entryH, SURFACE_SUBTLE);
        }
        return titleY;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != InputCompat.MOUSE_BUTTON_LEFT
                || event.x() < panelX + GAP || event.x() >= panelX + panelW - GAP
                || event.y() < entriesTop || entryH <= 0) {
            return false;
        }
        int row = (int) ((event.y() - entriesTop) / entryH);
        if (row >= rowCheckboxes.size()) return false;
        GuiTokens.StyledCheckbox checkbox = rowCheckboxes.get(row);
        if (!checkbox.active) return false;
        checkbox.onPress(event);
        return true;
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
