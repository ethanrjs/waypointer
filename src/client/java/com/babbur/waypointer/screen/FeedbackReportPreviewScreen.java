package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

final class FeedbackReportPreviewScreen extends Screen {
    private static final int LINE_H = Theme.LINE_H_LOOSE;
    private static final int MARGIN = 16;
    private static final int TEXT_TOP = 30;
    /** Space above and below the text: title plus the footer button. */
    private static final int CHROME_H = 64;
    private static final int LINES_PER_NOTCH = 3;
    private static final int LINES_PER_PAGE_KEY = 15;

    private final Screen parent;
    private final String report;
    private final ScrollState scroll = new ScrollState();
    private List<FormattedCharSequence> lines = List.of();

    FeedbackReportPreviewScreen(Screen parent, String report) {
        super(FeedbackScreen.tr("debug.preview.title"));
        this.parent = parent;
        this.report = report;
    }

    @Override protected void init() {
        lines = font.split(Component.literal(report), Math.max(100, width - MARGIN * 2));
        scroll.setBounds(height - CHROME_H, lines.size() * LINE_H);
        addRenderableWidget(styledButton(width / 2 - 65, height - 28, 130, BTN_H,
                FeedbackScreen.tr("debug.preview.back"), b -> onClose(), null));
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll.scroll(vertical, LINES_PER_NOTCH * LINE_H);
        return true;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputCompat.MOUSE_BUTTON_LEFT && scroll.pressBar(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return scroll.dragBar(event.y()) || super.mouseDragged(event, dragX, dragY);
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        return scroll.releaseBar() || super.mouseReleased(event);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputCompat.KEY_PAGE_DOWN || event.key() == InputCompat.KEY_PAGE_UP) {
            int page = LINES_PER_PAGE_KEY * LINE_H;
            scroll.setOffset(scroll.offset() + (event.key() == InputCompat.KEY_PAGE_DOWN ? page : -page));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float partial) {
        g.fill(0, 0, width, height, Surfaces.translucent(SURFACE));
        g.text(font, getTitle(), MARGIN, 10, TEXT, false);
        g.enableScissor(MARGIN, TEXT_TOP, width - MARGIN, height - 34);
        int first = scroll.offset() / LINE_H;
        int last = Math.min(lines.size(), first + Math.max(0, height - CHROME_H) / LINE_H + 2);
        for (int i = first; i < last; i++) {
            g.text(font, lines.get(i), MARGIN, TEXT_TOP + i * LINE_H - scroll.offset(), TEXT_DIM, false);
        }
        g.disableScissor();
        scroll.drawBar(g, width - MARGIN / 2, TEXT_TOP, height - 34 - TEXT_TOP, false);
        super.extractRenderState(g, x, y, partial);
    }

    @Override public void onClose() { MinecraftCompat.setScreen(minecraft, parent); }
    @Override public boolean isPauseScreen() { return false; }
}
