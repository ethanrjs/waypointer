package com.babbur.waypointer.screen;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.codec.DecodeDebug;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.debug.DebugReport;
import com.babbur.waypointer.debug.DebugReportAnonymizer;
import com.babbur.waypointer.debug.DebugReportBuilder;
import com.babbur.waypointer.debug.DebugReportClipboard;
import com.babbur.waypointer.debug.DebugReportExport;
import com.babbur.waypointer.render.RenderDiagnostics;
import com.babbur.waypointer.util.HexColor;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.FooterLayout;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.babbur.waypointer.util.MathUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/**
 * Shows the troubleshooting report from {@link DebugReportBuilder}. The report is captured once when the
 * screen opens and again on Refresh, off the render path; resizing or returning from the consent screen
 * keeps the report, the scroll position and the selected section.
 */
public final class DebugInspectScreen extends Screen {

    /** One displayed line, with everything that does not depend on the frame already measured. */
    private sealed interface Line {
        record Header(String title, String subtitle) implements Line {}

        record Body(DebugReport.Row row, String shownKey, String shownValue) implements Line {}

        record Spacer() implements Line {}
    }

    /** A section's place in the list; {@code occurrence} tells repeated ids (codec groups) apart. */
    private record Anchor(String id, int occurrence, String label, int line) {}

    private static final int SCROLL_ROWS_PER_NOTCH = 3;
    private static final int DEBUG_SIDEBAR_W = 208;
    private static final int DEBUG_MAIN_MIN_W = 100;
    private static final int SIDEBAR_HEADER_H = 24;
    private static final long FEEDBACK_MS = 1500L;
    private static final int KEY_COL_W = 140;
    private static final int BIT_LABEL_OFFSET = 30;
    private static final int POOL_CONTENT_OFFSET = 30;

    private static final int ERROR_TONE = 0xFFCA7A7A;
    private static final int SUCCESS_TONE = 0xFF8BD49C;
    private static final int WARN_TONE = 0xFFE6C07B;
    private static final int NUMBER_TONE = 0xFF82AAFF;
    private static final int STRING_TONE = 0xFFC3E88D;
    private static final int HEX_TONE = 0xFFFFCB6B;
    private static final int KEYWORD_TONE = 0xFFC792EA;

    private final Screen parent;
    /** Null for a report without live Waypointer state. */
    private final ClientServices services;
    private final RequestGate requests = new RequestGate();
    /** The report's offset, in lines. */
    private final ScrollState mainScroll = new ScrollState();
    /** The section list's offset, in rows. */
    private final ScrollState sidebarScroll = new ScrollState();
    private final Runnable copyAction = this::openCopyConfirmation;

    private DebugReport report;
    private boolean loading;
    private boolean captureFailed;
    private boolean firstCaptureStarted;
    private final List<Line> lines = new ArrayList<>();
    private final List<Anchor> anchors = new ArrayList<>();
    private int selectedSection;

    private Button copyButton;
    private long copyFeedbackUntil;
    private String copyFeedbackKey = "waypointer.screen.debug.copied";
    private long rendererCaptureRequestedAt;
    private boolean awaitingFreshRendererCapture;

    private int sidebarX1;
    private int sidebarX2;
    private int sidebarContentTop;
    private int sidebarVisibleRows;
    private int mainX1;
    private int mainX2;
    private int mainTop;
    private int mainBottom;
    private int visibleRowCount;

    public DebugInspectScreen(Screen parent, ClientServices services) {
        super(Component.translatable("waypointer.screen.debug.title"));
        this.parent = parent;
        this.services = services;
    }

    public static void open(Screen parent, ClientServices services) {
        MinecraftCompat.setScreen(Minecraft.getInstance(), new DebugInspectScreen(parent, services));
    }

    /** The report attached to feedback, captured on the client thread. */
    public static DebugReportBuilder.FeedbackSnapshot captureFeedbackSnapshot(ClientServices services) {
        return DebugReportBuilder.feedbackSnapshot(Minecraft.getInstance(), services);
    }

