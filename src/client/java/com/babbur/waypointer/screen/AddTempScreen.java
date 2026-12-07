package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.placement.PlayerWaypointPlacement;
import com.babbur.waypointer.screen.ui.Surfaces;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import java.util.OptionalInt;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

public final class AddTempScreen extends Screen {

    private static final int PANEL_W = 280;
    private static final int PANEL_H = 168;
    private static final int FIRST_ROW_Y = 32;
    private static final int UNUSED_NOTE_INSET = 6;
    private static final int FOOTER_BUTTON_W = 70;
    private static final int MAX_DURATION_SEC = 24 * 60 * 60;
    private static final int MAX_DURATION_DIGITS = 5;

    /** The temporary modes this screen offers, in the order the mode button cycles through them. */
    enum TempMode {
        TIME(com.babbur.waypointer.core.TempMode.TIME, "waypointer.temp_mode.time"),
        UNTIL_REACHED(com.babbur.waypointer.core.TempMode.UNTIL_REACHED, "waypointer.temp_mode.reach"),
        UNTIL_LEAVE(com.babbur.waypointer.core.TempMode.UNTIL_LEAVE, "waypointer.temp_mode.leave");

        final com.babbur.waypointer.core.TempMode waypointMode;
        final String labelKey;

        TempMode(com.babbur.waypointer.core.TempMode waypointMode, String labelKey) {
            this.waypointMode = waypointMode;
            this.labelKey = labelKey;
        }

        static TempMode of(com.babbur.waypointer.core.TempMode waypointMode) {
            var normalized = com.babbur.waypointer.core.TempMode.temporaryOrDefault(waypointMode);
            for (TempMode mode : values()) {
                if (mode.waypointMode == normalized) return mode;
            }
            return UNTIL_REACHED;
        }

        TempMode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        boolean usesDuration() {
            return this == TIME;
        }
    }

    private final Screen parent;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;

    private TempMode mode;
    private final int initialDurationSec;
    private Button modeBtn;
    private Button addBtn;
    private EditBox durationBox;
    private int panelX;
    private int panelY;

    public AddTempScreen(Screen parent, ActiveGroupManager manager, WaypointerConfig config) {
        super(Component.translatable("waypointer.screen.add_temp.title"));
        this.parent = parent;
        this.manager = manager;
        this.config = config;
        this.mode = TempMode.of(config.defaultTempMode());
        this.initialDurationSec = MathUtil.clamp(config.tempDefaultDurationSec(), 1, MAX_DURATION_SEC);
    }

    public static void open(Screen parent, ActiveGroupManager manager, WaypointerConfig config) {
        MinecraftCompat.setScreen(Minecraft.getInstance(), new AddTempScreen(parent, manager, config));
    }

    @Override
    protected void init() {
        String typedDuration = durationBox == null ? String.valueOf(initialDurationSec) : durationBox.getValue();
        panelX = (width - PANEL_W) / 2;
        panelY = (height - PANEL_H) / 2;

        int inner = panelX + PAD_OUTER;
        int fieldW = PANEL_W - PAD_OUTER * 2;
        int y = panelY + FIRST_ROW_Y;

        modeBtn = addRenderableWidget(styledButton(inner, y, fieldW, BTN_H, modeLabel(),
                button -> cycleMode(), null));
        y += BTN_H + GAP;

        durationBox = new EditBox(font, inner, y, fieldW, BTN_H,
                Component.translatable("waypointer.screen.add_temp.duration"));
        durationBox.setMaxLength(MAX_DURATION_DIGITS);
        durationBox.setValue(typedDuration);
        durationBox.setResponder(value -> updateDurationValidity());
        addRenderableWidget(durationBox);

        int footerY = panelY + PANEL_H - BTN_H - PAD_OUTER;
        int addX = panelX + PANEL_W - PAD_OUTER - FOOTER_BUTTON_W;
        addRenderableWidget(styledButton(addX - GAP - FOOTER_BUTTON_W, footerY, FOOTER_BUTTON_W, BTN_H,
                Component.translatable("gui.cancel"), button -> onClose(), null));
        addBtn = addRenderableWidget(styledButton(addX, footerY, FOOTER_BUTTON_W, BTN_H,
                Component.translatable("waypointer.screen.add_temp.add"), button -> createAndClose(), null));
        updateDurationVisibility();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + PANEL_W, panelY + PANEL_H);
        g.text(font, getTitle(), panelX + PAD_OUTER, panelY + PAD_OUTER, TEXT, false);

        super.extractRenderState(g, mouseX, mouseY, partial);
        if (!mode.usesDuration()) {
            g.text(font, Component.translatable("waypointer.screen.add_temp.duration.unused",
                            Component.translatable(mode.labelKey)),
                    panelX + PAD_OUTER, panelY + FIRST_ROW_Y + UNUSED_NOTE_INSET + BTN_H + GAP,
                    TEXT_DIM, false);
        }
    }

    private void cycleMode() {
        mode = mode.next();
        modeBtn.setMessage(modeLabel());
        updateDurationVisibility();
    }

    private Component modeLabel() {
        return Component.translatable("waypointer.screen.add_temp.mode", Component.translatable(mode.labelKey));
    }

    /** The duration typed, or empty when it is not a whole number of seconds in range. */
    static OptionalInt parseDurationSeconds(String rawValue) {
        if (rawValue == null) return OptionalInt.empty();
        try {
            int parsed = Integer.parseInt(rawValue.trim());
            return parsed >= 1 && parsed <= MAX_DURATION_SEC ? OptionalInt.of(parsed) : OptionalInt.empty();
        } catch (NumberFormatException ignored) {
            return OptionalInt.empty();
        }
    }

    private void updateDurationVisibility() {
        durationBox.active = mode.usesDuration();
        durationBox.visible = mode.usesDuration();
        updateDurationValidity();
    }

    /** An invalid duration is shown in red and blocks Add; it is never silently replaced. */
    private void updateDurationValidity() {
        boolean valid = parseDurationSeconds(durationBox.getValue()).isPresent();
        durationBox.setTextColor(valid ? TEXT : DANGER);
        addBtn.active = valid || !mode.usesDuration();
    }

    private void createAndClose() {
        OptionalInt duration = parseDurationSeconds(durationBox.getValue());
        if (mode.usesDuration() && duration.isEmpty()) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            onClose();
            return;
        }

        long expiresAt = mode.usesDuration()
                ? System.currentTimeMillis() + (long) duration.getAsInt() * 1_000L
                : 0L;

        PlayerWaypointPlacement.BlockPosition pos = PlayerWaypointPlacement.fromPlayer(
                p.getX(), p.getY(), p.getZ(), config);
        Waypoint base = Waypoint.at(pos.x(), pos.y(), pos.z());
        WaypointGroup target = manager.getOrCreateTempGroup();
        target.add(base.withTemp(mode.waypointMode, expiresAt));
        if (config.focusTempWaypoints()) {
            manager.focusTempWaypoint(target, target.size() - 1);
        }
        manager.fireTransientDataChanged();

        config.setTempDefaultMode(mode.waypointMode.code());
        if (mode.usesDuration()) config.setTempDefaultDurationSec(duration.getAsInt());

        onClose();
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
