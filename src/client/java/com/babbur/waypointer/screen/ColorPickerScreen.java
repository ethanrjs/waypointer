package com.babbur.waypointer.screen;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.util.HexColor;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntConsumer;

import static com.babbur.waypointer.compat.InputCompat.MOUSE_BUTTON_LEFT;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.opticalTextY;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;

public final class ColorPickerScreen extends Screen {

    private static final int PANEL_W = 280;
    private static final int PANEL_H = 252;
    private static final int PANEL_H_WITH_OPTION = 280;
    private static final int TITLE_H = 32;
    private static final int SV_SIZE = 140;
    private static final int HUE_W = 18;
    private static final int SWATCH_SIZE = 48;
    private static final int FOOTER_BUTTON_MIN_W = 70;
    private static final int FOOTER_LABEL_PAD = 16;
    private static final int HEX_MAX_LENGTH = 7;
    private static final int MARKER_DARK = 0xFF000000;
    private static final int MARKER_LIGHT = 0xFFFFFFFF;

    private static final AtomicLong INSTANCE_SEQ = new AtomicLong();

    private enum Drag { NONE, SV, HUE }

    private final Screen parent;
    private final Component pickerTitle;
    private final IntConsumer onPicked;
    private final WaypointColorPickerState waypointState;
    private final ColorPickerModel color;

    private EditBox hexBox;
    /** True while the screen writes the hex box itself, so its responder does not feed back. */
    private boolean syncingHex;
    private int panelX;
    private int panelY;
    private int svX;
    private int svY;
    private int hueX;
    private int hueY;
    private int swatchX;
    private int swatchY;
    private Drag drag = Drag.NONE;

    private DynamicTexture svTex;
    private DynamicTexture hueTex;
    private Identifier svTexId;
    private Identifier hueTexId;
    private float svTexBakedHue = -1f;

    public ColorPickerScreen(Screen parent, String title, int initialRgb, IntConsumer onPicked) {
        this(parent, Component.literal(title), initialRgb, onPicked);
    }

    public ColorPickerScreen(Screen parent, Component title, int initialRgb, IntConsumer onPicked) {
        this(parent, title, initialRgb, onPicked, null);
    }

    private ColorPickerScreen(Screen parent, Component title, int initialRgb,
                              IntConsumer onPicked, WaypointColorPickerState waypointState) {
        super(title);
        this.parent = parent;
        this.pickerTitle = title;
        this.onPicked = onPicked;
        this.waypointState = waypointState;
        this.color = new ColorPickerModel(initialRgb);
    }

    public static void open(Screen parent, String title, int initialRgb, IntConsumer onPicked) {
        open(parent, Component.literal(title), initialRgb, onPicked);
    }