    @Override
    protected void init() {
        requests.activate();
        layout();
        addFooter();
        boolean live = services != null;
        if (live) RenderDiagnostics.setDetailedCaptureEnabled(true);
        if (!firstCaptureStarted) {
            firstCaptureStarted = true;
            // The renderer fills in its diagnostics on the next frame; capture once now so the screen is
            // not empty, and again as soon as the renderer has reported.
            if (live) {
                rendererCaptureRequestedAt = System.currentTimeMillis();
                awaitingFreshRendererCapture = true;
            }
            startCapture();
        } else if (report == null && !loading) {
            startCapture();
        } else {
            rebuildLines();
        }
    }

    private void layout() {
        int top = PAD_OUTER + font.lineHeight + 1 + GAP_SECTION;
        sidebarX1 = PAD_OUTER;
        sidebarX2 = sidebarX1 + debugSidebarWidth(width);
        mainX1 = sidebarX2 + GAP_SECTION;
        mainX2 = width - PAD_OUTER;
        mainTop = top;
        mainBottom = height - FooterLayout.HEIGHT - GAP_SECTION;
        sidebarContentTop = top + SIDEBAR_HEADER_H;
        sidebarVisibleRows = Math.max(1, (mainBottom - sidebarContentTop) / ROW_H);
        visibleRowCount = Math.max(1, (mainBottom - mainTop - 12) / Theme.LINE_H);
        updateScrollBounds();
    }

    private void updateScrollBounds() {
        mainScroll.setBounds(visibleRowCount, lines.size());
        sidebarScroll.setBounds(sidebarVisibleRows, anchors.size());
    }

    private void addFooter() {
        List<GuiTokens.ButtonSpec> left = List.of(
                new GuiTokens.ButtonSpec(Component.translatable("waypointer.screen.debug.refresh").getString(),
                        this::startCapture),
                new GuiTokens.ButtonSpec(copyLabel().getString(), copyAction));
        GuiTokens.ButtonSpec back = new GuiTokens.ButtonSpec(
                Component.translatable("gui.back").getString(), this::onClose);
        copyButton = null;
        for (GuiTokens.FooterPlacement placement : GuiTokens.footerPlacements(
                width, height - FooterLayout.HEIGHT, left, back, font, PAD_OUTER, GAP_SECTION)) {
            GuiTokens.ButtonSpec spec = placement.spec();
            Button button = GuiTokens.styledButton(placement.x(), placement.y(), placement.width(),
                    Theme.BTN_H, Component.literal(spec.label()), pressed -> spec.onClick().run(), spec.tooltip());
            // The footer may re-create specs to fit them, but it keeps each action.
            if (spec.onClick() == copyAction) copyButton = button;
            addRenderableWidget(button);
        }
    }

    private Component copyLabel() {
        return Component.translatable(copyFeedbackUntil > System.currentTimeMillis()
                ? copyFeedbackKey : "waypointer.screen.debug.copy_report");
    }

    private void startCapture() {
        long ticket = requests.next();
        loading = true;
        try {
            DebugReportBuilder.captureAsync(minecraft, services).whenComplete((captured, failure) ->
                    minecraft.execute(() -> finishCapture(ticket, captured, failure)));
        } catch (RuntimeException failure) {
            finishCapture(ticket, null, failure);
        }
    }

    private void finishCapture(long ticket, DebugReport captured, Throwable failure) {
        if (!requests.accepts(ticket)) return;
        loading = false;
        if (failure != null || captured == null) {
            Waypointer.LOGGER.warn("Capturing the troubleshooting report failed", failure);
            captureFailed = report == null;
            return;
        }
        captureFailed = false;
        Anchor kept = selectedAnchor();
        int offset = kept == null ? 0 : mainScroll.offset() - kept.line();
        report = captured;
        rebuildLines();
        restoreScroll(kept, offset);
    }

    private Anchor selectedAnchor() {
        return selectedSection >= 0 && selectedSection < anchors.size() ? anchors.get(selectedSection) : null;
    }

