package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.compat.ImageFilePicker;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.ResolvedStyle;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.screen.ui.FooterLayout;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.util.Futures;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_LEFT;
import static com.babbur.waypointer.compat.InputCompat.KEY_RIGHT;
import static com.babbur.waypointer.compat.InputCompat.KEY_SPACE;
import static com.babbur.waypointer.compat.InputCompat.KEY_TAB;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;
import static com.babbur.waypointer.compat.InputCompat.KEY_Y;
import static com.babbur.waypointer.compat.InputCompat.KEY_Z;
import static com.babbur.waypointer.compat.InputCompat.MOUSE_BUTTON_LEFT;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

public final class WaypointPainterScreen extends Screen {

    private enum FaceView { ONE, ALL }
    private enum Tool { BRUSH, FILL }

    private static final int PALETTE_MIN_W = 84;
    private static final int PALETTE_MAX_W = 140;
    private static final int PALETTE_INSET = 4;
    private static final int PREVIEW_MAX = 176;
    private static final int PREVIEW_MIN = 72;
    private static final float PREVIEW_MIN_FILL = 0.2f;
    private static final long PREVIEW_TURN_NANOS = 12_000_000_000L;
    private static final int SWATCH_H = 16;
    private static final int SWATCH_GAP = 2;
    private static final int LABEL_INSET = 6;
    private static final int SECTION_LABEL_H = 11;
    private static final int CANVAS_HEADER_H = 22;
    private static final int MAX_CELL = 12;
    private static final int GRID_LINE_MIN_CELL = 3;
    private static final int GRID_LINE = 0x70000000;
    private static final int HOVER_OUTLINE = 0xFFFFFFFF;
    private static final int FOOTER_BUTTON_MIN_W = 64;
    private static final int FOOTER_LABEL_PAD = 16;
    private static final int HISTORY_BUTTON_W = 22;
    private static final int HISTORY_Y = 4;
    private static final List<String> IMAGE_EXTENSIONS = List.of("png", "jpg", "jpeg", "bmp");

    private final Screen parent;
    private final WaypointerConfig config;
    private final ActiveGroupManager manager;
    private final PaintScope scope;
    private final int[] palette;
    private final byte[] pixels;
    private FaceView faceView;
    private Tool tool = Tool.BRUSH;
    private int selectedPalette;
    private WaypointPaint.Face cursorFace = WaypointPaint.Face.NORTH;
    private int cursorX;
    private int cursorY;
    private boolean painting;
    private final EditHistory<PaintState> history;
    private HistoryButton undoButton, redoButton;
    private record PaintState(WaypointPaint paint, FaceView faceView) {}
    private int lastPaintOffset = -1;
    private WaypointPaint snapshot;
    private boolean importing;
    private WaypointPaintPreviewTexture preview;
    private final long previewStartedNanos = System.nanoTime();
    private String status = "";
    private Button faceViewButton;
    private Button toolButton;
    private Button colorButton;
    private Button importButton;
    private Button applyButton;
    private Button removeButton;
    private int footerHeight = FooterLayout.HEIGHT;
    private final PaletteButton[] paletteButtons = new PaletteButton[WaypointPaint.PALETTE_SIZE];
    private CanvasButton canvasButton;

    public WaypointPainterScreen(Screen parent, WaypointerConfig config,
                                 ActiveGroupManager manager) {
        this(parent, config, manager, PaintScope.GLOBAL);
    }

    public WaypointPainterScreen(Screen parent, WaypointerConfig config,
                                 ActiveGroupManager manager, WaypointGroup targetGroup) {
        this(parent, config, manager, targetGroup == null ? PaintScope.GLOBAL : PaintScope.route(targetGroup));
    }

    WaypointPainterScreen(Screen parent, WaypointerConfig config,
                          ActiveGroupManager manager, PaintScope scope) {
        super(Component.translatable("waypointer.screen.painter.title"));
        this.parent = parent;
        this.config = config;
        this.manager = manager;
        this.scope = scope;
        // The palette is a working copy of this paint's own palette; nothing is written until Apply.
        WaypointPaint initial = initialPaint(config, scope);
        this.palette = initial.paletteCopy();
        this.pixels = initial.pixelsCopy();
        this.faceView = initial.hasIdenticalFaces() ? FaceView.ONE : FaceView.ALL;
        history = new EditHistory<>(capture());
    }

