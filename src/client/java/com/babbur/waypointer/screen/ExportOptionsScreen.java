package com.babbur.waypointer.screen;

import com.babbur.waypointer.codec.WaypointExportCodec;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.screen.ui.Surfaces;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;

final class ExportOptionsScreen extends CheckboxListDialog {

    private static final int PANEL_MAX_W = 400;
    private static final int HEADER_H = 28;
    private static final int DONE_MIN_W = 70;
    private static final int BUTTON_LABEL_PAD = 18;
    private static final int ENTRY_MIN_H = 18;
    private static final int ENTRY_MAX_H = 22;

    enum Option {
        NAMES(WaypointExportCodec.Target::supportsNames,
                WaypointerConfig::exportIncludeNames, WaypointerConfig::setExportIncludeNames),
        COLORS(WaypointExportCodec.Target::supportsColors,
                WaypointerConfig::exportIncludeColors, WaypointerConfig::setExportIncludeColors),
        ZONE(WaypointExportCodec.Target::supportsIslandChoice,
                WaypointerConfig::exportIncludeZone, WaypointerConfig::setExportIncludeZone),
        RADII(WaypointExportCodec.Target::supportsRadii,
                WaypointerConfig::exportIncludeRadii, WaypointerConfig::setExportIncludeRadii),
        WAYPOINT_FLAGS(WaypointExportCodec.Target::supportsWaypointFlags,
                WaypointerConfig::exportIncludeWaypointFlags, WaypointerConfig::setExportIncludeWaypointFlags),
        GROUP_META(WaypointExportCodec.Target::supportsGroupMeta,
                WaypointerConfig::exportIncludeGroupMeta, WaypointerConfig::setExportIncludeGroupMeta);

        private final Predicate<WaypointExportCodec.Target> supported;
        private final Predicate<WaypointerConfig> included;
        private final BiConsumer<WaypointerConfig, Boolean> setIncluded;

        Option(Predicate<WaypointExportCodec.Target> supported,
               Predicate<WaypointerConfig> included,
               BiConsumer<WaypointerConfig, Boolean> setIncluded) {
            this.supported = supported;
            this.included = included;
            this.setIncluded = setIncluded;
        }

        String key(String suffix) {
            return "waypointer.screen.export.toggle." + name().toLowerCase(Locale.ROOT) + "." + suffix;
        }
    }

    private final WaypointerConfig config;
    private final WaypointExportCodec.Target target;
    private final boolean subwaypointsForceFlags;
    private final Runnable onDone;
    private final List<Option> options = List.of(Option.values());

    ExportOptionsScreen(Screen parent, WaypointerConfig config, WaypointExportCodec.Target target,
                        boolean subwaypointsForceFlags, Runnable onDone) {
        super(Component.translatable("waypointer.screen.export.options.title"), parent);
        this.config = config;
        this.target = target;
        this.subwaypointsForceFlags = subwaypointsForceFlags;
        this.onDone = onDone;
    }

    static boolean editable(Option option, WaypointExportCodec.Target target, boolean subwaypointsForceFlags) {
        if (!option.supported.test(target)) return false;
        return option != Option.WAYPOINT_FLAGS || !subwaypointsForceFlags;
    }

    static boolean shownIncluded(Option option, WaypointerConfig config, boolean subwaypointsForceFlags) {
        return option.included.test(config)
                || (option == Option.WAYPOINT_FLAGS && subwaypointsForceFlags);
    }

    @Override
    protected void init() {
        layoutPanel(options.size(), PANEL_MAX_W, HEADER_H, GAP_TIGHT + GAP_SECTION, ENTRY_MIN_H, ENTRY_MAX_H);

        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            int checkboxY = rowY(i) + Math.max(0, (entryH - CHECKBOX_SIZE) / 2);
            GuiTokens.StyledCheckbox checkbox = styledCheckbox(
                    panelX + GAP_SECTION, checkboxY, CHECKBOX_SIZE,
                    Component.translatable(option.key("label")),
                    shownIncluded(option, config, subwaypointsForceFlags),
                    selected -> option.setIncluded.accept(config, selected),
                    unavailableReason(option));
            checkbox.active = editable(option, target, subwaypointsForceFlags);
            addRowCheckbox(checkbox);
        }

        Component doneLabel = Component.translatable("gui.done");
        int doneW = Math.max(DONE_MIN_W, font.width(doneLabel) + BUTTON_LABEL_PAD);
        Button done = styledButton(panelX + panelW - GAP_SECTION - doneW, panelY + panelH - BTN_H - GAP,
                doneW, BTN_H, doneLabel, ignored -> onClose(), null);
        addRenderableWidget(done);
    }

    private Tooltip unavailableReason(Option option) {
        if (!option.supported.test(target)) {
            return Tooltip.create(Component.translatable(option.key("unsupported"), target.displayName()));
        }
        if (option == Option.WAYPOINT_FLAGS && subwaypointsForceFlags) {
            return Tooltip.create(Component.translatable(option.key("forced")));
        }
        return null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        drawFrame(g);
        for (int i = 0; i < options.size(); i++) {
            boolean editable = rowCheckbox(i).active;
            g.text(font, Component.translatable(options.get(i).key("label")), textX(),
                    rowY(i) + (entryH - font.lineHeight + 1) / 2, editable ? TEXT : TEXT_MUTED, false);
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    @Override
    public void onClose() {
        super.onClose();
        onDone.run();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }
}
