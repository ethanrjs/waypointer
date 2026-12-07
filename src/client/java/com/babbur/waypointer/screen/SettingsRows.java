package com.babbur.waypointer.screen;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.screen.settings.RecentSettings;
import com.babbur.waypointer.screen.settings.Setting;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.babbur.waypointer.screen.settings.SettingsPresets;
import com.babbur.waypointer.screen.settings.SettingsSearch;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;

/**
 * The settings screen's rows: which settings a category, search, Recent or Changed page shows, and
 * the control each row gets. The screen draws them, scrolls them and routes input to them.
 */
final class SettingsRows {
    static final int SETTING_ROW_PITCH = 24;
    static final int CHECKBOX_SIZE = 20;
    static final int GROUP_CAPTION_H = 18;
    static final int CHILD_INDENT = 28;
    static final int CONTROL_RIGHT_INSET = 10;
    static final int MIN_CONTROL_W = 140;
    static final int BUTTON_TEXT_PADDING = 16;
    static final int DOT_AREA_W = 14;
    private static final int MIN_SETTING_LABEL_W = 40;

    private final SettingsScreenHost host;
    private final ClientServices services;
    /** The config the rows edit: the global one, or the appearance level's draft. */
    private final WaypointerConfig config;
    private final WaypointerConfig globalConfig;
    private final DungeonConfig dungeonConfig;
    private final AppearanceTarget target;
    private final SettingsBulkActions bulkActions;
    private final WaypointerConfig defaultsMain = new WaypointerConfig();
    private final DungeonConfig defaultsDungeon = new DungeonConfig();
    private final List<Row> rows = new ArrayList<>();
    private int contentHeight;
    private int controlWidth = MIN_CONTROL_W;
    private int actionClusterWidth;
    private WaypointerConfig inheritedSnapshot;

    SettingsRows(SettingsScreenHost host, ClientServices services, WaypointerConfig config,
                 WaypointerConfig globalConfig, DungeonConfig dungeonConfig, AppearanceTarget target,
                 SettingsBulkActions bulkActions) {
        this.host = host;
        this.services = services;
        this.config = config;
        this.globalConfig = globalConfig;
        this.dungeonConfig = dungeonConfig;
        this.target = target;
        this.bulkActions = bulkActions;
    }

    static final class Row {
        final Setting setting;
        final String caption;
        final boolean header;
        final boolean expanded;
        final boolean child;
        boolean lastChild;
        final int y;
        final int height;
        final List<WidgetSlot> widgets = new ArrayList<>();
        int controlLeft;
        String chip;
        String jumpTargetId;
        WidgetSlot dot;
        Supplier<Component> status;

        Row(Setting setting, String caption, boolean header, boolean expanded, boolean child,
            int y, int height) {
            this.setting = setting;
            this.caption = caption;
            this.header = header;
            this.expanded = expanded;
            this.child = child;
            this.y = y;
            this.height = height;
            this.controlLeft = Integer.MAX_VALUE;
        }
    }

    /** A row control and where it sits when the rows are not scrolled. */
    record WidgetSlot(AbstractWidget widget, int homeY) {}

    List<Row> all() {
        return rows;
    }

    boolean isEmpty() {
        return rows.isEmpty();
    }

    void clear() {
        rows.clear();
    }

    /** How tall the page is, in pixels; pages that are not rows (the update page) set it themselves. */
    int contentHeight() {
        return contentHeight;
    }

    void setContentHeight(int contentHeight) {
        this.contentHeight = contentHeight;
    }

    /** What the inherit dots of an appearance level go back to; null outside the appearance editor. */
    void setInheritedSnapshot(WaypointerConfig inheritedSnapshot) {
        this.inheritedSnapshot = inheritedSnapshot;
    }

    /** Sizes the controls for {@code layout}: as wide as their widest label, leaving room for labels. */
    void measure(SettingsScreen.Layout layout) {
        controlWidth = measuredControlWidth(layout);
        actionClusterWidth = measuredActionClusterWidth(layout);
    }

    Row bySettingId(String id) {
        if (id == null) return null;
        for (Row row : rows) {
            if (row.setting != null && row.setting.id().equals(id)) return row;
        }
        return null;
    }

    Row at(double my, SettingsScreen.Layout layout, int scrollOffset) {
        for (Row row : rows) {
            int rowTop = layout.rowsTop() + row.y - scrollOffset;
            if (my >= rowTop && my < rowTop + row.height) return row;
        }
        return null;
    }