    private void restoreScroll(Anchor kept, int offset) {
        if (kept == null) return;
        for (int i = 0; i < anchors.size(); i++) {
            Anchor anchor = anchors.get(i);
            if (anchor.id().equals(kept.id()) && anchor.occurrence() == kept.occurrence()) {
                selectedSection = i;
                mainScroll.setOffset(anchor.line() + Math.max(0, offset));
                ensureSelectedSidebarVisible();
                return;
            }
        }
        syncSelectedSectionWithScroll();
    }

    /** Lays the report out as lines for the current width. Runs when the report or the size changes. */
    private void rebuildLines() {
        lines.clear();
        anchors.clear();
        if (report == null) return;
        int valueWidth = Math.max(20, mainX2 - GAP - (mainX1 + GAP + GAP_TIGHT) - KEY_COL_W);
        Map<String, Integer> occurrences = new HashMap<>();
        for (DebugReport.Section section : report.sections()) {
            if (!lines.isEmpty()) lines.add(new Line.Spacer());
            int occurrence = occurrences.merge(section.id(), 1, Integer::sum) - 1;
            anchors.add(new Anchor(section.id(), occurrence, section.sidebarLabel().getString(), lines.size()));
            lines.add(new Line.Header(section.title().getString(),
                    section.subtitle() == null ? null : section.subtitle().getString()));
            for (DebugReport.Row row : section.rows()) lines.add(body(row, valueWidth));
        }
        updateScrollBounds();
        selectedSection = MathUtil.clamp(selectedSection, 0, Math.max(0, anchors.size() - 1));
        ensureSelectedSidebarVisible();
    }

    private Line body(DebugReport.Row row, int valueWidth) {
        return switch (row) {
            case DebugReport.Row.Value value -> new Line.Body(row,
                    TextFit.ellipsize(font, value.key(), KEY_COL_W - GAP), value.value());
            case DebugReport.Row.Code code -> {
                String suffix = "  (" + code.code().length() + " characters)";
                int room = Math.max(20, valueWidth - font.width(suffix));
                yield new Line.Body(row, TextFit.ellipsize(font, code.key(), KEY_COL_W - GAP),
                        TextFit.ellipsize(font, code.code(), room) + suffix);
            }
            default -> new Line.Body(row, null, null);
        };
    }

    @Override
    public void tick() {
        super.tick();
        if (copyFeedbackUntil != 0 && System.currentTimeMillis() > copyFeedbackUntil) {
            copyFeedbackUntil = 0;
            if (copyButton != null) copyButton.setMessage(copyLabel());
        }
        if (awaitingFreshRendererCapture
                && RenderDiagnostics.lastUpdatedAtEpochMillis() >= rendererCaptureRequestedAt) {
            awaitingFreshRendererCapture = false;
            startCapture();
        }
    }

    private void openCopyConfirmation() {
        if (report == null) return;
        MinecraftCompat.setScreen(minecraft, new DebugReportConsentScreen(this, this::copyReportToClipboard));
    }

    private void copyReportToClipboard(DebugReportExport.Options options) {
        if (report == null) return;
        DebugReportClipboard.Result result;
        try {
            String text = DebugReportAnonymizer.removeSecrets(
                    DebugReportExport.format(report.exportSections(), options));
            result = DebugReportClipboard.copy(text, SafeClipboard::write);
        } catch (Throwable t) {
            result = new DebugReportClipboard.Result(DebugReportClipboard.Status.FAILED, null, null, t);
        }
        if (result.failure() != null) {
            Waypointer.LOGGER.warn("Copying the troubleshooting report failed", result.failure());
        }
        if (result.saved()) {
            Waypointer.LOGGER.info("Saved the full troubleshooting report to {}", result.savedFile());
        }
        showCopyResult(result);
    }

    private void showCopyResult(DebugReportClipboard.Result result) {
        copyFeedbackKey = copyFeedbackKey(result.status());
        copyFeedbackUntil = System.currentTimeMillis()
                + (result.status() == DebugReportClipboard.Status.COPIED ? FEEDBACK_MS : FEEDBACK_MS * 4);
        if (copyButton != null) copyButton.setMessage(Component.translatable(copyFeedbackKey));
        Component[] toast = copyResultToast(result);
        if (toast == null) return;
        try {
            ToastManager toasts = MinecraftCompat.toastManager(minecraft);
            if (toasts != null) {
                SystemToast.addOrUpdate(toasts, SystemToast.SystemToastId.PERIODIC_NOTIFICATION, toast[0], toast[1]);
            }
        } catch (RuntimeException e) {
            Waypointer.LOGGER.warn("Could not show the report copy notice", e);
        }
    }