    @Override
    protected void init() {
        footerHeight = layoutFooter(false);
        Layout layout = layout();
        int previewPixels = WaypointPaintPreviewTexture.clampSize(
                layout.previewSize() * minecraft.getWindow().getGuiScale());
        if (preview != null && preview.size() != previewPixels) {
            preview.release();
            preview = null;
        }
        if (preview == null) preview = new WaypointPaintPreviewTexture(previewPixels);

        int columns = layout.paletteColumns();
        int swatchW = (layout.paletteW() - SWATCH_GAP * (columns - 1)) / columns;
        for (int slot = 0; slot < WaypointPaint.PALETTE_SIZE; slot++) {
            int column = slot % columns;
            int row = slot / columns;
            int x = layout.paletteX() + column * (swatchW + SWATCH_GAP);
            int y = layout.swatchesY() + row * (SWATCH_H + SWATCH_GAP);
            PaletteButton button = new PaletteButton(x, y, swatchW, SWATCH_H, slot);
            paletteButtons[slot] = button;
            refreshPaletteTooltip(slot);
            addRenderableWidget(button);
        }

        colorButton = addRenderableWidget(styledButton(layout.paletteX(), layout.editColorY(),
                layout.paletteW(), BTN_H, Component.translatable("waypointer.screen.painter.colors"),
                b -> editSelectedColor(), null));
        toolButton = addRenderableWidget(styledButton(layout.paletteX(), layout.toolY(),
                layout.paletteW(), BTN_H, toolComponent(), b -> toggleTool(), null));
        faceViewButton = addRenderableWidget(styledButton(layout.paletteX(), layout.faceViewY(),
                layout.paletteW(), BTN_H, faceViewComponent(), b -> toggleFaceView(), null));

        canvasButton = new CanvasButton(layout.canvasLeft(), layout.contentTop(),
                layout.canvasRight() - layout.canvasLeft(),
                layout.contentBottom() - layout.contentTop());
        addRenderableWidget(canvasButton);

        layoutFooter(true);
        undoButton = addRenderableWidget(new HistoryButton(
                width - PAD_OUTER - HISTORY_BUTTON_W * 2 - GAP_TIGHT, HISTORY_Y, false, () -> moveHistory(false)));
        redoButton = addRenderableWidget(new HistoryButton(
                width - PAD_OUTER - HISTORY_BUTTON_W, HISTORY_Y, true, () -> moveHistory(true)));
        refreshEditingState();
    }

    /**
     * Places Back, Import and (when this level has its own paint) Remove from the left and Apply on
     * the right, each as wide as its translated label; buttons that do not fit wrap onto a row above.
     * Returns the footer height. With {@code build} false only measures.
     */
    private int layoutFooter(boolean build) {
        List<Component> labels = new ArrayList<>(List.of(
                Component.translatable("gui.back"),
                Component.translatable("waypointer.screen.painter.import")));
        boolean removable = scope.ownPaint(config) != null;
        if (removable) labels.add(Component.translatable("waypointer.screen.painter.remove"));
        int[] widths = new int[labels.size()];
        for (int i = 0; i < widths.length; i++) widths[i] = footerButtonWidth(labels.get(i));
        Component applyLabel = Component.translatable("waypointer.screen.painter.apply");
        int applyW = footerButtonWidth(applyLabel);
        boolean wrapped = FooterLayout.needsWrap(width, widths, applyW, PAD_OUTER, PAD_OUTER);
        if (!build) return FooterLayout.height(wrapped);

        removeButton = null;
        int footerY = height - FooterLayout.HEIGHT;
        for (FooterLayout.Slot slot : FooterLayout.place(width, footerY, widths, applyW, PAD_OUTER, PAD_OUTER)) {
            int x = slot.x();
            int y = slot.y();
            int w = slot.width();
            switch (slot.index()) {
                case FooterLayout.RIGHT -> applyButton = addRenderableWidget(
                        styledButton(x, y, w, BTN_H, applyLabel, b -> apply(), null));
                case 0 -> addRenderableWidget(styledButton(x, y, w, BTN_H, labels.get(0), b -> onClose(), null));
                case 1 -> importButton = addRenderableWidget(styledButton(x, y, w, BTN_H, labels.get(1),
                        b -> importFromFiles(), null));
                default -> removeButton = addRenderableWidget(GuiTokens.dangerButton(x, y, w, BTN_H,
                        labels.get(2), b -> confirmRemoveOwnPaint()));
            }
        }
        return FooterLayout.height(wrapped);
    }

