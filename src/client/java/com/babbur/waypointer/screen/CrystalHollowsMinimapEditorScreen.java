package com.babbur.waypointer.screen;

import com.babbur.waypointer.crystal.CrystalHollowsTracker;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.crystal.CrystalHollowsMinimap;
import com.babbur.waypointer.crystal.CrystalHollowsMinimapLayout;
import com.babbur.waypointer.crystal.StructureSighting;
import com.babbur.waypointer.screen.ui.Modifiers;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Theme;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_EQUAL;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_ADD;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_SUBTRACT;
import static com.babbur.waypointer.compat.InputCompat.KEY_LEFT;
import static com.babbur.waypointer.compat.InputCompat.KEY_MINUS;
import static com.babbur.waypointer.compat.InputCompat.KEY_RIGHT;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;
import static com.babbur.waypointer.compat.InputCompat.MOUSE_BUTTON_LEFT;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.drawDragOutline;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

public final class CrystalHollowsMinimapEditorScreen extends Screen {
    private static final double DEFAULT_SCALE = 1.0;
    private static final int BUTTON_MAX_W = 100;
    private static final int SCREEN_INSET = 8;
    private static final int FOOTER_MARGIN = 6;
    /** Space the map keeps clear of the screen edges, horizontally and (with the footer) vertically. */
    private static final int MAP_INSET_X = 16;
    private static final int MAP_INSET_Y = 44;
    private static final int SNAP_DISTANCE = 8;
    private static final int KEY_STEP = 1;
    private static final int KEY_STEP_FAST = 10;
    private static final int LABEL_BACKGROUND = Theme.withAlpha(Theme.OVERLAY, 0xB0);
    private static final int SNAP_GUIDE = Theme.withAlpha(ACCENT, 0x90);
    private static final int SCRIM = 0x60000000;

    private final Screen parent;
    private final WaypointerConfig config;
    /** Null in previews without a live Crystal Hollows tracker. */
    private final CrystalHollowsTracker tracker;
    private double scale;
    private double positionX;
    private double positionY;
    private boolean customPosition;
    private boolean dragging;
    private double grabX;
    private double grabY;
    private MapHandle handle;

    public CrystalHollowsMinimapEditorScreen(Screen parent, WaypointerConfig config, CrystalHollowsTracker tracker) {
        super(text("title"));
        this.parent = parent;
        this.config = config;
        this.tracker = tracker;
        scale = config.minimapScale();
        customPosition = config.minimapCustomPosition();
        positionX = config.minimapPositionX();
        positionY = config.minimapPositionY();
    }

    @Override
    protected void init() {
        dragging = false;
        handle = addRenderableWidget(new MapHandle());
        updateHandle();
        int buttonWidth = Math.min(BUTTON_MAX_W, (width - MAP_INSET_X * 2) / 3);
        int left = (width - buttonWidth * 3 - GAP * 2) / 2;
        int footer = height - BTN_H - FOOTER_MARGIN;
        addRenderableWidget(styledButton(left, footer, buttonWidth, BTN_H, text("reset"), b -> reset(), null));
        addRenderableWidget(styledButton(left + buttonWidth + GAP, footer, buttonWidth, BTN_H,
                Component.translatable("gui.cancel"), b -> onClose(), null));
        addRenderableWidget(styledButton(left + (buttonWidth + GAP) * 2, footer, buttonWidth, BTN_H,
                text("save"), b -> save(), null));
        setInitialFocus(handle);
    }

    /** Back to the default size at the corner chosen in settings, dropping any dragged position. */
    private void reset() {
        scale = DEFAULT_SCALE;
        positionX = 0;
        positionY = 0;
        customPosition = false;
        updateHandle();
    }

    private StructureSighting target() {
        return tracker != null && tracker.active() ? tracker.compassNavigationTarget() : null;
    }

    private CrystalHollowsMinimapLayout layout() {
        return CrystalHollowsMinimapLayout.fit(width, height, config.crystalHollowsMinimapSize(),
                config.crystalHollowsMinimapCorner(), target() != null, scale,
                customPosition, positionX, positionY);
    }