    /** Where a row's label must end: before its reset dot and controls. */
    static int labelLimit(Row row, SettingsScreen.Layout layout) {
        int controlLeft = row.controlLeft == Integer.MAX_VALUE
                ? layout.mainRight() - CONTROL_RIGHT_INSET
                : row.controlLeft;
        return controlLeft - GAP_TIGHT - DOT_AREA_W;
    }

    /** Moves each control to its scrolled place, hides the ones out of view and greys out disabled ones. */
    void refreshStates(SettingsScreen.Layout layout, int scrollOffset) {
        for (Row row : rows) {
            int rowTop = layout.rowsTop() + row.y - scrollOffset;
            boolean inViewport = rowTop + row.height > layout.rowsTop() && rowTop < layout.bottom();
            // A hidden control takes no input, so its enabled state waits until it scrolls into view.
            boolean enabled = inViewport && (row.setting == null
                    || row.setting.isEnabled(config, dungeonConfig));
            for (WidgetSlot slot : row.widgets) {
                slot.widget().setY(slot.homeY() - scrollOffset);
                slot.widget().visible = inViewport;
                if (inViewport) slot.widget().active = enabled;
            }
            if (row.dot != null) {
                row.dot.widget().setY(row.dot.homeY() - scrollOffset);
                row.dot.widget().visible = inViewport && (target != null
                        ? target.scope().isSetHere(row.setting.id())
                        : row.setting.isModified(config, dungeonConfig, defaultsMain, defaultsDungeon));
            }
        }
    }

    void buildCategory(SettingsCatalog.Category category, SettingsScreen.Layout layout) {
        if (category == null) return;

        boolean bodyVisible = category.bodyVisibleWhen() == null
                || category.bodyVisibleWhen().test(config, dungeonConfig);

        int y = 0;
        boolean first = true;
        for (SettingsCatalog.Group group : category.groups()) {
            List<Setting> settings = visibleSettings(category, group, bodyVisible);
            if (settings.isEmpty()) continue;
            if (!first) y += GAP_SECTION;
            first = false;

            if (group.captioned()) {
                rows.add(new Row(null, SettingsText.groupCaption(category, group),
                        false, false, false, y, GROUP_CAPTION_H));
                y += GROUP_CAPTION_H;
            }

            boolean groupExpanded = group.childrenVisibleWhen() == null
                    || group.childrenVisibleWhen().test(config, dungeonConfig);
            for (int i = 0; i < settings.size(); i++) {
                Setting setting = settings.get(i);
                boolean isHeader = isHeaderRow(category, group, setting, i);
                boolean expanded = isHeader && headerExpanded(category, setting, bodyVisible, groupExpanded);
                boolean isChild = !isHeader && group.parentSettingId() != null;
                Row row = new Row(setting, null, isHeader, expanded, isChild, y, SETTING_ROW_PITCH);
                row.lastChild = isChild && i == settings.size() - 1;
                buildRowWidgets(row, layout);
                buildResetDot(row, layout);
                rows.add(row);
                y += SETTING_ROW_PITCH;
                y = addStatusRowFor(setting, y);
            }
        }
        contentHeight = y;
    }

    private int addStatusRowFor(Setting setting, int y) {
        Supplier<Component> status = switch (setting.id()) {
            case SettingsCatalog.ACTION_CONFIG_CODE -> bulkActions.configCodeStatus() == null
                    ? null
                    : bulkActions::configCodeStatus;
            default -> null;
        };
        if (status == null) return y;
        Row row = new Row(null, null, false, false, false, y, GROUP_CAPTION_H);
        row.status = status;
        rows.add(row);
        return y + GROUP_CAPTION_H;
    }

    void buildSearch(List<SettingsSearch.Match> matches, List<SettingsCatalog.Category> categories,
                     SettingsScreen.Layout layout) {
        int y = 0;
        for (SettingsSearch.Match match : matches) {
            SettingsCatalog.Category category = categoryById(categories, match.categoryId());
            y = addChippedRow(match.setting(),
                    category == null ? "" : SettingsText.categoryLabel(category), y, layout);
        }
        contentHeight = y;
    }

    /** The settings this appearance level sets itself. */
    void buildChanged(List<SettingsCatalog.Category> categories, SettingsScreen.Layout layout) {
        int y = 0;
        for (SettingsCatalog.Category category : categories) {
            for (SettingsCatalog.Group group : category.groups()) {
                for (Setting setting : group.settings()) {
                    if (target.scope().isSetHere(setting.id())) {
                        y = addChippedRow(setting, SettingsText.categoryLabel(category), y, layout);
                    }
                }
            }
        }
        contentHeight = y;
    }