    static String copyFeedbackKey(DebugReportClipboard.Status status) {
        return switch (status) {
            case COPIED -> "waypointer.screen.debug.copied";
            case COPIED_SHORTENED -> "waypointer.screen.debug.copied_shortened";
            case FAILED -> "waypointer.screen.debug.copy_failed";
        };
    }

    /** Returns {title, body}, or {@code null} when the button label alone is enough. */
    static Component[] copyResultToast(DebugReportClipboard.Result result) {
        return switch (result.status()) {
            case COPIED -> null;
            case COPIED_SHORTENED -> new Component[] {
                    Component.translatable("waypointer.screen.debug.copy_toast.shortened.title"),
                    result.saved()
                            ? Component.translatable("waypointer.screen.debug.copy_toast.shortened.saved",
                                    result.displayPath())
                            : Component.translatable("waypointer.screen.debug.copy_toast.shortened.unsaved")};
            case FAILED -> new Component[] {
                    Component.translatable("waypointer.screen.debug.copy_toast.failed.title"),
                    result.saved()
                            ? Component.translatable("waypointer.screen.debug.copy_toast.failed.saved",
                                    result.displayPath())
                            : Component.translatable("waypointer.screen.debug.copy_toast.failed.unsaved")};
        };
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseX >= sidebarX1 && mouseX < sidebarX2 && mouseY >= sidebarContentTop && mouseY < mainBottom
                && !anchors.isEmpty()) {
            sidebarScroll.scroll(vertical, SCROLL_ROWS_PER_NOTCH);
            return true;
        }
        if (mouseX >= mainX1 && mouseX < mainX2 && mouseY >= mainTop && mouseY < mainBottom && !lines.isEmpty()) {
            if (mainScroll.scroll(vertical, SCROLL_ROWS_PER_NOTCH)) syncSelectedSectionWithScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (sidebarScroll.pressBar(event.x(), event.y())) return true;
            if (mainScroll.pressBar(event.x(), event.y())) {
                syncSelectedSectionWithScroll();
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || anchors.isEmpty()) return false;
        double mx = event.x();
        double my = event.y();
        if (mx < sidebarX1 || mx >= sidebarX2 || my < sidebarContentTop || my >= mainBottom) return false;
        int row = (int) ((my - sidebarContentTop) / ROW_H);
        int index = sidebarScroll.offset() + row;
        if (row >= sidebarVisibleRows || index >= anchors.size()) return false;
        jumpToSection(index);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (sidebarScroll.dragBar(event.y())) return true;
        if (mainScroll.dragBar(event.y())) {
            syncSelectedSectionWithScroll();
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean sidebarReleased = sidebarScroll.releaseBar();
        boolean mainReleased = mainScroll.releaseBar();
        if (sidebarReleased || mainReleased) return true;
        return super.mouseReleased(event);
    }

    private void jumpToSection(int index) {
        selectedSection = index;
        mainScroll.setOffset(anchors.get(index).line());
        ensureSelectedSidebarVisible();
    }

    private void syncSelectedSectionWithScroll() {
        int best = 0;
        for (int i = 0; i < anchors.size(); i++) {
            if (anchors.get(i).line() <= mainScroll.offset()) best = i;
            else break;
        }
        selectedSection = best;
        ensureSelectedSidebarVisible();
    }

    private void ensureSelectedSidebarVisible() {
        sidebarScroll.ensureVisible(selectedSection, selectedSection + 1);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);
        g.text(font, getTitle(), PAD_OUTER, PAD_OUTER, TEXT, false);
        renderSidebar(g, mouseX, mouseY);
        renderMain(g);
    }

