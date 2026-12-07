package com.babbur.waypointer.screen;

import com.babbur.waypointer.debug.DebugReportExport;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;

/**
 * Asks which report categories may leave the PC before the debug report is copied. Each category is one
 * row: a checkbox, its name and what it contains; clicking anywhere on the row toggles it.
 */
public final class DebugReportConsentScreen extends CheckboxListDialog {
    private static final int PANEL_MAX_W = 460;
    private static final int HEADER_H = 43;
    private static final int ENTRY_MIN_H = 19;
    private static final int ENTRY_MAX_H = 31;
    /** Below this row height only the category name fits. */
    private static final int DESCRIPTION_MIN_ENTRY_H = 23;

    /** One category row; the strings are measured for the current width. */
    private record Entry(Component label, String description) {}

    private final Consumer<DebugReportExport.Options> onConfirm;
    private final Set<DebugReportExport.Category> included =
            EnumSet.copyOf(DebugReportExport.Category.userControlledValues());
    private final List<Entry> entries = new ArrayList<>();
    private String intro = "";

    public DebugReportConsentScreen(Screen parent, Consumer<DebugReportExport.Options> onConfirm) {
        super(Component.translatable("waypointer.screen.debug_consent.title"), parent);
        this.onConfirm = onConfirm;
    }

    @Override
    protected void init() {
        entries.clear();
        List<DebugReportExport.Category> categories = DebugReportExport.Category.userControlledValues();
        layoutPanel(categories.size(), PANEL_MAX_W, HEADER_H, GAP_SECTION + GAP, ENTRY_MIN_H, ENTRY_MAX_H);
        intro = TextFit.ellipsize(font, Component.translatable("waypointer.screen.debug_consent.intro").getString(),
                panelW - GAP_SECTION * 2);

        int descriptionWidth = panelX + panelW - GAP_SECTION - textX();
        for (int i = 0; i < categories.size(); i++) {
            DebugReportExport.Category category = categories.get(i);
            int rowY = rowY(i);
            Component label = Component.translatable(category.translationKey("label"));
            Component description = Component.translatable(category.translationKey("description"));
            addRowCheckbox(styledCheckbox(panelX + GAP_SECTION,
                    rowY + Math.max(0, (entryH - CHECKBOX_SIZE) / 2), CHECKBOX_SIZE, label,
                    included.contains(category), selected -> setIncluded(category, selected),
                    Tooltip.create(description)));
            entries.add(new Entry(label, entryH >= DESCRIPTION_MIN_ENTRY_H
                    ? TextFit.ellipsize(font, description.getString(), descriptionWidth) : null));
        }

        int buttonY = panelY + panelH - BTN_H - GAP;
        Component confirmLabel = Component.translatable("waypointer.screen.debug_consent.confirm");
        Component cancelLabel = Component.translatable("gui.cancel");
        int confirmW = Math.max(112, font.width(confirmLabel) + 18);
        int cancelW = Math.max(70, font.width(cancelLabel) + 18);
        int buttonX = panelX + panelW - GAP_SECTION - confirmW - GAP - cancelW;
        addRenderableWidget(styledButton(buttonX, buttonY, confirmW, BTN_H, confirmLabel, ignored -> confirm(), null));
        addRenderableWidget(styledButton(buttonX + confirmW + GAP, buttonY, cancelW, BTN_H,
                cancelLabel, ignored -> onClose(), null));
    }

    private void setIncluded(DebugReportExport.Category category, boolean selected) {
        if (selected) included.add(category);
        else included.remove(category);
    }

    private void confirm() {
        if (onConfirm != null) onConfirm.accept(new DebugReportExport.Options(included));
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        int titleY = drawFrame(g);
        g.text(font, intro, panelX + GAP_SECTION, titleY + font.lineHeight + GAP, TEXT_DIM, false);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            g.text(font, entry.label(), textX(), rowY(i) + 2, TEXT, false);
            if (entry.description() != null) {
                g.text(font, entry.description(), textX(), rowY(i) + 13, TEXT_MUTED, false);
            }
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
    }
}