    void buildRecent(List<SettingsCatalog.Category> categories, SettingsScreen.Layout layout) {
        int y = 0;
        for (String id : RecentSettings.mostRecentFirst()) {
            Setting setting = SettingsCatalog.byId(id);
            if (setting == null) continue;
            if (setting.kind() == Setting.Kind.ACTION || setting.kind() == Setting.Kind.HIDDEN) continue;
            if (setting.store() == Setting.Store.DUNGEON && dungeonConfig == null) continue;
            SettingsCatalog.Category home = categoryOf(categories, id);
            y = addChippedRow(setting, home == null ? "" : SettingsText.categoryLabel(home), y, layout);
        }
        contentHeight = y;
    }

    private int addChippedRow(Setting setting, String categoryLabel, int y, SettingsScreen.Layout layout) {
        Row row = new Row(setting, null, false, false, false, y, SETTING_ROW_PITCH);
        row.chip = categoryLabel.isEmpty() ? null : categoryLabel + " >";
        row.jumpTargetId = setting.id();
        buildRowWidgets(row, layout);
        buildResetDot(row, layout);
        rows.add(row);
        return y + SETTING_ROW_PITCH;
    }

    static SettingsCatalog.Category categoryById(List<SettingsCatalog.Category> categories, String id) {
        if (id == null) return null;
        for (SettingsCatalog.Category category : categories) {
            if (category.id().equals(id)) return category;
        }
        return null;
    }

    /** The category that lists {@code settingId}. */
    static SettingsCatalog.Category categoryOf(List<SettingsCatalog.Category> categories, String settingId) {
        for (SettingsCatalog.Category category : categories) {
            for (SettingsCatalog.Group group : category.groups()) {
                for (Setting setting : group.settings()) {
                    if (setting.id().equals(settingId)) return category;
                }
            }
        }
        return null;
    }

    private List<Setting> visibleSettings(SettingsCatalog.Category category,
                                          SettingsCatalog.Group group, boolean bodyVisible) {
        List<Setting> out = new ArrayList<>();
        boolean groupExpanded = group.childrenVisibleWhen() == null
                || group.childrenVisibleWhen().test(config, dungeonConfig);
        for (int i = 0; i < group.settings().size(); i++) {
            Setting setting = group.settings().get(i);
            if (setting.kind() == Setting.Kind.HIDDEN) continue;
            if (setting.store() == Setting.Store.DUNGEON && dungeonConfig == null) continue;
            boolean isMaster = setting.id().equals(category.masterSettingId());
            if (!bodyVisible && !isMaster) continue;
            boolean isGroupParent = group.parentSettingId() != null && i == 0;
            if (!isGroupParent && group.parentSettingId() != null && !groupExpanded) continue;
            out.add(setting);
        }
        return out;
    }

    private static boolean isHeaderRow(SettingsCatalog.Category category,
                                       SettingsCatalog.Group group, Setting setting, int index) {
        if (setting.id().equals(category.masterSettingId())) return true;
        return group.parentSettingId() != null && index == 0;
    }

    private static boolean headerExpanded(SettingsCatalog.Category category, Setting setting,
                                          boolean bodyVisible, boolean groupExpanded) {
        if (setting.id().equals(category.masterSettingId())) return bodyVisible;
        return groupExpanded;
    }

    private int measuredControlWidth(SettingsScreen.Layout layout) {
        int measured = MIN_CONTROL_W;
        measured = Math.max(measured, buttonWidth(
                Component.translatable("waypointer.screen.settings.color.pick")));
        for (Setting setting : SettingsCatalog.allSettings()) {
            for (int i = 0; i < setting.enumOptions().size(); i++) {
                measured = Math.max(measured, buttonWidth(SettingsText.enumOption(setting, i)));
            }
            if (setting.kind() == Setting.Kind.ACTION && setting.buttonKeys().size() == 1) {
                measured = Math.max(measured, buttonWidth(SettingsText.buttonLabel(setting)));
            }
        }

        int mainW = layout.mainRight() - CONTROL_RIGHT_INSET - layout.mainLeft() - GAP;
        int labelRoom = Math.max(MIN_SETTING_LABEL_W, mainW / 2);
        int available = mainW - DOT_AREA_W - GAP_TIGHT - labelRoom;
        return Math.min(measured, Math.max(60, available));
    }