    static int debugSidebarWidth(int screenWidth) {
        int available = Math.max(0, screenWidth - PAD_OUTER * 2 - GAP_SECTION);
        return Math.min(available, MathUtil.clamp(available - DEBUG_MAIN_MIN_W, 80, DEBUG_SIDEBAR_W));
    }

    private void renderSidebar(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(sidebarX1, mainTop, sidebarX2, mainBottom, SURFACE);
        g.fill(sidebarX2, mainTop, sidebarX2 + 1, mainBottom, BORDER);
        g.text(font, Component.translatable("waypointer.screen.debug.report"),
                sidebarX1 + GAP, mainTop + 10, TEXT_DIM, false);

        if (anchors.isEmpty()) {
            g.text(font, Component.translatable("waypointer.screen.debug.no_data"),
                    sidebarX1 + GAP, sidebarContentTop + 4, TEXT_MUTED, false);
            return;
        }
        int rowY = sidebarContentTop;
        int first = sidebarScroll.offset();
        int end = Math.min(anchors.size(), first + sidebarVisibleRows);
        for (int i = first; i < end; i++, rowY += ROW_H) {
            boolean selected = i == selectedSection;
            boolean hovered = mouseX >= sidebarX1 && mouseX < sidebarX2 && mouseY >= rowY && mouseY < rowY + ROW_H;
            int background = selected ? SELECTED : hovered ? HOVER : 0;
            if (background != 0) g.fill(sidebarX1, rowY, sidebarX2, rowY + ROW_H, background);
            if (selected) g.fill(sidebarX1, rowY, sidebarX1 + 2, rowY + ROW_H, ACCENT);
            String shown = TextFit.ellipsize(font, anchors.get(i).label(),
                    Math.max(0, sidebarX2 - sidebarX1 - GAP * 2 - 4));
            g.text(font, shown, sidebarX1 + GAP + 2, rowY + 6, selected ? TEXT : TEXT_DIM, false);
        }
        sidebarScroll.drawBar(g, sidebarX2 - 2, sidebarContentTop + 2, mainBottom - 2 - sidebarContentTop - 2, false);
    }

    private void renderMain(GuiGraphicsExtractor g) {
        g.fill(mainX1, mainTop, mainX2, mainBottom, SURFACE_SUBTLE);
        if (lines.isEmpty()) {
            Component message = Component.translatable(captureFailed
                    ? "waypointer.screen.debug.capture_failed" : "waypointer.screen.debug.loading");
            int x = mainX1 + (mainX2 - mainX1 - font.width(message)) / 2;
            g.text(font, message, x, mainTop + (mainBottom - mainTop - font.lineHeight) / 2,
                    captureFailed ? ERROR_TONE : TEXT_DIM, false);
            return;
        }
        int innerX = mainX1 + GAP + GAP_TIGHT;
        int xEnd = mainX2 - GAP;
        int first = mainScroll.offset();
        int end = Math.min(lines.size(), first + visibleRowCount);
        g.enableScissor(mainX1 + 1, mainTop + 1, mainX2 - 1, mainBottom - 1);
        int y = mainTop + 6;
        for (int i = first; i < end; i++, y += Theme.LINE_H) {
            drawLine(g, lines.get(i), innerX, y, xEnd);
        }
        g.disableScissor();
        mainScroll.drawBar(g, mainX2 - 2, mainTop + 4, mainBottom - 4 - mainTop - 4, false);
    }

    private void drawLine(GuiGraphicsExtractor g, Line line, int x, int y, int xEnd) {
        switch (line) {
            case Line.Header header -> {
                g.text(font, header.title(), x, y, ACCENT, false);
                int lineX = x + font.width(header.title()) + GAP;
                if (header.subtitle() != null && !header.subtitle().isEmpty()) {
                    g.text(font, header.subtitle(), lineX, y, TEXT_MUTED, false);
                    lineX += font.width(header.subtitle()) + GAP;
                }
                if (lineX < xEnd) g.fill(lineX, y + 5, xEnd, y + 6, BORDER);
            }
            case Line.Body body -> drawRow(g, body, x, y, xEnd);
            case Line.Spacer ignored -> { }
        }
    }