    private int footerButtonWidth(Component label) {
        return Math.max(FOOTER_BUTTON_MIN_W, font.width(label) + FOOTER_LABEL_PAD);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Layout layout = layout();
        g.fill(0, 0, width, height, Surfaces.translucent(SURFACE));
        String title = getTitle().getString();
        g.text(font, title, (width - font.width(title)) / 2, PAD_OUTER, TEXT, false);

        g.fill(layout.paletteX() - PALETTE_INSET, layout.contentTop(),
                layout.paletteX() + layout.paletteW() + PALETTE_INSET, layout.contentBottom(), SURFACE_SUBTLE);
        sectionLabel(g, "waypointer.screen.painter.swatches", layout, layout.contentTop() + LABEL_INSET);
        sectionLabel(g, "waypointer.screen.painter.tool", layout, layout.toolY() - SECTION_LABEL_H);
        sectionLabel(g, "waypointer.screen.painter.face_view", layout, layout.faceViewY() - SECTION_LABEL_H);

        drawCanvas(g, layout, mouseX, mouseY);
        drawPreview(g, layout);
        super.extractRenderState(g, mouseX, mouseY, partial);

        if (!status.isEmpty()) {
            String clipped = TextFit.ellipsize(font, status, Math.max(0, width - PAD_OUTER * 2));
            g.text(font, clipped, (width - font.width(clipped)) / 2,
                    height - footerHeight - font.lineHeight - GAP_TIGHT, TEXT_DIM, false);
        }
    }

    private void sectionLabel(GuiGraphicsExtractor g, String key, Layout layout, int y) {
        g.text(font, TextFit.ellipsize(font, Component.translatable(key).getString(), layout.paletteW()),
                layout.paletteX(), y, TEXT_DIM, false);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }

    private void drawCanvas(GuiGraphicsExtractor g, Layout layout, int mouseX, int mouseY) {
        g.fill(layout.canvasLeft(), layout.contentTop(),
                layout.canvasRight(), layout.contentBottom(), SURFACE_SUBTLE);
        String label = Component.translatable(faceView == FaceView.ONE
                ? "waypointer.screen.painter.canvas.one"
                : "waypointer.screen.painter.canvas.all").getString();
        g.text(font, label, layout.canvasLeft() + LABEL_INSET, layout.contentTop() + LABEL_INSET, TEXT_DIM, false);

        PaintCell hovered = cellAt(layout, mouseX, mouseY);
        if (faceView == FaceView.ONE) {
            drawFace(g, layout, WaypointPaint.Face.NORTH, 0, 0, hovered);
        } else {
            for (WaypointPaint.Face face : WaypointPaint.Face.values()) {
                drawFace(g, layout, face, face.atlasX() / WaypointPaint.SIZE,
                        face.atlasY() / WaypointPaint.SIZE, hovered);
            }
        }
    }

    private void drawFace(GuiGraphicsExtractor g, Layout layout, WaypointPaint.Face face,
                          int faceColumn, int faceRow, PaintCell hovered) {
        int left = layout.gridLeft() + faceColumn * WaypointPaint.SIZE * layout.cell();
        int top = layout.gridTop() + faceRow * WaypointPaint.SIZE * layout.cell();
        int faceSize = WaypointPaint.SIZE * layout.cell();
        g.nextStratum();
        g.fill(left - 1, top - 1, left + faceSize + 1, top + faceSize + 1, BORDER);
        for (int y = 0; y < WaypointPaint.SIZE; y++) {
            int y1 = top + y * layout.cell();
            for (int x = 0; x < WaypointPaint.SIZE; ) {
                int color = palette[Byte.toUnsignedInt(pixels[WaypointPaint.pixelOffset(face, x, y)])];
                int end = x + 1;
                while (end < WaypointPaint.SIZE
                        && palette[Byte.toUnsignedInt(pixels[WaypointPaint.pixelOffset(face, end, y)])] == color) {
                    end++;
                }
                g.fill(left + x * layout.cell(), y1, left + end * layout.cell(), y1 + layout.cell(),
                        0xFF000000 | color);
                x = end;
            }
        }
        if (layout.cell() >= GRID_LINE_MIN_CELL) {
            for (int line = 1; line < WaypointPaint.SIZE; line++) {
                int lineX = left + line * layout.cell();
                int lineY = top + line * layout.cell();
                g.fill(lineX, top, lineX + 1, top + faceSize, GRID_LINE);
                g.fill(left, lineY, left + faceSize, lineY + 1, GRID_LINE);
            }
        }

        if (hovered != null && hovered.face() == face) {
            outlineCell(g, left, top, hovered.x(), hovered.y(), layout.cell(), HOVER_OUTLINE);
        }
        if (getFocused() == canvasButton && cursorFace == face) {
            outlineCell(g, left, top, cursorX, cursorY, layout.cell(), ACCENT);
        }
    }