    private int measuredActionClusterWidth(SettingsScreen.Layout layout) {
        int twoColumnCell = 60;
        for (String key : List.of(
                "waypointer.screen.settings.config.copy",
                "waypointer.screen.settings.config.import")) {
            twoColumnCell = Math.max(twoColumnCell, buttonWidth(Component.translatable(key)));
        }

        int threeColumnCell = 60;
        for (SettingsPresets.Preset preset : SettingsPresets.Preset.values()) {
            threeColumnCell = Math.max(threeColumnCell, buttonWidth(SettingsBulkActions.presetLabel(preset)));
        }

        int presets = SettingsPresets.Preset.values().length;
        int wanted = snapActionClusterWidthUp(Math.max(
                twoColumnCell * 2 + GAP,
                threeColumnCell * presets + GAP * (presets - 1)));
        int available = layout.mainRight() - CONTROL_RIGHT_INSET - layout.mainLeft() - GAP;
        return Math.min(wanted, snapActionClusterWidthDown(Math.max(64, available)));
    }

    private int buttonWidth(Component label) {
        return Math.max(60, host.font().width(label) + BUTTON_TEXT_PADDING);
    }

    private static int snapActionClusterWidthUp(int width) {
        return width + Math.floorMod(4 - width, 6);
    }

    private static int snapActionClusterWidthDown(int width) {
        return width - Math.floorMod(width - 4, 6);
    }

    static int actionGridButtonWidth(int clusterWidth, int columns) {
        if (columns < 1) throw new IllegalArgumentException("columns must be positive");
        return (clusterWidth - GAP * (columns - 1)) / columns;
    }

    static int actionGridButtonX(int controlRight, int clusterWidth, int columns, int column) {
        return controlRight - clusterWidth
                + column * (actionGridButtonWidth(clusterWidth, columns) + GAP);
    }

    private void buildRowWidgets(Row row, SettingsScreen.Layout layout) {
        Setting setting = row.setting;
        int controlRight = layout.mainRight() - CONTROL_RIGHT_INSET;
        int rowTop = layout.rowsTop() + row.y;

        switch (setting.kind()) {
            case BOOL -> buildBoolControl(row, setting, controlRight, rowTop);
            case NUMBER -> buildNumberControl(row, setting, controlRight, rowTop);
            case TEXT -> buildTextControl(row, setting, controlRight, rowTop);
            case ENUM -> buildEnumControl(row, setting, controlRight, rowTop);
            case COLOR -> buildColorControl(row, setting, controlRight, rowTop);
            case ACTION -> buildActionControls(row, setting, controlRight, rowTop);
            default -> { }
        }
    }

    private void buildActionControls(Row row, Setting setting, int controlRight, int rowTop) {
        switch (setting.id()) {
            case SettingsCatalog.ACTION_MINIMAP_EDITOR -> buildDialogActionControl(row, setting,
                    controlRight, rowTop,
                    () -> host.open(new CrystalHollowsMinimapEditorScreen(host.screen(), config,
                            services.crystalHollowsTracker())));
            case SettingsCatalog.ACTION_WAYPOINT_PAINT -> buildDialogActionControl(row, setting,
                    controlRight, rowTop, this::openWaypointPainter);
            case SettingsCatalog.ACTION_FEEDBACK -> buildDialogActionControl(row, setting,
                    controlRight, rowTop,
                    () -> host.open(new FeedbackScreen(host.screen(), services)));
            case SettingsCatalog.ACTION_CONFIG_CODE -> buildConfigCodeControls(row, setting, controlRight, rowTop);
            case SettingsCatalog.ACTION_PRESETS -> buildPresetControls(row, controlRight, rowTop);
            default -> { }
        }
    }

    private void openWaypointPainter() {
        ActiveGroupManager painterManager = services.manager();
        host.open(new WaypointPainterScreen(host.screen(), globalConfig,
                painterManager, PaintScope.of(target, painterManager)));
    }

    private void buildConfigCodeControls(Row row, Setting setting, int controlRight, int rowTop) {
        int columns = 2;
        int buttonW = actionGridButtonWidth(actionClusterWidth, columns);
        Button copyButton = styledButton(actionGridButtonX(
                        controlRight, actionClusterWidth, columns, 0), 0, buttonW, BTN_H,
                Component.translatable("waypointer.screen.settings.config.copy"),
                b -> bulkActions.copyConfigCode(), SettingsText.tooltipOrNull(setting));
        Button importButton = styledButton(actionGridButtonX(
                        controlRight, actionClusterWidth, columns, 1), 0, buttonW, BTN_H,
                Component.translatable("waypointer.screen.settings.config.import"),
                b -> bulkActions.importConfigCode(), SettingsText.tooltip(setting, Component.translatable(
                        "waypointer.screen.settings.config.import.tooltip")));
        registerRowWidget(row, copyButton, rowTop + 2);
        registerRowWidget(row, importButton, rowTop + 2);
    }