    private CrystalHollowsMinimapLayout updateHandle() {
        var layout = layout();
        handle.visible = layout != null;
        if (layout == null) return null;
        handle.setX(layout.x());
        handle.setY(layout.y());
        handle.setWidth(layout.width());
        handle.setHeight(layout.height());
        return layout;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, Surfaces.translucent(SCRIM));
        var layout = updateHandle();
        if (layout != null) {
            var player = minecraft.player;
            boolean live = tracker != null && tracker.active() && player != null;
            CrystalHollowsMinimap.draw(graphics, layout,
                    live ? player.getX() : 0, live ? player.getY() : 100,
                    live ? player.getZ() : 0, live ? player.getYRot() : 0,
                    live && tracker.lobby() != null ? tracker.lobby().sightings().stream()
                            .filter(tracker::detectionEnabled).toList() : List.of(),
                    live ? target() : null, config.crystalHollowsMinimapLabels(),
                    config.crystalHollowsShowRoughMarkers());
            drawDragOutline(graphics, layout.x() - 2, layout.y() - 2,
                    layout.x() + layout.width() + 2, layout.y() + layout.height() + 2,
                    dragging || handle.isHoveredOrFocused() ? ACCENT : BORDER, false);
            if (dragging && !Modifiers.shiftDown()) drawSnapGuides(graphics, layout);
            if (!live) centeredText(graphics, text("sample"), 33, TEXT_MUTED);
        }
        centeredText(graphics, getTitle(), SCREEN_INSET, TEXT);
        centeredText(graphics, text("instructions"), height - 54, TEXT_DIM);
        centeredText(graphics, Component.translatable("waypointer.minimap.editor.scale",
                String.format(Locale.ROOT, "%.2f", scale)), height - 41, ACCENT);
        super.extractRenderState(graphics, mouseX, mouseY, partial);
    }

    private void centeredText(GuiGraphicsExtractor graphics, Component text, int y, int color) {
        String label = TextFit.ellipsize(font, text.getString(), Math.max(0, width - SCREEN_INSET * 2));
        int textWidth = font.width(label);
        int x = (width - textWidth) / 2;
        graphics.fill(x - 3, y - 2, x + textWidth + 3, y + font.lineHeight + 1, LABEL_BACKGROUND);
        graphics.text(font, label, x, y, color, false);
    }

    private void drawSnapGuides(GuiGraphicsExtractor graphics, CrystalHollowsMinimapLayout layout) {
        int snapX = snappedAnchor(positionX);
        int snapY = snappedAnchor(positionY);
        if (snapX >= 0) {
            int x = layout.x() + layout.width() * snapX / 2;
            graphics.fill(x, SCREEN_INSET, x + 1, height - MAP_INSET_Y + SCREEN_INSET, SNAP_GUIDE);
        }
        if (snapY >= 0) {
            int y = layout.y() + layout.height() * snapY / 2;
            graphics.fill(SCREEN_INSET, y, width - SCREEN_INSET, y + 1, SNAP_GUIDE);
        }
    }

    private static int snappedAnchor(double value) {
        for (int i = 0; i <= 2; i++) if (Math.abs(value - i / 2.0) < 1e-9) return i;
        return -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        updateHandle();
        if (event.button() == MOUSE_BUTTON_LEFT && handle.isMouseOver(event.x(), event.y())) {
            setFocused(handle);
            dragging = true;
            grabX = event.x() - handle.getX();
            grabY = event.y() - handle.getY();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging || event.button() != MOUSE_BUTTON_LEFT) return super.mouseDragged(event, dx, dy);
        moveTo(event.x() - grabX, event.y() - grabY, !event.hasShiftDown());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!dragging || event.button() != MOUSE_BUTTON_LEFT) return super.mouseReleased(event);
        moveTo(event.x() - grabX, event.y() - grabY, !event.hasShiftDown());
        dragging = false;
        return true;
    }

    private void moveTo(double x, double y, boolean snap) {
        var layout = layout();
        if (layout == null) return;
        int availableX = Math.max(0, width - layout.width() - MAP_INSET_X);
        int availableY = Math.max(0, height - layout.height() - MAP_INSET_Y);
        positionX = snapPosition(CrystalHollowsMinimapLayout.normalizeX(width, layout.width(), x), availableX, snap);
        positionY = snapPosition(CrystalHollowsMinimapLayout.normalizeY(height, layout.height(), y), availableY, snap);
        customPosition = true;
        updateHandle();
    }

    static double snapPosition(double normalized, int available, boolean snap) {
        double value = Math.clamp(normalized, 0, 1);
        double nearest = Math.round(value * 2) / 2.0;
        return snap && Math.abs(nearest - value) * available <= SNAP_DISTANCE ? nearest : value;
    }

    static double scrolledScale(double scale, double scroll) {
        if (!Double.isFinite(scroll) || scroll == 0) return scale;
        return Math.clamp((Math.round(scale * 20) + Math.signum(scroll)) / 20.0, 0.5, 2);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (!handle.isMouseOver(mouseX, mouseY) || vertical == 0) {
            return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        }
        changeScale(vertical);
        if (dragging) {
            grabX = mouseX - handle.getX();
            grabY = mouseY - handle.getY();
        }
        return true;
    }

    private void changeScale(double scroll) {
        scale = scrolledScale(scale, scroll);
        updateHandle();
    }

    private void save() {
        config.setMinimapScale(scale);
        config.setMinimapPositionX(positionX);
        config.setMinimapPositionY(positionY);
        config.setMinimapCustomPosition(customPosition);
        onClose();
    }

    @Override
    public void onClose() { MinecraftCompat.setScreen(minecraft, parent); }

    @Override
    public boolean isPauseScreen() { return false; }

    private static Component text(String key) {
        return Component.translatable("waypointer.minimap.editor." + key);
    }

    private final class MapHandle extends AbstractWidget {
        MapHandle() { super(0, 0, 1, 1, text("instructions")); }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {}

        @Override
        public boolean keyPressed(KeyEvent event) {
            int step = event.hasShiftDown() ? KEY_STEP_FAST : KEY_STEP;
            switch (event.key()) {
                case KEY_LEFT -> moveTo(getX() - step, getY(), false);
                case KEY_RIGHT -> moveTo(getX() + step, getY(), false);
                case KEY_UP -> moveTo(getX(), getY() - step, false);
                case KEY_DOWN -> moveTo(getX(), getY() + step, false);
                case KEY_EQUAL, KEY_KP_ADD -> changeScale(1);
                case KEY_MINUS, KEY_KP_SUBTRACT -> changeScale(-1);
                default -> { return false; }
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }
}