    private static void outlineCell(GuiGraphicsExtractor g, int faceLeft, int faceTop,
                                    int x, int y, int cell, int color) {
        int x1 = faceLeft + x * cell;
        int y1 = faceTop + y * cell;
        Surfaces.outline(g, x1, y1, x1 + cell, y1 + cell, color);
    }

    private void drawPreview(GuiGraphicsExtractor g, Layout layout) {
        g.fill(layout.previewX(), layout.previewY(),
                layout.previewX() + layout.previewSize(),
                layout.previewY() + layout.previewSize(), SURFACE_SUBTLE);
        long elapsed = System.nanoTime() - previewStartedNanos;
        preview.update(snapshot(), (elapsed % PREVIEW_TURN_NANOS) * 360f / PREVIEW_TURN_NANOS, previewLook());
        int textureSize = preview.size();
        g.blit(RenderPipelines.GUI_TEXTURED, preview.id(),
                layout.previewX(), layout.previewY(), 0f, 0f,
                layout.previewSize(), layout.previewSize(),
                textureSize, textureSize, textureSize, textureSize);
        String label = Component.translatable("waypointer.screen.painter.preview").getString();
        g.text(font, label,
                layout.previewX() + (layout.previewSize() - font.width(label)) / 2,
                layout.previewY() + layout.previewSize() + 5, TEXT_DIM, false);
    }

    private WaypointPaintPreviewTexture.Look previewLook() {
        ResolvedStyle style = scope.style(config);
        WaypointerConfig.BoxStyle box = style.effectiveBoxStyle();
        boolean outline = box == WaypointerConfig.BoxStyle.OUTLINED
                || box == WaypointerConfig.BoxStyle.FILLED_OUTLINED;
        int waypointColor = scope.previewColor();

        float fill = Math.max(PREVIEW_MIN_FILL, (float) style.beaconOpacity());
        return new WaypointPaintPreviewTexture.Look(fill, outline,
                style.resolvedWaypointOutlineColor(waypointColor),
                (float) style.waypointOutlineOpacity(), (float) style.waypointOutlineThickness());
    }

    private void editSelectedColor() {
        if (importing) return;
        ColorPickerScreen.open(this,
                Component.translatable("waypointer.screen.painter.picker.swatch"),
                palette[selectedPalette], picked -> {
            palette[selectedPalette] = picked & 0xFFFFFF;
            refreshPaletteTooltip(selectedPalette);
            remember();
            snapshot = null;
            status = "";
        });
    }

    private void toggleFaceView() {
        if (faceView == FaceView.ALL) {
            faceView = FaceView.ONE;
            cursorFace = WaypointPaint.Face.NORTH;
        } else {
            faceView = FaceView.ALL;
        }
        snapshot = null;
        status = "";
        if (faceViewButton != null) faceViewButton.setMessage(faceViewComponent());
        remember();
    }

    private void importFromFiles() {
        if (importing) return;
        importing = true;
        refreshEditingState();
        ImageFilePicker.open(Component.translatable("waypointer.screen.painter.file_dialog.title").getString(),
                IMAGE_EXTENSIONS,
                Component.translatable("waypointer.screen.painter.file_dialog.filter").getString())
                .whenComplete((path, failure) -> minecraft.execute(() -> {
                    importing = false;
                    if (MinecraftCompat.screen(minecraft) != this) return;
                    if (failure != null) {
                        status = Component.translatable("waypointer.screen.painter.status.picker_failed").getString();
                    } else if (path != null) importFromFile(path);
                    refreshEditingState();
                }));
    }