    private void buildPresetControls(Row row, int controlRight, int rowTop) {
        SettingsPresets.Preset[] presets = SettingsPresets.Preset.values();
        int columns = presets.length;
        int buttonW = actionGridButtonWidth(actionClusterWidth, columns);
        for (int i = 0; i < columns; i++) {
            SettingsPresets.Preset preset = presets[i];
            Button button = styledButton(actionGridButtonX(
                            controlRight, actionClusterWidth, columns, i), 0, buttonW, BTN_H,
                    SettingsBulkActions.presetLabel(preset), b -> bulkActions.applyPreset(preset), null);
            registerRowWidget(row, button, rowTop + 2);
        }
    }

    private void buildDialogActionControl(Row row, Setting setting, int controlRight, int rowTop,
                                          Runnable onPress) {
        Button button = styledButton(controlRight - controlWidth, 0, controlWidth, BTN_H,
                SettingsText.buttonLabel(setting), b -> onPress.run(), SettingsText.tooltipOrNull(setting));
        registerRowWidget(row, button, rowTop + 2);
    }

    private void buildBoolControl(Row row, Setting setting, int controlRight, int rowTop) {
        GuiTokens.StyledCheckbox checkbox = styledCheckbox(0, 0, CHECKBOX_SIZE,
                SettingsText.label(setting),
                Boolean.TRUE.equals(setting.get(config, dungeonConfig)),
                v -> host.applySetting(setting, v), SettingsText.tooltipOrNull(setting));
        checkbox.setX(controlRight - checkbox.getWidth());
        int homeY = rowTop + (row.height - checkbox.getHeight()) / 2;
        registerRowWidget(row, checkbox, homeY);
    }

    private void buildNumberControl(Row row, Setting setting, int controlRight, int rowTop) {
        boolean[] normalizing = { false };
        EditBox box = new EditBox(host.font(), controlRight - controlWidth, 0, controlWidth, BTN_H,
                SettingsText.label(setting)) {
            @Override
            public void setFocused(boolean focused) {
                boolean wasFocused = isFocused();
                super.setFocused(focused);
                if (!wasFocused || focused) return;
                normalizing[0] = true;
                setValue(SettingsText.localizedValue(
                        setting, setting.get(config, dungeonConfig)).getString());
                normalizing[0] = false;
            }
        };
        box.setMaxLength(24);
        box.setValue(SettingsText.localizedValue(
                setting, setting.get(config, dungeonConfig)).getString());
        box.setResponder(v -> {
            if (normalizing[0]) return;
            Double value = SettingsValuePolicy.acceptedNumberValue(setting, v);
            if (value != null && !SettingsValuePolicy.sameNumber(setting.get(config, dungeonConfig), value)) {
                host.applySetting(setting, value);
            }
        });
        box.setTooltip(SettingsText.tooltipOrNull(setting));
        registerRowWidget(row, box, rowTop + 2);
    }

    private void buildEnumControl(Row row, Setting setting, int controlRight, int rowTop) {
        Button button = styledButton(controlRight - controlWidth, 0, controlWidth, BTN_H,
                enumLabelFor(setting),
                b -> {
                    Object next = SettingsValuePolicy.nextEnumValue(
                            setting, setting.get(config, dungeonConfig));
                    host.applySetting(setting, next);
                    b.setMessage(enumLabelFor(setting));
                }, SettingsText.tooltipOrNull(setting));
        registerRowWidget(row, button, rowTop + 2);
    }

    private void buildTextControl(Row row, Setting setting, int controlRight, int rowTop) {
        boolean[] normalizing = { false };
        EditBox box = new EditBox(host.font(), controlRight - controlWidth, 0, controlWidth, BTN_H,
                SettingsText.label(setting)) {
            @Override
            public void setFocused(boolean focused) {
                boolean wasFocused = isFocused();
                super.setFocused(focused);
                if (!wasFocused || focused) return;
                normalizing[0] = true;
                setValue(String.valueOf(setting.get(config, dungeonConfig)));
                normalizing[0] = false;
            }
        };
        box.setMaxLength(256);
        box.setValue(String.valueOf(setting.get(config, dungeonConfig)));
        box.setResponder(value -> {
            boolean valid = setting.acceptsText(value);
            box.setTextColor(valid ? TEXT : DANGER);
            if (valid && !normalizing[0]
                    && !value.equals(String.valueOf(setting.get(config, dungeonConfig)))) {
                host.applySetting(setting, value);
            }
        });
        box.setTooltip(SettingsText.tooltipOrNull(setting));
        registerRowWidget(row, box, rowTop + 2);
    }