    public static void open(Screen parent, Component title, int initialRgb, IntConsumer onPicked) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new ColorPickerScreen(parent, title, initialRgb, onPicked));
    }

    static void openWaypoint(Screen parent, Component title, int initialRgb,
                             WaypointColorPickerState state, IntConsumer onPicked) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new ColorPickerScreen(parent, title, initialRgb, onPicked, state));
    }

    @Override
    protected void init() {
        int panelH = panelHeight();
        panelX = (width - PANEL_W) / 2;
        panelY = (height - panelH) / 2;

        svX = panelX + PAD_OUTER;
        svY = panelY + TITLE_H;
        hueX = svX + SV_SIZE + GAP;
        hueY = svY;
        swatchX = hueX + HUE_W + GAP;
        swatchY = svY;

        int hexY = svY + SV_SIZE + GAP;
        hexBox = new EditBox(font, svX, hexY, SV_SIZE, BTN_H,
                Component.translatable("waypointer.screen.color_picker.hex"));
        hexBox.setMaxLength(HEX_MAX_LENGTH);
        syncHex();
        hexBox.setResponder(this::onHexTyped);
        addRenderableWidget(hexBox);

        if (showsApplyToSubwaypoints()) {
            int optionY = hexY + BTN_H + GAP_TIGHT;
            addRenderableWidget(styledCheckbox(
                    svX, optionY, BTN_H,
                    Component.translatable("waypointer.screen.color_picker.apply_to_subwaypoints"),
                    waypointState.applyToSubwaypoints(),
                    waypointState::setApplyToSubwaypoints,
                    Tooltip.create(Component.translatable(
                            "waypointer.screen.color_picker.apply_to_subwaypoints.tooltip"))));
        }

        Component cancelLabel = Component.translatable("gui.cancel");
        Component saveLabel = Component.translatable("waypointer.screen.color_picker.save");
        int buttonW = Math.max(FOOTER_BUTTON_MIN_W, Math.max(font.width(cancelLabel), font.width(saveLabel))
                + FOOTER_LABEL_PAD);
        buttonW = Math.min(buttonW, (PANEL_W - PAD_OUTER * 2 - GAP) / 2);
        int footerY = panelY + panelH - BTN_H - PAD_OUTER;
        int right = panelX + PANEL_W - PAD_OUTER;
        addRenderableWidget(styledButton(right - buttonW * 2 - GAP, footerY, buttonW, BTN_H,
                cancelLabel, b -> onClose(), null));
        addRenderableWidget(styledButton(right - buttonW, footerY, buttonW, BTN_H, saveLabel, b -> {
            onPicked.accept(color.rgb());
            onClose();
        }, null));

        ensureTextures();
    }

    private void onHexTyped(String text) {
        if (syncingHex) return;
        HexColor.parseRgb(text).ifPresent(color::setRgb);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + PANEL_W, panelY + panelHeight());
        g.text(font, TextFit.ellipsize(font, pickerTitle.getString(), PANEL_W - PAD_OUTER * 2),
                panelX + PAD_OUTER, panelY + PAD_OUTER, TEXT, false);

        drawSvSquare(g);
        drawHueSlider(g);
        drawSwatch(g);

        if (showsApplyToSubwaypoints()) {
            int labelX = svX + BTN_H + GAP_TIGHT;
            int labelY = opticalTextY(svY + SV_SIZE + GAP + BTN_H + GAP_TIGHT, BTN_H);
            String label = Component.translatable("waypointer.screen.color_picker.apply_to_subwaypoints").getString();
            g.text(font, TextFit.ellipsize(font, label, panelX + PANEL_W - PAD_OUTER - labelX),
                    labelX, labelY, TEXT, false);
        }

        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    static int panelHeight(boolean showApplyToSubwaypoints) {
        return showApplyToSubwaypoints ? PANEL_H_WITH_OPTION : PANEL_H;
    }

    private int panelHeight() {
        return panelHeight(showsApplyToSubwaypoints());
    }

    private boolean showsApplyToSubwaypoints() {
        return waypointState != null && waypointState.applyToSubwaypointsVisible();
    }

    private void drawSvSquare(GuiGraphicsExtractor g) {
        if (svTex == null) return;
        if (Math.abs(color.hue() - svTexBakedHue) > 0.01f) {
            bakeSvTexture(color.hue());
            svTexBakedHue = color.hue();
        }
        g.blit(RenderPipelines.GUI_TEXTURED, svTexId, svX, svY, 0f, 0f, SV_SIZE, SV_SIZE, SV_SIZE, SV_SIZE);

        int mx = svX + Math.round(color.saturation() * (SV_SIZE - 1));
        int my = svY + Math.round((1f - color.value()) * (SV_SIZE - 1));
        g.fill(mx - 4, my, mx + 5, my + 1, MARKER_DARK);
        g.fill(mx, my - 4, mx + 1, my + 5, MARKER_DARK);
        g.fill(mx - 3, my, mx + 4, my + 1, MARKER_LIGHT);
        g.fill(mx, my - 3, mx + 1, my + 4, MARKER_LIGHT);
    }

    private void drawHueSlider(GuiGraphicsExtractor g) {
        if (hueTex == null) return;
        g.blit(RenderPipelines.GUI_TEXTURED, hueTexId, hueX, hueY, 0f, 0f, HUE_W, SV_SIZE, HUE_W, SV_SIZE);

        int hy = hueY + Math.round(color.hue() / 360f * (SV_SIZE - 1));
        g.fill(hueX - 2, hy, hueX + HUE_W + 2, hy + 1, MARKER_DARK);
        g.fill(hueX - 2, hy + 1, hueX + HUE_W + 2, hy + 2, MARKER_LIGHT);
    }

    private void drawSwatch(GuiGraphicsExtractor g) {
        g.fill(swatchX - 1, swatchY - 1, swatchX + SWATCH_SIZE + 1, swatchY + SWATCH_SIZE + 1, MARKER_DARK);
        g.fill(swatchX, swatchY, swatchX + SWATCH_SIZE, swatchY + SWATCH_SIZE, 0xFF000000 | color.rgb());
        g.text(font, color.hex(), swatchX, swatchY + SWATCH_SIZE + GAP_TIGHT, TEXT_DIM, false);
    }

    private void ensureTextures() {
        if (svTex != null && hueTex != null) return;

        long seq = INSTANCE_SEQ.incrementAndGet();
        svTexId = Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "picker_sv_" + seq);
        hueTexId = Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "picker_hue_" + seq);

        svTex = new DynamicTexture(() -> "waypointer_picker_sv", SV_SIZE, SV_SIZE, false);
        hueTex = new DynamicTexture(() -> "waypointer_picker_hue", HUE_W, SV_SIZE, false);

        minecraft.getTextureManager().register(svTexId, svTex);
        minecraft.getTextureManager().register(hueTexId, hueTex);

        bakeHueTexture();
        bakeSvTexture(color.hue());
        svTexBakedHue = color.hue();
    }

    private void bakeSvTexture(float h) {
        NativeImage img = svTex.getPixels();
        if (img == null) return;
        for (int py = 0; py < SV_SIZE; py++) {
            float v = 1f - (float) py / (SV_SIZE - 1);
            for (int px = 0; px < SV_SIZE; px++) {
                float s = (float) px / (SV_SIZE - 1);
                img.setPixelABGR(px, py, opaqueAbgr(ColorPickerModel.hsvToRgb(h, s, v)));
            }
        }
        svTex.upload();
    }

    private void bakeHueTexture() {
        NativeImage img = hueTex.getPixels();
        if (img == null) return;
        for (int py = 0; py < SV_SIZE; py++) {
            float h = 360f * py / (SV_SIZE - 1);
            int abgr = opaqueAbgr(ColorPickerModel.hsvToRgb(h, 1f, 1f));
            for (int px = 0; px < HUE_W; px++) {
                img.setPixelABGR(px, py, abgr);
            }
        }
        hueTex.upload();
    }

    private static int opaqueAbgr(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return 0xFF000000 | (b << 16) | (g << 8) | r;
    }

    @Override
    public void removed() {
        if (svTexId != null) minecraft.getTextureManager().release(svTexId);
        if (hueTexId != null) minecraft.getTextureManager().release(hueTexId);
        svTex = null;
        hueTex = null;
        svTexId = null;
        hueTexId = null;
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        if (event.button() == MOUSE_BUTTON_LEFT) {
            if (Rect.contains(svX, svY, SV_SIZE, SV_SIZE, mx, my)) {
                drag = Drag.SV;
                updateSv(mx, my);
                return true;
            }
            if (Rect.contains(hueX, hueY, HUE_W, SV_SIZE, mx, my)) {
                drag = Drag.HUE;
                updateHue(my);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        switch (drag) {
            case SV -> updateSv(event.x(), event.y());
            case HUE -> updateHue(event.y());
            case NONE -> {
                return super.mouseDragged(event, dx, dy);
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        drag = Drag.NONE;
        return super.mouseReleased(event);
    }

    private void updateSv(double mx, double my) {
        color.setSaturationValue((float) ((mx - svX) / (SV_SIZE - 1)), 1f - (float) ((my - svY) / (SV_SIZE - 1)));
        syncHex();
    }

    private void updateHue(double my) {
        color.setHue(360f * (float) ((my - hueY) / (SV_SIZE - 1)));
        syncHex();
    }

    /** Writes the current colour into the hex box without feeding it back into the sliders. */
    private void syncHex() {
        if (hexBox == null) return;
        syncingHex = true;
        try {
            hexBox.setValue(color.hex());
        } finally {
            syncingHex = false;
        }
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }
}