    private void importFromFile(String path) {
        WaypointPaint current = new WaypointPaint(palette, pixels);
        boolean atlas = faceView == FaceView.ALL;
        importing = true;
        status = Component.translatable("waypointer.screen.painter.status.importing").getString();
        refreshEditingState();
        CompletableFuture.supplyAsync(() -> {
            try {
                return WaypointPaintImageImporter.importFile(new File(path), current, atlas);
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        }).whenComplete((imported, failure) -> minecraft.execute(() -> {
            importing = false;
            if (MinecraftCompat.screen(minecraft) != this) return;
            if (failure != null) {
                status = importFailureMessage(failure).getString();
                refreshEditingState();
                return;
            }
            System.arraycopy(imported.paletteCopy(), 0, palette, 0, palette.length);
            System.arraycopy(imported.pixelsCopy(), 0, pixels, 0, pixels.length);
            remember();
            refreshPaletteTooltips();
            snapshot = null;
            status = Component.translatable(faceView == FaceView.ONE
                    ? "waypointer.screen.painter.status.imported_face"
                    : "waypointer.screen.painter.status.imported_uv").getString();
            refreshEditingState();
        }));
    }

    static Component importFailureMessage(Throwable failure) {
        Throwable cause = Futures.unwrap(failure);
        if (cause instanceof WaypointPaintImageImporter.RejectedImageException rejected) {
            return Component.translatable("waypointer.screen.painter.status.rejected."
                    + rejected.problem().name().toLowerCase(Locale.ROOT));
        }
        if (cause instanceof IOException && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return Component.translatable("waypointer.screen.painter.status.import_failed_reason", cause.getMessage());
        }
        return Component.translatable("waypointer.screen.painter.status.import_failed");
    }

    private void refreshEditingState() {
        boolean editable = !importing;
        if (colorButton != null) colorButton.active = editable;
        if (canvasButton != null) canvasButton.active = editable;
        if (faceViewButton != null) faceViewButton.active = editable;
        if (toolButton != null) toolButton.active = editable;
        if (importButton != null) importButton.active = !importing;
        if (applyButton != null) applyButton.active = !importing;
        if (removeButton != null) removeButton.active = !importing;
        if (undoButton != null) undoButton.active = editable && history.canUndo();
        if (redoButton != null) redoButton.active = editable && history.canRedo();
    }

    private void refreshPaletteTooltips() {
        for (int slot = 0; slot < paletteButtons.length; slot++) {
            refreshPaletteTooltip(slot);
        }
    }

    private void refreshPaletteTooltip(int slot) {
        PaletteButton button = paletteButtons[slot];
        if (button != null) {
            button.setTooltip(Tooltip.create(Component.translatable(
                    "waypointer.screen.painter.palette.tooltip",
                    slot + 1, HexFormat.of().withUpperCase().toHexDigits(palette[slot] & 0xFFFFFF, 6))));
        }
    }

    static void repeatFace(byte[] pixels, WaypointPaint.Face source) {
        if (pixels == null || pixels.length != WaypointPaint.PIXEL_COUNT || source == null) {
            throw new IllegalArgumentException("complete waypoint paint and source face are required");
        }
        int sourceOffset = source.ordinal() * WaypointPaint.FACE_PIXELS;
        byte[] face = Arrays.copyOfRange(
                pixels, sourceOffset, sourceOffset + WaypointPaint.FACE_PIXELS);
        for (WaypointPaint.Face target : WaypointPaint.Face.values()) {
            System.arraycopy(face, 0, pixels,
                    target.ordinal() * WaypointPaint.FACE_PIXELS,
                    WaypointPaint.FACE_PIXELS);
        }
    }

    private Component faceViewComponent() {
        return Component.translatable(faceView == FaceView.ONE
                ? "waypointer.screen.painter.face_view.one"
                : "waypointer.screen.painter.face_view.all");
    }

    private void apply() {
        config.setWaypointPainterPalette(palette);
        scope.apply(config, manager, snapshot());
        onClose();
    }

    private void confirmRemoveOwnPaint() {
        if (importing) return;
        finishStroke();
        ConfirmDialogScreen.askDestructive(this,
                Component.translatable("waypointer.screen.painter.remove.confirm.title"),
                Component.translatable("waypointer.screen.painter.remove.confirm.message"),
                Component.translatable("waypointer.screen.painter.remove"),
                () -> {
                    scope.clear(config, manager);
                    onClose();
                });
    }

    private WaypointPaint snapshot() {
        if (snapshot == null) {
            byte[] snapshotPixels = faceView == FaceView.ONE
                    ? repeatedFaceCopy(pixels, WaypointPaint.Face.NORTH)
                    : pixels;
            snapshot = new WaypointPaint(palette, snapshotPixels);
        }
        return snapshot;
    }

    static byte[] repeatedFaceCopy(byte[] pixels, WaypointPaint.Face source) {
        if (pixels == null) throw new IllegalArgumentException("waypoint paint is required");
        byte[] repeated = pixels.clone();
        repeatFace(repeated, source);
        return repeated;
    }

    private void paint(PaintCell cell) {
        if (importing) return;
        int offset = WaypointPaint.pixelOffset(cell.face(), cell.x(), cell.y());
        if (offset == lastPaintOffset) return;
        lastPaintOffset = offset;
        cursorFace = cell.face();
        cursorX = cell.x();
        cursorY = cell.y();
        if (faceView == FaceView.ONE) {
            for (WaypointPaint.Face face : WaypointPaint.Face.values()) {
                pixels[WaypointPaint.pixelOffset(face, cell.x(), cell.y())] = (byte) selectedPalette;
            }
        } else {
            pixels[offset] = (byte) selectedPalette;
        }
        snapshot = null;
        status = "";
    }

    private void fill(PaintCell cell) {
        if (importing) return;
        cursorFace = cell.face();
        cursorX = cell.x();
        cursorY = cell.y();
        boolean changed = faceView == FaceView.ONE
                ? fillOnEveryFace(pixels, cell.x(), cell.y(), selectedPalette)
                : floodFill(pixels, cell.face(), cell.x(), cell.y(), selectedPalette) > 0;
        if (!changed) return;
        snapshot = null;
        status = "";
        remember();
    }

    static int floodFill(byte[] pixels, WaypointPaint.Face face, int x, int y, int slot) {
        int size = WaypointPaint.SIZE;
        byte target = pixels[WaypointPaint.pixelOffset(face, x, y)];
        if (target == (byte) slot) return 0;
        int[] stack = new int[size * size];
        int depth = 0;
        int changed = 1;
        int faceOffset = face.ordinal() * WaypointPaint.FACE_PIXELS;
        stack[depth++] = y * size + x;

        pixels[faceOffset + y * size + x] = (byte) slot;
        while (depth > 0) {
            int cell = stack[--depth];
            int cx = cell % size, cy = cell / size;
            for (int direction = 0; direction < 4; direction++) {
                int neighbor;
                if (direction == 0 && cx > 0) neighbor = cell - 1;
                else if (direction == 1 && cx < size - 1) neighbor = cell + 1;
                else if (direction == 2 && cy > 0) neighbor = cell - size;
                else if (direction == 3 && cy < size - 1) neighbor = cell + size;
                else continue;
                if (pixels[faceOffset + neighbor] != target) continue;
                pixels[faceOffset + neighbor] = (byte) slot;
                stack[depth++] = neighbor;
                changed++;
            }
        }
        return changed;
    }

    static boolean fillOnEveryFace(byte[] pixels, int x, int y, int slot) {
        int north = WaypointPaint.Face.NORTH.ordinal() * WaypointPaint.FACE_PIXELS;
        byte[] filled = pixels.clone();
        if (floodFill(filled, WaypointPaint.Face.NORTH, x, y, slot) == 0) return false;
        for (int i = 0; i < WaypointPaint.FACE_PIXELS; i++) {
            if (filled[north + i] == pixels[north + i]) continue;
            for (WaypointPaint.Face face : WaypointPaint.Face.values()) {
                pixels[face.ordinal() * WaypointPaint.FACE_PIXELS + i] = (byte) slot;
            }
        }
        return true;
    }

    private void toggleTool() {
        tool = tool == Tool.BRUSH ? Tool.FILL : Tool.BRUSH;
        if (toolButton != null) toolButton.setMessage(toolComponent());
    }

    private Component toolComponent() {
        return Component.translatable(tool == Tool.BRUSH
                ? "waypointer.screen.painter.tool.brush"
                : "waypointer.screen.painter.tool.fill");
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == MOUSE_BUTTON_LEFT) {
            Layout layout = layout();
            PaintCell cell = cellAt(layout, event.x(), event.y());
            if (cell != null) {
                setFocused(null);
                if (importing) return true;
                if (tool == Tool.FILL) {
                    fill(cell);
                    return true;
                }
                painting = true;
                lastPaintOffset = -1;
                paint(cell);
                return true;
            }
            if (Rect.containsEdges(layout.canvasLeft(), layout.contentTop(),
                    layout.canvasRight(), layout.contentBottom(), event.x(), event.y())) {
                setFocused(null);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (painting && event.button() == MOUSE_BUTTON_LEFT) {
            PaintCell cell = cellAt(layout(), event.x(), event.y());
            if (cell != null) paint(cell);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        finishStroke();
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.hasControlDown() && (event.key() == KEY_Z || event.key() == KEY_Y)) {
            moveHistory(event.key() == KEY_Y || event.hasShiftDown());
            return true;
        }
        if (getFocused() == canvasButton && event.key() != KEY_TAB) {
            switch (event.key()) {
                case KEY_LEFT -> moveCursor(-1, 0);
                case KEY_RIGHT -> moveCursor(1, 0);
                case KEY_UP -> moveCursor(0, -1);
                case KEY_DOWN -> moveCursor(0, 1);
                case KEY_SPACE, KEY_ENTER -> {
                    PaintCell cell = new PaintCell(cursorFace, cursorX, cursorY);
                    if (tool == Tool.FILL) {
                        fill(cell);
                    } else {
                        lastPaintOffset = -1;
                        paint(cell);
                        remember();
                    }
                }
                default -> { return super.keyPressed(event); }
            }
            return true;
        }
        return super.keyPressed(event);
    }

    private PaintState capture() {
        return new PaintState(new WaypointPaint(palette, pixels), faceView);
    }

    private void remember() {
        history.record(capture());
        refreshEditingState();
    }

    private void finishStroke() {
        if (painting) remember();
        painting = false;
        lastPaintOffset = -1;
    }

    private void moveHistory(boolean forward) {
        if (importing) return;
        finishStroke();
        PaintState state = forward ? history.redo() : history.undo();
        System.arraycopy(state.paint().paletteCopy(), 0, palette, 0, palette.length);
        System.arraycopy(state.paint().pixelsCopy(), 0, pixels, 0, pixels.length);
        faceView = state.faceView();
        if (faceView == FaceView.ONE) cursorFace = WaypointPaint.Face.NORTH;
        refreshPaletteTooltips();
        if (faceViewButton != null) faceViewButton.setMessage(faceViewComponent());
        snapshot = null;
        status = "";
        refreshEditingState();
    }

    private void moveCursor(int dx, int dy) {
        if (faceView == FaceView.ONE) {
            cursorX = MathUtil.clamp(cursorX + dx, 0, WaypointPaint.SIZE - 1);
            cursorY = MathUtil.clamp(cursorY + dy, 0, WaypointPaint.SIZE - 1);
            return;
        }

        int atlasX = cursorFace.atlasX() + cursorX + dx;
        int atlasY = cursorFace.atlasY() + cursorY + dy;
        WaypointPaint.Face target = faceAtAtlasPixel(atlasX, atlasY);
        if (target == null) return;
        cursorFace = target;
        cursorX = atlasX - target.atlasX();
        cursorY = atlasY - target.atlasY();
    }

    static WaypointPaint.Face faceAtAtlasPixel(int atlasX, int atlasY) {
        for (WaypointPaint.Face face : WaypointPaint.Face.values()) {
            if (atlasX >= face.atlasX() && atlasX < face.atlasX() + WaypointPaint.SIZE
                    && atlasY >= face.atlasY() && atlasY < face.atlasY() + WaypointPaint.SIZE) {
                return face;
            }
        }
        return null;
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        finishStroke();
        if (preview != null) {
            preview.release();
            preview = null;
        }
        super.removed();
    }

    private PaintCell cellAt(Layout layout, double mouseX, double mouseY) {
        if (faceView == FaceView.ONE) {
            return cellInsideFace(layout, WaypointPaint.Face.NORTH, 0, 0, mouseX, mouseY);
        }
        for (WaypointPaint.Face face : WaypointPaint.Face.values()) {
            PaintCell cell = cellInsideFace(layout, face,
                    face.atlasX() / WaypointPaint.SIZE,
                    face.atlasY() / WaypointPaint.SIZE, mouseX, mouseY);
            if (cell != null) return cell;
        }
        return null;
    }

    private static PaintCell cellInsideFace(Layout layout, WaypointPaint.Face face,
                                            int column, int row,
                                            double mouseX, double mouseY) {
        int left = layout.gridLeft() + column * WaypointPaint.SIZE * layout.cell();
        int top = layout.gridTop() + row * WaypointPaint.SIZE * layout.cell();
        int size = WaypointPaint.SIZE * layout.cell();
        if (!Rect.contains(left, top, size, size, mouseX, mouseY)) return null;
        return new PaintCell(face,
                (int) ((mouseX - left) / layout.cell()),
                (int) ((mouseY - top) / layout.cell()));
    }

    private Layout layout() {
        int contentTop = PAD_OUTER + font.lineHeight + GAP;
        int contentBottom = height - footerHeight - font.lineHeight - GAP;
        int paletteX = PAD_OUTER + PALETTE_INSET;
        int paletteW = paletteWidth();
        int paletteColumns = height < 300 ? 4 : 2;
        int paletteRows = (WaypointPaint.PALETTE_SIZE + paletteColumns - 1) / paletteColumns;
        int swatchesY = contentTop + LABEL_INSET + font.lineHeight + 3;
        int editColorY = swatchesY + paletteRows * (SWATCH_H + SWATCH_GAP) + GAP_TIGHT;
        int rowStep = BTN_H + font.lineHeight + GAP;
        int toolY = Math.min(contentBottom - BTN_H - rowStep, editColorY + rowStep);
        int faceViewY = Math.min(contentBottom - BTN_H, toolY + rowStep);

        int previewSize = Math.min(PREVIEW_MAX,
                MathUtil.clampLowWins(width / 5, PREVIEW_MIN, contentBottom - contentTop - 18));
        int previewX = width - PAD_OUTER - previewSize;
        int previewY = contentTop + Math.max(0,
                (contentBottom - contentTop - previewSize - font.lineHeight) / 2);
        int canvasLeft = paletteX + paletteW + GAP_SECTION;
        int canvasRight = previewX - GAP_SECTION;
        int canvasWidth = Math.max(16, canvasRight - canvasLeft - 12);
        int canvasHeight = Math.max(16, contentBottom - contentTop - CANVAS_HEADER_H - LABEL_INSET);
        int columns = faceView == FaceView.ONE ? 1 : 4;
        int rows = faceView == FaceView.ONE ? 1 : 3;
        int cell = MathUtil.clamp(Math.min(canvasWidth / (columns * WaypointPaint.SIZE),
                        canvasHeight / (rows * WaypointPaint.SIZE)), 1, MAX_CELL);
        int gridWidth = columns * WaypointPaint.SIZE * cell;
        int gridHeight = rows * WaypointPaint.SIZE * cell;
        int gridLeft = canvasLeft + Math.max(LABEL_INSET, (canvasRight - canvasLeft - gridWidth) / 2);
        int gridTop = contentTop + CANVAS_HEADER_H + Math.max(0,
                (contentBottom - contentTop - CANVAS_HEADER_H - gridHeight) / 2);
        return new Layout(contentTop, contentBottom, paletteX, paletteW, paletteColumns, swatchesY,
                editColorY, toolY, faceViewY, canvasLeft, canvasRight,
                gridLeft, gridTop, cell, previewX, previewY, previewSize);
    }

    /** Wide enough for the translated button and section labels, within limits. */
    private int paletteWidth() {
        int widest = 0;
        for (String key : List.of("waypointer.screen.painter.colors", "waypointer.screen.painter.tool.brush",
                "waypointer.screen.painter.tool.fill", "waypointer.screen.painter.face_view.one",
                "waypointer.screen.painter.face_view.all")) {
            widest = Math.max(widest, font.width(Component.translatable(key)) + FOOTER_LABEL_PAD);
        }
        return MathUtil.clampLowWins(widest, PALETTE_MIN_W, Math.min(PALETTE_MAX_W, width / 4));
    }

    /**
     * The paint the painter opens with: the scope's own or inherited paint with that paint's own
     * palette, or a blank paint in the last applied palette. Reads only; nothing is saved until Apply.
     */
    static WaypointPaint initialPaint(WaypointerConfig config, PaintScope scope) {
        WaypointPaint shown = scope.shownPaint(config);
        return shown != null ? shown : new WaypointPaint(
                config.waypointPainterPalette(), new byte[WaypointPaint.PIXEL_COUNT]);
    }

    private record PaintCell(WaypointPaint.Face face, int x, int y) {}

    private record Layout(int contentTop, int contentBottom, int paletteX, int paletteW,
                          int paletteColumns, int swatchesY, int editColorY, int toolY, int faceViewY,
                          int canvasLeft, int canvasRight,
                          int gridLeft, int gridTop, int cell,
                          int previewX, int previewY, int previewSize) {}

    private final class PaletteButton extends AbstractButton {
        private final int slot;

        private PaletteButton(int x, int y, int width, int height, int slot) {
            super(x, y, width, height, Component.translatable(
                    "waypointer.screen.painter.palette.narration", slot + 1));
            this.slot = slot;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            selectedPalette = slot;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int border = selectedPalette == slot ? ACCENT
                    : isHoveredOrFocused() ? HOVER_OUTLINE : BORDER;
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), border);
            g.fill(getX() + 2, getY() + 2,
                    getX() + getWidth() - 2, getY() + getHeight() - 2,
                    0xFF000000 | palette[slot]);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private final class CanvasButton extends AbstractButton {
        private CanvasButton(int x, int y, int width, int height) {
            super(x, y, width, height, Component.translatable(
                    "waypointer.screen.painter.canvas.narration"));
        }

        @Override
        public void onPress(InputWithModifiers input) {
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
