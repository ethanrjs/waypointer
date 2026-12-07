package com.babbur.waypointer.screen;

import com.babbur.waypointer.update.WaypointerUpdates;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/**
 * The settings screen's "Update available" page: the new version, install and cancel buttons and
 * the release notes. It keeps the updater's state and the page's widgets; the settings screen
 * places it, scrolls its notes and asks it to redraw.
 */
final class SettingsUpdatePage {

    static final int GOLD = 0xFFF2C14E;

    /** How often the page re-reads the updater's state, which touches the file system. */
    private static final int POLL_TICKS = 10;
    private static final int TITLE_Y = 12;
    private static final int BUTTONS_Y = 46;
    private static final int NOTES_Y = 82;
    private static final int NOTE_LINE_H = 11;
    private static final int NOTE_HEADING_GAP = 6;
    private static final int NOTE_BULLET_INDENT = 10;
    private static final int MIN_NOTE_W = 80;

    private final Screen screen;
    private final Font font;
    /** The updater state the page shows; null when there is no update to show. */
    private WaypointerUpdates.Snapshot update;
    private boolean installable;
    private int pollCountdown;
    private GuiTokens.StyledButton installButton;
    private GuiTokens.StyledButton cancelButton;
    private List<NoteLine> notes = List.of();
    private List<String> notesSource = List.of();
    private FormattedCharSequence failureLine;
    private int noteWidth;

    /** One wrapped changelog line, positioned relative to the top of the notes. */
    private record NoteLine(FormattedCharSequence text, int x, int y, int color, boolean bullet) {}

    SettingsUpdatePage(Screen screen, Font font) {
        this.screen = screen;
        this.font = font;
    }

    boolean available() {
        return update != null;
    }

    boolean built() {
        return installButton != null;
    }

    /** The page's widgets belong to the screen's body; this forgets them when the body is cleared. */
    void clearWidgets() {
        installButton = null;
        cancelButton = null;
    }

    /** Counts one tick down; true when the next {@link #poll} is due. */
    boolean pollDue() {
        return --pollCountdown <= 0;
    }

    /**
     * Re-reads the updater's state, which touches the file system, so it runs on a timer and after
     * install actions instead of every frame. Returns whether anything the page shows changed.
     */
    boolean poll(boolean enabled) {
        pollCountdown = POLL_TICKS;
        WaypointerUpdates.Snapshot next = enabled ? WaypointerUpdates.snapshot().orElse(null) : null;
        boolean nextInstallable = next != null && WaypointerUpdates.canInstall();
        if (Objects.equals(next, update) && nextInstallable == installable) return false;
        update = next;
        installable = nextInstallable;
        return true;
    }

    /** Whether the page must be rebuilt rather than just relabelled after a state change. */
    boolean needsRebuild() {
        return installButton == null || update == null || !update.changelog().equals(notesSource);
    }

    void startInstall() {
        WaypointerUpdates.startInstall();
    }

    void cancelInstall() {
        WaypointerUpdates.cancelInstall();
    }

    /**
     * Adds the page's buttons through {@code addWidget} and returns the height of the scrolling
     * content. {@code left}/{@code right} bound the page, {@code top} is the first row's y.
     */
    int build(int left, int right, int top, int minButtonWidth, int textPadding,
              Runnable onInstall, Runnable onCancel, Consumer<AbstractWidget> addWidget) {
        noteWidth = Math.max(MIN_NOTE_W, right - left);
        notesSource = update == null ? List.of() : update.changelog();
        notes = wrapNotes(notesSource, left, noteWidth);
        int y = top + BUTTONS_Y;
        int installW = Math.max(minButtonWidth, GuiTokens.iconButtonWidth(font,
                Component.translatable("waypointer.screen.settings.update.restart"), Icons.Icon.CHECK));
        installButton = GuiTokens.styledButton(left, y, installW, BTN_H,
                Component.translatable("waypointer.screen.settings.update.install"),
                b -> onInstall.run(), null, Icons.Icon.DOWNLOAD);
        addWidget.accept(installButton);
        Component modrinth = Component.translatable("waypointer.screen.settings.update.modrinth");
        int linkX = left + installW + GAP_TIGHT;
        int linkW = GuiTokens.iconButtonWidth(font, modrinth, Icons.Icon.GLOBE);
        addWidget.accept(GuiTokens.styledButton(linkX, y, linkW, BTN_H, modrinth,
                b -> ConfirmLinkScreen.confirmLinkNow(screen, WaypointerUpdates.releasePage()),
                null, Icons.Icon.GLOBE));
        Component cancel = Component.translatable("waypointer.screen.settings.update.cancel");
        cancelButton = GuiTokens.styledButton(linkX + linkW + GAP_TIGHT, y,
                font.width(cancel) + textPadding, BTN_H, cancel, b -> onCancel.run(), null);
        addWidget.accept(cancelButton);
        refreshButtons();
        return NOTES_Y + (notes.isEmpty() ? 0 : notes.getLast().y() + NOTE_LINE_H);
    }

