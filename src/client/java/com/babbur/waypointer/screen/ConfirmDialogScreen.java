package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.function.Consumer;

/**
 * The one confirmation dialog for destructive actions. Focus starts on Cancel, so Enter on a
 * freshly opened dialog never confirms; Esc and Cancel answer no. It lives in the screen package
 * because {@link WaypointerGuiScreens#owns} recognises Waypointer screens by package.
 */
public final class ConfirmDialogScreen extends Screen {

    private static final int PANEL_W = 300;
    private static final int MIN_PANEL_W = 180;
    private static final int MAX_LINES = 6;

    private final Component message;
    private final Component confirmLabel;
    private final Icons.Icon confirmIcon;
    private final boolean destructive;
    private final Consumer<Boolean> answer;
    private boolean answered;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int contentX;
    private int contentW;
    private List<FormattedCharSequence> lines = List.of();

    private ConfirmDialogScreen(Component title, Component message, Component confirmLabel,
                                Icons.Icon confirmIcon, boolean destructive, Consumer<Boolean> answer) {
        super(title);
        this.message = message;
        this.confirmLabel = confirmLabel;
        this.confirmIcon = confirmIcon;
        this.destructive = destructive;
        this.answer = answer;
    }

    /** Asks before a destructive action; runs {@code onConfirm} after returning to {@code from}. */
    public static void askDestructive(Screen from, Component title, Component message,
                                      Component confirmLabel, Runnable onConfirm) {
        ask(from, title, message, confirmLabel, Icons.Icon.TRASH, true, onConfirm);
    }

    public static void ask(Screen from, Component title, Component message, Component confirmLabel,
                           Icons.Icon icon, boolean destructive, Runnable onConfirm) {
        askEither(from, title, message, confirmLabel, icon, destructive, confirmed -> {
            if (confirmed) onConfirm.run();
        });
    }

    /** Asks, returns to {@code from}, then reports the answer, yes or no. */
    public static void askEither(Screen from, Component title, Component message, Component confirmLabel,
                                 Icons.Icon icon, boolean destructive, Consumer<Boolean> answer) {
        Minecraft client = Minecraft.getInstance();
        MinecraftCompat.setScreen(client, new ConfirmDialogScreen(title, message, confirmLabel, icon,
                destructive, confirmed -> {
                    MinecraftCompat.setScreen(client, from);
                    answer.accept(confirmed);
                }));
    }

    @Override
    protected void init() {
        panelW = Math.min(PANEL_W, Math.max(MIN_PANEL_W, width - Theme.GAP * 2));
        contentW = panelW - Theme.PAD_OUTER * 2;
        List<FormattedCharSequence> split = font.split(message, contentW);
        lines = split.subList(0, Math.min(MAX_LINES, split.size()));
        panelH = Theme.PAD_OUTER * 2 + Theme.LINE_H + Theme.GAP_SECTION
                + lines.size() * Theme.LINE_H + Theme.GAP_SECTION + Theme.BTN_H;
        panelX = (width - panelW) / 2;
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + Theme.PAD_OUTER;
        int footerY = panelY + panelH - Theme.PAD_OUTER - Theme.BTN_H;
        int buttonW = (contentW - Theme.GAP) / 2;
        Button cancel = GuiTokens.styledButton(contentX, footerY, buttonW, Theme.BTN_H,
                Component.translatable("gui.cancel"), button -> respond(false), null, Icons.Icon.ARROW_LEFT);
        addRenderableWidget(cancel);
        Button confirm = destructive
                ? GuiTokens.dangerButton(contentX + contentW - buttonW, footerY, buttonW, Theme.BTN_H,
                        confirmLabel, button -> respond(true))
                : GuiTokens.styledButton(contentX + contentW - buttonW, footerY, buttonW, Theme.BTN_H,
                        GuiTokens.colored(confirmLabel, Theme.ACCENT), button -> respond(true), null, confirmIcon);
        addRenderableWidget(confirm);
        setInitialFocus(cancel);
    }

    private void respond(boolean confirmed) {
        if (answered) return;
        answered = true;
        answer.accept(confirmed);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        g.fill(panelX, panelY, panelX + panelW, panelY + 2, destructive ? Theme.DANGER : Theme.ACCENT);
        int y = panelY + Theme.PAD_OUTER;
        g.text(font, TextFit.ellipsize(font, getTitle().getString(), contentW), contentX, y, Theme.TEXT, false);
        y += Theme.LINE_H + Theme.GAP_SECTION;
        for (int i = 0; i < lines.size(); i++) {
            g.text(font, lines.get(i), contentX, y + i * Theme.LINE_H, Theme.TEXT_DIM, false);
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    @Override
    public void onClose() {
        respond(false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
