package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.MinecraftCompat;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.function.Consumer;

import static com.babbur.waypointer.screen.GuiTokens.ACCENT;
import static com.babbur.waypointer.screen.GuiTokens.BORDER;
import static com.babbur.waypointer.screen.GuiTokens.BTN_H;
import static com.babbur.waypointer.screen.GuiTokens.DANGER;
import static com.babbur.waypointer.screen.GuiTokens.GAP;
import static com.babbur.waypointer.screen.GuiTokens.GAP_SECTION;
import static com.babbur.waypointer.screen.GuiTokens.PAD_OUTER;
import static com.babbur.waypointer.screen.GuiTokens.SURFACE;
import static com.babbur.waypointer.screen.GuiTokens.TEXT;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_DIM;

/** A yes/no question in the catalog screens' own panel style; Esc and Cancel answer no. */
final class CatalogConfirmScreen extends Screen {
    private static final int PANEL_W = 300;
    private static final int LINE_H = 10;
    private static final int MAX_LINES = 6;

    private final Screen background;
    private final Component message;
    private final Component confirmLabel;
    private final Icons.Icon confirmIcon;
    private final boolean destructive;
    private final Consumer<Boolean> answer;
    private int panelX, panelY, panelW, panelH, contentX, contentW;

    CatalogConfirmScreen(Screen background, Component title, Component message, Component confirmLabel,
                         Icons.Icon confirmIcon, boolean destructive, Consumer<Boolean> answer) {
        super(title);
        this.background = background;
        this.message = message;
        this.confirmLabel = confirmLabel;
        this.confirmIcon = confirmIcon;
        this.destructive = destructive;
        this.answer = answer;
    }

    @Override
    protected void init() {
        panelW = Math.min(PANEL_W, Math.max(180, width - GAP * 2));
        contentW = panelW - PAD_OUTER * 2;
        int lines = Math.min(MAX_LINES, font.split(message, contentW).size());
        panelH = PAD_OUTER * 2 + LINE_H + GAP_SECTION + lines * LINE_H + GAP_SECTION + BTN_H;
        panelX = (width - panelW) / 2;
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + PAD_OUTER;
        int footerY = panelY + panelH - PAD_OUTER - BTN_H;
        int buttonW = (contentW - GAP) / 2;
        var cancel = GuiTokens.styledButton(contentX, footerY, buttonW, BTN_H,
                Component.translatable("gui.cancel"), button -> answer.accept(false), null,
                Icons.Icon.ARROW_LEFT);
        addRenderableWidget(cancel);
        var confirm = destructive
                ? GuiTokens.dangerButton(contentX + contentW - buttonW, footerY, buttonW, BTN_H,
                        confirmLabel, button -> answer.accept(true))
                : GuiTokens.styledButton(contentX + contentW - buttonW, footerY, buttonW, BTN_H,
                        GuiTokens.colored(confirmLabel, ACCENT), button -> answer.accept(true), null, confirmIcon);
        addRenderableWidget(confirm);
        setInitialFocus(cancel);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0x80000000);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, GuiTokens.OVERLAY);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, SURFACE);
        GuiTokens.drawOutline(graphics, panelX, panelY, panelX + panelW, panelY + panelH, BORDER);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + 2, destructive ? DANGER : ACCENT);
        int y = panelY + PAD_OUTER;
        graphics.text(font, GuiTokens.ellipsize(font, getTitle().getString(), contentW), contentX, y, TEXT, false);
        y += LINE_H + GAP_SECTION;
        List<FormattedCharSequence> lines = font.split(message, contentW);
        for (int i = 0; i < Math.min(MAX_LINES, lines.size()); i++) {
            graphics.text(font, lines.get(i), contentX, y + i * LINE_H, TEXT_DIM, false);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partial);
    }

    @Override
    public void onClose() {
        answer.accept(false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    static void ask(Screen from, Component title, Component message, Component confirmLabel,
                    Icons.Icon icon, boolean destructive, Runnable onConfirm) {
        var client = net.minecraft.client.Minecraft.getInstance();
        MinecraftCompat.setScreen(client, new CatalogConfirmScreen(from, title, message, confirmLabel, icon,
                destructive, confirmed -> {
                    MinecraftCompat.setScreen(client, from);
                    if (confirmed) onConfirm.run();
                }));
    }
}