    void refreshButtons() {
        if (installButton == null || update == null) return;
        WaypointerUpdates.Phase phase = update.phase();
        installButton.setMessage(switch (phase) {
            case DOWNLOADING -> Component.translatable("waypointer.screen.settings.update.downloading",
                    Math.round(update.progress() * 100));
            case STAGED -> Component.translatable("waypointer.screen.settings.update.restart");
            case FAILED -> Component.translatable("waypointer.screen.settings.update.retry");
            default -> Component.translatable("waypointer.screen.settings.update.install");
        });
        installButton.icon(phase == WaypointerUpdates.Phase.STAGED ? Icons.Icon.CHECK : Icons.Icon.DOWNLOAD);
        installButton.active = installable;
        installButton.setTooltip(phase == WaypointerUpdates.Phase.UNAVAILABLE
                ? Tooltip.create(Component.translatable("waypointer.screen.settings.update.unavailable"))
                : null);
        cancelButton.visible = phase == WaypointerUpdates.Phase.STAGED
                || phase == WaypointerUpdates.Phase.DOWNLOADING;
        failureLine = phase == WaypointerUpdates.Phase.FAILED && update.failure() != null
                ? font.split(Component.literal(update.failure()), noteWidth).stream().findFirst().orElse(null)
                : null;
    }

    /** Draws the fixed title and the notes, which scroll by {@code scrollOffset} above {@code bottom}. */
    void render(GuiGraphicsExtractor g, int left, int top, int bottom, int scrollOffset) {
        if (update == null) return;
        int y = top + TITLE_Y;
        Icons.draw(g, Icons.Icon.STAR, left, y - 2, GOLD);
        g.text(font, Component.translatable("waypointer.screen.settings.update.title", update.latestVersion()),
                left + Icons.SIZE + GAP_TIGHT, y, GOLD, false);
        g.text(font, Component.translatable("waypointer.screen.settings.update.installed",
                update.installedVersion()), left, y + 16, TEXT_MUTED, false);
        if (failureLine != null) {
            g.text(font, failureLine, left, top + BUTTONS_Y + BTN_H + 6, DANGER, false);
        }
        int notesTop = top + NOTES_Y;
        int origin = notesTop - scrollOffset;
        for (NoteLine line : notes) {
            int lineY = origin + line.y();
            if (lineY < notesTop) continue;
            if (lineY >= bottom) break;
            if (line.bullet()) g.text(font, "•", left + 2, lineY, TEXT_MUTED, false);
            g.text(font, line.text(), line.x(), lineY, line.color(), false);
        }
    }

    private List<NoteLine> wrapNotes(List<String> changelog, int x, int width) {
        List<NoteLine> out = new ArrayList<>();
        int lineY = 0;
        for (String note : changelog) {
            boolean heading = note.startsWith("#");
            boolean bullet = note.startsWith("- ");
            String text = heading ? note.substring(1) : bullet ? note.substring(2) : note;
            if (heading && lineY > 0) lineY += NOTE_HEADING_GAP;
            int indent = bullet ? NOTE_BULLET_INDENT : 0;
            boolean first = true;
            for (FormattedCharSequence line : font.split(Component.literal(text), width - indent)) {
                out.add(new NoteLine(line, x + indent, lineY, heading ? TEXT : TEXT_DIM, bullet && first));
                first = false;
                lineY += NOTE_LINE_H;
            }
            if (heading) lineY += 2;
        }
        return out;
    }
}