    private void drawRow(GuiGraphicsExtractor g, Line.Body body, int x, int y, int xEnd) {
        switch (body.row()) {
            case DebugReport.Row.Value value -> {
                g.text(font, body.shownKey(), x, y, TEXT_DIM, false);
                g.text(font, body.shownValue(), x + KEY_COL_W, y, toneColor(value.tone()), false);
            }
            case DebugReport.Row.Code ignored -> {
                g.text(font, body.shownKey(), x, y, TEXT_DIM, false);
                g.text(font, body.shownValue(), x + KEY_COL_W, y, STRING_TONE, false);
            }
            case DebugReport.Row.Bit bit -> {
                g.text(font, "bit " + bit.bit(), x, y, TEXT_DIM, false);
                g.text(font, bit.label(), x + BIT_LABEL_OFFSET, y, KEYWORD_TONE, false);
                g.text(font, bit.set() ? "true" : "false", x + KEY_COL_W, y,
                        bit.set() ? SUCCESS_TONE : TEXT_MUTED, false);
            }
            case DebugReport.Row.Note note -> g.text(font, note.text(), x, y, TEXT_MUTED, false);
            case DebugReport.Row.PoolEntry entry -> {
                g.text(font, "[" + entry.index() + "]", x, y, NUMBER_TONE, false);
                g.text(font, entry.text().isEmpty() ? "(empty)" : entry.text(), x + POOL_CONTENT_OFFSET, y,
                        entry.text().isEmpty() ? TEXT_MUTED : STRING_TONE, false);
            }
            case DebugReport.Row.Waypoint waypoint -> drawWaypointRow(g, waypoint.waypoint(), x, y, xEnd);
            case DebugReport.Row.Blank ignored -> { }
        }
    }

    private static int toneColor(DebugReport.Tone tone) {
        return switch (tone) {
            case PLAIN -> TEXT;
            case DIM -> TEXT_DIM;
            case WARN -> WARN_TONE;
            case GOOD, ON -> SUCCESS_TONE;
            case BAD -> ERROR_TONE;
            case OFF -> TEXT_MUTED;
            case NUMBER -> NUMBER_TONE;
            case HEX -> HEX_TONE;
            case STRING -> STRING_TONE;
        };
    }

    private void drawWaypointRow(GuiGraphicsExtractor g, DecodeDebug.WaypointDebug wp, int x, int y, int xEnd) {
        int xCoords = x + 20;
        int xFlags = xCoords + 120;
        int xSwatch = xFlags + 56;
        int xHex = xSwatch + 10;
        int xExtras = xHex + 58;
        g.text(font, "#" + wp.index(), x, y, NUMBER_TONE, false);
        g.text(font, String.format(Locale.ROOT, "%d, %d, %d", wp.x(), wp.y(), wp.z()), xCoords, y, NUMBER_TONE, false);
        g.text(font, String.format(Locale.ROOT, "0x%02X", wp.wpFlagsByte() & 0xFF), xFlags, y, HEX_TONE, false);
        if (wp.hasColor()) {
            g.fill(xSwatch, y + 1, xSwatch + 7, y + 8, 0xFF000000 | (wp.color() & 0xFFFFFF));
            g.text(font, HexColor.format(wp.color()), xHex, y, HEX_TONE, false);
        }
        int cx = xExtras;
        if (wp.hasName()) {
            String name = "\"" + wp.name() + "\"";
            g.text(font, name, cx, y, STRING_TONE, false);
            cx += font.width(name) + GAP;
        }
        if (wp.hasRadius() && cx < xEnd) {
            String radius = "r=" + wp.customRadius();
            g.text(font, radius, cx, y, NUMBER_TONE, false);
            cx += font.width(radius) + GAP;
        }
        if (wp.extended() && cx < xEnd) {
            g.text(font, String.format(Locale.ROOT, "ext=0x%08X", wp.extendedFlags()), cx, y, HEX_TONE, false);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        requests.deactivate();
        loading = false;
        RenderDiagnostics.setDetailedCaptureEnabled(false);
        super.removed();
    }
}