    private Component enumLabelFor(Setting setting) {
        Object current = setting.displayed(config, dungeonConfig);
        for (int i = 0; i < setting.enumOptions().size(); i++) {
            if (Objects.equals(setting.enumOptions().get(i).value(), current)) {
                return SettingsText.enumOption(setting, i);
            }
        }
        return Component.literal(String.valueOf(current));
    }

    private void buildColorControl(Row row, Setting setting, int controlRight, int rowTop) {
        int currentColor = ((Number) setting.get(config, dungeonConfig)).intValue();

        ColorSwatchButton[] swatchRef = new ColorSwatchButton[1];
        ColorSwatchButton swatch = new ColorSwatchButton(
                controlRight - controlWidth, 0, controlWidth, BTN_H,
                "",
                currentColor,
                () -> {
                    int pickerColor = swatchRef[0] == null ? currentColor : swatchRef[0].getColor();
                    ColorPickerScreen.open(host.screen(),
                            Component.translatable(setting.colorPickerTitleTranslationKey()),
                            pickerColor,
                            picked -> {
                                host.applySetting(setting, picked);
                                if (swatchRef[0] != null) swatchRef[0].setColor(picked);
                            });
                });
        swatchRef[0] = swatch;
        swatch.setTooltip(SettingsText.tooltipOrNull(setting));

        registerRowWidget(row, swatch, rowTop + 2);
    }

    private void registerRowWidget(Row row, AbstractWidget widget, int homeY) {
        widget.visible = false;
        row.widgets.add(new WidgetSlot(widget, homeY));
        row.controlLeft = Math.min(row.controlLeft, widget.getX());
        host.addRowWidget(widget);
    }

    private void buildResetDot(Row row, SettingsScreen.Layout layout) {
        Setting setting = row.setting;
        if (setting == null || setting.store() == Setting.Store.NONE) return;
        if (row.controlLeft == Integer.MAX_VALUE) return;
        if (target != null) {
            buildInheritDot(row, layout);
            return;
        }

        Object defaultValue = setting.defaultValue(defaultsMain, defaultsDungeon);
        ResetDotButton dot = new ResetDotButton(row.controlLeft - DOT_AREA_W, 0, 12, BTN_H,
                b -> {
                    host.applySetting(setting, defaultValue);
                    host.requestRefresh();
                });
        dot.setTooltip(SettingsText.tooltip(setting, Component.translatable(
                "waypointer.screen.settings.reset.tooltip",
                SettingsText.localizedValue(setting, defaultValue))));
        dot.visible = false;
        row.dot = new WidgetSlot(dot, layout.rowsTop() + row.y + 2);
        host.addRowWidget(dot);
    }

    private void buildInheritDot(Row row, SettingsScreen.Layout layout) {
        Setting setting = row.setting;
        Object inherited = setting.get(inheritedSnapshot, dungeonConfig);
        ResetDotButton dot = new ResetDotButton(row.controlLeft - DOT_AREA_W, 0, 12, BTN_H,
                b -> host.inherit(setting));
        dot.setMessage(Component.translatable("waypointer.screen.appearance.inherit"));
        dot.setTooltip(SettingsText.tooltip(setting, Component.translatable(
                "waypointer.screen.appearance.inherit.tooltip",
                SettingsText.localizedValue(setting, inherited),
                target.sourceLabel(target.scope().source(setting.id())))));
        dot.visible = false;
        row.dot = new WidgetSlot(dot, layout.rowsTop() + row.y + 2);
        host.addRowWidget(dot);
    }

    private static final class ResetDotButton extends Button {
        private ResetDotButton(int x, int y, int width, int height, OnPress onPress) {
            super(x, y, width, height,
                    Component.translatable("waypointer.screen.settings.reset"),
                    onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int cx = getX() + getWidth() / 2;
            int cy = getY() + getHeight() / 2;
            g.fill(cx - 2, cy - 2, cx + 2, cy + 2, isHoveredOrFocused() ? TEXT : ACCENT);
        }
    }
}
