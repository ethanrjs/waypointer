package com.babbur.waypointer.screen;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRoutes;
import com.babbur.waypointer.debug.DebugEventLog;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.DungeonRoomWaypointPlacement;
import com.babbur.waypointer.dungeon.DungeonWaypointSkipRules;
import com.babbur.waypointer.dungeon.DungeonWaypointType;
import com.babbur.waypointer.input.WaypointAddFlow;
import com.babbur.waypointer.placement.PlayerWaypointPlacement;
import com.babbur.waypointer.render.LabelText;
import com.babbur.waypointer.screen.GroupEditPolicy.RouteColorMode;
import com.babbur.waypointer.screen.GroupEditPolicy.SubwaypointStyle;
import com.babbur.waypointer.screen.GroupEditPolicy.WaypointControl;
import com.babbur.waypointer.screen.ui.Pointer;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Tooltips;
import com.babbur.waypointer.screen.ui.FooterLayout;
import com.babbur.waypointer.screen.ui.TextFit;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.babbur.waypointer.screen.GroupEditGeometry.ROW_PITCH;
import static com.babbur.waypointer.screen.GroupEditGeometry.coordinateAfterSteps;
import static com.babbur.waypointer.screen.GroupEditGeometry.labelEditorWidth;
import static com.babbur.waypointer.screen.GroupEditGeometry.parseCoordinate;
import static com.babbur.waypointer.screen.GroupEditInputRouter.MOUSE_BUTTON_LEFT;
import static com.babbur.waypointer.screen.GroupEditPolicy.colorModeName;
import static com.babbur.waypointer.screen.GroupEditPolicy.dropWaypointSelection;
import static com.babbur.waypointer.screen.GroupEditPolicy.moveWaypointSelection;
import static com.babbur.waypointer.screen.GroupEditPolicy.nextColorMode;
import static com.babbur.waypointer.screen.GroupEditPolicy.publishNameChangeIfNeeded;
import static com.babbur.waypointer.screen.GroupEditPolicy.routeInfoDescriptions;
import static com.babbur.waypointer.screen.GroupEditPolicy.routeInfoLabels;
import static com.babbur.waypointer.screen.GroupEditPolicy.selectedIndexAfterRemoval;
import static com.babbur.waypointer.screen.GroupEditPolicy.waypointDropSlot;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.LINE_H;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.GuiTokens.SIDEBAR_W;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_HIGHLIGHT;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

/**
 * The route editor: route settings in a scrolling sidebar, the waypoint list on the right. Layout
 * lives in {@link GroupEditLayout}, row geometry and hit-testing in {@link GroupEditRows}, list
 * drawing in {@link GroupEditRowRenderer}; this class owns the widgets, the edit state and input.
 */
public final class GroupEditScreen extends Screen {

    private static final int SIDEBAR_BG = 0xD0101216;
    private static final int INFO_LABEL_ORANGE = 0xFFFFC878;
    private static final int INFO_LABEL_BLUE = 0xFF8ACBFF;
    private static final int INFO_LABEL_RED = 0xFFFF8A8A;
    private static final int[] ROUTE_INFO_LABEL_COLORS = {
            ACCENT, TEXT_HIGHLIGHT, INFO_LABEL_ORANGE, INFO_LABEL_BLUE,
            GroupEditRowRenderer.SUBWAYPOINT_ACCENT, INFO_LABEL_RED
    };

    private static final int HEADER_INFO_BUTTON_SIZE = 11;
    private static final int HEADER_ICON_BTN_W = 24;
    private static final int HEADER_BUTTON_Y = PAD_OUTER - 6;
    private static final int PUBLISH_BUTTON_W = 92;
    /** The notice line under the title (errors, copied ids, structure hints). */
    private static final int NOTICE_Y = PAD_OUTER + LINE_H + 4;
    private static final int ARROW_BUTTON_W = 24;
    private static final int RADIUS_BUMP_W = 24;
    private static final double RADIUS_STEP = 0.5;
    private static final int NAME_MAX_LENGTH = 64;
    private static final int COORDINATE_MAX_LENGTH = 12;
    private static final int SIDEBAR_SCROLL_STEP = BTN_H + GAP_TIGHT;
    private static final long NOTICE_MS = 2500L;

    private static final int KEY_ESCAPE = InputCompat.KEY_ESCAPE;
    private static final int KEY_ENTER = InputCompat.KEY_ENTER;
    private static final int KEY_TAB = InputCompat.KEY_TAB;
    private static final int KEY_KP_ENTER = InputCompat.KEY_KP_ENTER;
    private static final int KEY_MENU = InputCompat.KEY_MENU;

    private final Screen parent;
    private final ClientServices services;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final WaypointGroup group;
    private final EditHistory<RouteHistoryEntry> editHistory;
    private WaypointRowText rowText;
    private final ContextMenuOverlay contextMenu = new ContextMenuOverlay();
    private final ScrollState routeScroll = new ScrollState();
    private final ScrollState sidebarScroll = new ScrollState();
    private String lastPublishedName;
    private GroupEditRowRenderer rowRenderer;

    private GroupEditLayout layout;
    private boolean compactHeader;
    private String headerTitle = "";
    private String headerClippedTitle = "";
    private List<GuiTokens.ButtonSpec> footerActionSpecs = List.of();
    private GuiTokens.ButtonSpec footerDoneSpec;
    private List<SidebarSlot> sidebarSlots = List.of();

    private EditBox nameBox;
    private HistoryButton undoButton;
    private HistoryButton redoButton;
    private Button colorModeBtn;
    private Button paintBtn;
    private ColorSwatchButton staticColorBtn;
    private ColorSwatchButton gradientStartBtn;
    private ColorSwatchButton gradientEndBtn;
    private Button modeBtn;
    private Button radiusMinusBtn;
    private Button radiusPlusBtn;
    private Button skipAheadBtn;
    private EditBox coordXBox;
    private EditBox coordYBox;
    private EditBox coordZBox;
    private Button moveSelectedHereBtn;
    private Button resetProgressBtn;
    private Button appearanceButton;
    private GuiTokens.StyledButton peekButton;
    private EditBox labelEditor;

    private int selectedIndex = -1;
    private int pendingRevealIndex = -1;
    private int dungeonTypePickerIndex = -1;
    private LabelEditSession labelEdit;
    private int coordinateEditorIndex = -1;
    private boolean syncingCoordinateEditors;
    private boolean refreshingFromGroup;
    private double coordinateWheel;
    private String coordinateEditError;
    private String copiedWaypointId;
    private long copiedWaypointIdUntil;
    private Component lookNotice;
    private long lookNoticeUntil;
    private WaypointColorPickerState waypointColorPickerState;
    private boolean peeking;

    private int dragWaypointIndex = -1;
    private double waypointDragStartX;
    private double waypointDragStartY;
    private boolean draggingWaypoint;
    private int waypointDropSlot = -1;

    public GroupEditScreen(Screen parent, ClientServices services, WaypointGroup group) {
        super(Component.translatable("waypointer.screen.group_edit.title", group.name()));
        this.parent = parent;
        this.services = services;
        this.manager = services.manager();
        this.config = services.config();
        this.group = group;
        this.lastPublishedName = group.name();
        this.editHistory = new EditHistory<>(captureEdit());
    }

    public GroupEditScreen(Screen parent, ClientServices services, WaypointGroup group, int initialSelectedIndex) {
        this(parent, services, group);
        if (initialSelectedIndex >= 0 && initialSelectedIndex < group.size()) {
            selectedIndex = initialSelectedIndex;
            pendingRevealIndex = initialSelectedIndex;
        }
    }

    public static void openFocused(Screen parent, ClientServices services, WaypointGroup group, int waypointIndex) {
        MinecraftCompat.setScreen(Minecraft.getInstance(), new GroupEditScreen(parent, services, group, waypointIndex));
    }

    record RouteHistoryEntry(RouteEditState visible, WaypointGroup source, RouteEditState stored) {
        static RouteHistoryEntry capture(ActiveGroupManager manager, WaypointGroup group) {
            WaypointGroup source = DungeonRoomRouteLibrary.durableEditTarget(manager, group);
            if (source == group) source = null;
            return new RouteHistoryEntry(RouteEditState.capture(group), source,
                    source == null ? null : RouteEditState.capture(source));
        }

        void restore(WaypointGroup group) {
            visible.restore(group);
            if (source != null) stored.restore(source);
        }
    }

    /** A sidebar control and its position in the unscrolled sidebar. */
    private record SidebarSlot(AbstractWidget widget, int homeY) {
    }

    /** Typing in the name box: one undo step however many keys it takes. */
    private static final Object NAME_EDIT = new Object();

    /** Typing or wheel steps in one coordinate box of one waypoint: one undo step. */
    private record CoordinateEdit(int index, int axis) {
    }

    // ---------------------------------------------------------------------------------------
    // Widgets

    @Override
    protected void init() {
        editHistory.record(captureEdit());
        clearWaypointDrag();
        dungeonTypePickerIndex = -1;
        contextMenu.close();
        if (rowText == null) rowText = new WaypointRowText(group, font);
        rowRenderer = new GroupEditRowRenderer(font, group, rowText);

        footerActionSpecs = buildFooterActions();
        footerDoneSpec = new GuiTokens.ButtonSpec(Component.translatable("gui.done").getString(), this::onClose);
        layout = GroupEditLayout.of(width, height,
                GuiTokens.footerHeight(width, footerActionSpecs, footerDoneSpec, font));
        syncRouteScroll();
        if (pendingRevealIndex >= 0) {
            routeScroll.setOffset(Math.max(0, pendingRevealIndex * ROW_PITCH - ROW_H));
            pendingRevealIndex = -1;
        }
        refreshHeaderText();
        compactHeader = computeCompactHeader();

        createSidebarWidgets();
        layoutSidebar();

        labelEditor = new EditBox(font, 0, 0, 100, BTN_H, Component.translatable("waypointer.screen.group_edit.label"));
        labelEditor.setMaxLength(NAME_MAX_LENGTH);
        EditBox editor = labelEditor;
        labelEditor.addFormatter((visible, offset) -> LabelText.editorPreview(
                editor.getValue(), offset, visible.length(), ACCENT & 0xFFFFFF));
        labelEditor.setVisible(false);
        addWidget(labelEditor);
        int resumedLabel = editingIndex();
        if (resumedLabel >= 0) {
            showLabelEditor(resumedLabel, group.get(resumedLabel).name());
        } else {
            labelEdit = null;
        }
        coordinateEditorIndex = -1;
        syncCoordinateEditors();

        addHeaderButtons();
        GuiTokens.layoutFooter(width, height - FooterLayout.HEIGHT, footerActionSpecs, footerDoneSpec,
                this::addRenderableWidget, font);
    }

    /**
     * Resizing and returning from a child screen rebuild every widget; what the player was typing,
     * where the caret was and which field had focus survive the rebuild.
     */
    @Override
    protected void repositionElements() {
        EditorResume resume = captureResume();
        super.repositionElements();
        restoreResume(resume);
    }

    private void createSidebarWidgets() {
        int inner = layout.sidebarLeft() + GAP;
        int fieldW = SIDEBAR_W - GAP * 2;

        nameBox = new EditBox(font, inner, 0, fieldW - 52, BTN_H,
                Component.translatable("waypointer.screen.group_edit.name"));
        nameBox.setMaxLength(NAME_MAX_LENGTH);
        nameBox.setValue(group.name());
        nameBox.setResponder(this::onNameEdited);
        undoButton = new HistoryButton(inner + fieldW - 48, 0, false, () -> restoreEdit(false));
        redoButton = new HistoryButton(inner + fieldW - 22, 0, true, () -> restoreEdit(true));
        refreshHistoryButtons();

        colorModeBtn = styledButton(inner, 0, fieldW, BTN_H, colorModeLabel(), this::toggleColorMode, null);
        paintBtn = styledButton(inner, 0, fieldW, BTN_H,
                Component.translatable("waypointer.screen.group_edit.paint"), b -> openWaypointPainter(), null);
        staticColorBtn = new ColorSwatchButton(inner, 0, fieldW, BTN_H,
                Component.translatable("waypointer.screen.group_edit.color.one").getString(),
                group.staticColor(), this::openStaticColorPicker);
        staticColorBtn.setTooltip(null);
        int swatchW = (fieldW - GAP_TIGHT) / 2;
        gradientStartBtn = new ColorSwatchButton(inner, 0, swatchW, BTN_H,
                Component.translatable("waypointer.screen.group_edit.color.start").getString(),
                group.gradientStartColor(), () -> openGradientPicker(true));
        gradientStartBtn.setTooltip(null);
        gradientEndBtn = new ColorSwatchButton(inner + swatchW + GAP_TIGHT, 0, fieldW - swatchW - GAP_TIGHT, BTN_H,
                Component.translatable("waypointer.screen.group_edit.color.end").getString(),
                group.gradientEndColor(), () -> openGradientPicker(false));
        gradientEndBtn.setTooltip(null);

        modeBtn = styledButton(inner, 0, fieldW, BTN_H, modeLabel(), this::toggleLoadMode, null);
        radiusMinusBtn = styledButton(inner, 0, RADIUS_BUMP_W, BTN_H, Component.literal("-"),
                b -> bumpRadius(-RADIUS_STEP),
                Tooltip.create(Component.translatable("waypointer.screen.group_edit.radius.shrink.tooltip")));
        radiusPlusBtn = styledButton(inner + fieldW - RADIUS_BUMP_W, 0, RADIUS_BUMP_W, BTN_H, Component.literal("+"),
                b -> bumpRadius(RADIUS_STEP),
                Tooltip.create(Component.translatable("waypointer.screen.group_edit.radius.grow.tooltip")));
        skipAheadBtn = styledButton(inner, 0, fieldW, BTN_H, skipAheadLabel(), this::toggleSkipAhead, null);

        int boxW = (fieldW - GAP_TIGHT * 2) / 3;
        coordXBox = createCoordinateEditor("X", 0, inner, boxW);
        coordYBox = createCoordinateEditor("Y", 1, inner + boxW + GAP_TIGHT, boxW);
        coordZBox = createCoordinateEditor("Z", 2, inner + (boxW + GAP_TIGHT) * 2, fieldW - boxW * 2 - GAP_TIGHT * 2);

        moveSelectedHereBtn = styledButton(inner, 0, fieldW, BTN_H,
                Component.translatable("waypointer.screen.group_edit.move_here"),
                b -> moveSelectedHere(), null, Icons.Icon.PIN);
        resetProgressBtn = styledButton(inner, 0, fieldW, BTN_H,
                Component.translatable("waypointer.screen.group_edit.reset_progress"), b -> {
                    DungeonRoomRouteLibrary.resetManualProgress(manager, group);
                    recordEdit();
                }, null, Icons.Icon.RESET);

        for (AbstractWidget widget : List.of(nameBox, undoButton, redoButton, colorModeBtn, paintBtn,
                staticColorBtn, gradientStartBtn, gradientEndBtn, modeBtn, radiusMinusBtn, radiusPlusBtn,
                skipAheadBtn, coordXBox, coordYBox, coordZBox, moveSelectedHereBtn, resetProgressBtn)) {
            // Input only: the sidebar draws its widgets itself, once, above its panel.
            addWidget(widget);
        }
        updateColorModeButtons();
    }

    /** Places the sidebar controls for the current colour mode and scroll position. */
    private void layoutSidebar() {
        List<SidebarSlot> slots = new ArrayList<>();
        int y = layout.top() + GAP;
        slots.add(new SidebarSlot(nameBox, y));
        slots.add(new SidebarSlot(undoButton, y));
        slots.add(new SidebarSlot(redoButton, y));
        y += BTN_H + GAP;
        slots.add(new SidebarSlot(colorModeBtn, y));
        y += BTN_H + GAP_TIGHT;

        for (AbstractWidget colorControl : List.of(paintBtn, staticColorBtn, gradientStartBtn, gradientEndBtn)) {
            colorControl.visible = false;
        }
        RouteColorMode colorMode = routeColorMode();
        switch (colorMode) {
            case PAINT -> slots.add(new SidebarSlot(paintBtn, y));
            case ONE -> slots.add(new SidebarSlot(staticColorBtn, y));
            case GRADIENT -> {
                slots.add(new SidebarSlot(gradientStartBtn, y));
                slots.add(new SidebarSlot(gradientEndBtn, y));
            }
            case COLOR -> {
                // Per-waypoint colours: nothing to pick at route level.
            }
        }
        if (colorMode != RouteColorMode.COLOR) y += BTN_H + GAP_TIGHT;

        slots.add(new SidebarSlot(modeBtn, y));
        y += BTN_H + GAP;
        slots.add(new SidebarSlot(radiusMinusBtn, y));
        slots.add(new SidebarSlot(radiusPlusBtn, y));
        y += BTN_H + GAP;
        slots.add(new SidebarSlot(skipAheadBtn, y));
        y += BTN_H + GAP;
        slots.add(new SidebarSlot(coordXBox, y));
        slots.add(new SidebarSlot(coordYBox, y));
        slots.add(new SidebarSlot(coordZBox, y));
        y += BTN_H + GAP;
        slots.add(new SidebarSlot(moveSelectedHereBtn, y));

        int naturalResetY = y + BTN_H + GAP;
        int viewportTop = layout.sidebarViewportTop();
        sidebarScroll.setBounds(layout.sidebarViewportHeight(), naturalResetY + BTN_H - viewportTop);
        // When everything fits, Reset sits at the bottom of the sidebar, away from the route settings.
        int resetY = sidebarScroll.canScroll() ? naturalResetY : layout.sidebarViewportBottom() - BTN_H;
        slots.add(new SidebarSlot(resetProgressBtn, resetY));
        sidebarSlots = List.copyOf(slots);
        refreshSidebarWidgets();
    }

    private void refreshSidebarWidgets() {
        int viewportTop = layout.sidebarViewportTop();
        int viewportBottom = layout.sidebarViewportBottom();
        for (SidebarSlot slot : sidebarSlots) {
            int y = slot.homeY() - sidebarScroll.offset();
            slot.widget().setY(y);
            slot.widget().visible = y >= viewportTop && y + slot.widget().getHeight() <= viewportBottom;
        }
        if (getFocused() instanceof AbstractWidget focused && !focused.visible && focused != labelEditor) {
            focused.setFocused(false);
            setFocused(null);
        }
    }

    private void addHeaderButtons() {
        boolean dungeonRoute = CatalogPublishFormModel.unsafeDungeonRoute(group);
        boolean incompatibleDraft = parent instanceof WaypointerScreen main && !main.acceptsPublishDraft(group);
        int publishW = publishButtonWidth();
        GuiTokens.StyledButton publishButton = styledButton(width - PAD_OUTER - publishW, HEADER_BUTTON_Y,
                publishW, BTN_H, Component.translatable("waypointer.screen.group_edit.publish"), b -> publish(),
                dungeonRoute || incompatibleDraft || compactHeader
                        ? Tooltip.create(Component.translatable(dungeonRoute
                                ? "waypointer.screen.route_publish.validation.dungeon"
                                : incompatibleDraft ? "waypointer.screen.route_publish.validation.mixed_routes"
                                : "waypointer.screen.group_edit.publish"))
                        : null, Icons.Icon.UPLOAD);
        publishButton.active = !dungeonRoute && !incompatibleDraft;
        publishButton.setIconOnly(compactHeader);
        addRenderableWidget(publishButton);

        AppearanceTarget look = routeAppearanceTarget();
        int appearanceW = appearanceButtonWidth();
        GuiTokens.StyledButton appearance = styledButton(
                width - PAD_OUTER - publishW - GAP - appearanceW, HEADER_BUTTON_Y,
                appearanceW, BTN_H, appearanceButtonLabel(look),
                b -> openAppearance(routeAppearanceTarget()),
                look == null ? Tooltip.create(Component.translatable("waypointer.screen.group_edit.downloaded_route_read_only"))
                        : compactHeader ? Tooltip.create(appearanceButtonLabel(look)) : null, Icons.Icon.BRUSH);
        appearance.active = look != null;
        appearance.setIconOnly(compactHeader);
        appearanceButton = addRenderableWidget(appearance);

        int peekW = peekButtonWidth();
        peekButton = addRenderableWidget(styledButton(appearance.getX() - GAP - peekW, HEADER_BUTTON_Y, peekW, BTN_H,
                peekLabel(), b -> togglePeek(), null, peekIcon()));
        peekButton.setIconOnly(compactHeader);
    }

    private Component peekLabel() {
        return Component.translatable(peeking ? "waypointer.screen.group_edit.peek.off"
                : "waypointer.screen.group_edit.peek");
    }

    private Icons.Icon peekIcon() {
        return peeking ? Icons.Icon.EYE_OFF : Icons.Icon.EYE;
    }

    private void togglePeek() {
        commitLabelEdit();
        peeking = !peeking;
        contextMenu.close();
        peekButton.setMessage(peekLabel());
        peekButton.icon(peekIcon());
    }

    private List<GuiTokens.ButtonSpec> buildFooterActions() {
        List<GuiTokens.ButtonSpec> left = new ArrayList<>();
        left.add(new GuiTokens.ButtonSpec(
                Component.translatable("waypointer.screen.group_edit.add").getString(),
                this::addHere).withIcon(Icons.Icon.PLUS));
        left.add(new GuiTokens.ButtonSpec(
                Component.translatable("waypointer.screen.group_edit.add_named").getString(),
                this::addNamedHere).withIcon(Icons.Icon.TAG));
        left.add(new GuiTokens.ButtonSpec(
                Component.translatable("waypointer.screen.group_edit.export").getString(),
                this::export).withIcon(Icons.Icon.EXPORT));
        left.add(new GuiTokens.ButtonSpec(
                Component.translatable("waypointer.screen.group_edit.remove").getString(),
                this::removeSelected).withIcon(Icons.Icon.TRASH));
        left.add(GuiTokens.ButtonSpec.arrow(GuiTokens.Direction.UP, Component.translatable(
                "waypointer.screen.group_edit.move_up.tooltip").getString(), ARROW_BUTTON_W, () -> moveSelected(-1)));
        left.add(GuiTokens.ButtonSpec.arrow(GuiTokens.Direction.DOWN, Component.translatable(
                "waypointer.screen.group_edit.move_down.tooltip").getString(), ARROW_BUTTON_W, () -> moveSelected(1)));
        return left;
    }

    /** The list as it stands now. Keeps the list's scroll bounds current, so it is always safe to call. */
    private GroupEditRows rows() {
        syncRouteScroll();
        return new GroupEditRows(group, layout, routeScroll, selectedIndex, dungeonTypePickerIndex);
    }

    private void syncRouteScroll() {
        routeScroll.setBounds(layout.listHeight(), group.size() * ROW_PITCH);
    }

    // ---------------------------------------------------------------------------------------
    // Header

    private void refreshHeaderText() {
        headerTitle = headerTitleText();
        int buttonsLeft = width - PAD_OUTER - publishButtonWidth() - GAP - appearanceButtonWidth()
                - GAP - peekButtonWidth();
        int available = buttonsLeft - PAD_OUTER - HEADER_INFO_BUTTON_SIZE - GAP_TIGHT - GAP_SECTION;
        headerClippedTitle = available <= 0 ? "" : TextFit.ellipsize(font, headerTitle, available);
    }

    private String headerTitleText() {
        String title = Component.translatable("waypointer.screen.group_edit.title", group.name()).getString();
        WaypointGroup source = config.showRouteIdsInMenus() ? idSource() : null;
        String id = source == null ? null : RouteIds.routeId(source);
        return id == null ? title : id + GroupEditPolicy.SUMMARY_SEPARATOR + title;
    }

    private boolean computeCompactHeader() {
        int full = PUBLISH_BUTTON_W + GAP + fullAppearanceButtonWidth() + GAP + fullPeekButtonWidth();
        int available = width - PAD_OUTER * 2 - full - HEADER_INFO_BUTTON_SIZE - GAP_TIGHT - GAP_SECTION;
        return font.width(headerTitle) > available;
    }

    private int peekButtonWidth() {
        return compactHeader ? HEADER_ICON_BTN_W : fullPeekButtonWidth();
    }

    private int fullPeekButtonWidth() {
        return Math.max(
                GuiTokens.iconButtonWidth(font, Component.translatable("waypointer.screen.group_edit.peek"), Icons.Icon.EYE),
                GuiTokens.iconButtonWidth(font, Component.translatable("waypointer.screen.group_edit.peek.off"), Icons.Icon.EYE));
    }

    private int appearanceButtonWidth() {
        return compactHeader ? HEADER_ICON_BTN_W : fullAppearanceButtonWidth();
    }

    private int fullAppearanceButtonWidth() {
        return GuiTokens.iconButtonWidth(font,
                Component.translatable("waypointer.screen.group_edit.appearance.count", 99), Icons.Icon.BRUSH);
    }

    private int publishButtonWidth() {
        return compactHeader ? HEADER_ICON_BTN_W : PUBLISH_BUTTON_W;
    }

    private Rect headerInfoButton() {
        int x = PAD_OUTER + font.width(headerClippedTitle) + GAP_TIGHT;
        return new Rect(x, GuiTokens.opticalInfoButtonY(PAD_OUTER), HEADER_INFO_BUTTON_SIZE, HEADER_INFO_BUTTON_SIZE);
    }

    // ---------------------------------------------------------------------------------------
    // Appearance, colour and route settings

    private AppearanceTarget routeAppearanceTarget() {
        return AppearanceTarget.route(manager, config, group, this::afterAppearanceWrite);
    }

    private AppearanceTarget waypointAppearanceTarget(int index) {
        return AppearanceTarget.waypoint(manager, config, group, index, this::afterAppearanceWrite);
    }

    private void afterAppearanceWrite() {
        manager.noteRouteEdited(group);
        manager.fireDataChanged();
    }

    private void openAppearance(AppearanceTarget look) {
        if (look == null) return;
        MinecraftCompat.setScreen(minecraft, SettingsScreen.forAppearance(this, services, look));
    }

    private Component appearanceButtonLabel(AppearanceTarget look) {
        int count = look == null ? 0 : look.scope().count();
        return count == 0
                ? Component.translatable("waypointer.screen.group_edit.appearance")
                : Component.translatable("waypointer.screen.group_edit.appearance.count", count);
    }

    private Component colorModeLabel() {
        return Component.translatable("waypointer.screen.group_edit.color_mode",
                Component.translatable("waypointer.screen.group_edit.color_mode."
                        + colorModeName(routeColorMode()).toLowerCase(Locale.ROOT)));
    }

    private RouteColorMode routeColorMode() {
        boolean paintActive = group.paintEnabled() && group.paint() != null;
        return GroupEditPolicy.routeColorMode(group.gradientMode(), paintActive);
    }

    private void toggleColorMode(Button b) {
        RouteColorMode next = nextColorMode(routeColorMode());
        group.setPaintEnabled(next == RouteColorMode.PAINT);
        switch (next) {
            case COLOR -> group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
            case GRADIENT -> group.setGradientMode(WaypointGroup.GradientMode.AUTO);
            case ONE -> group.setGradientMode(WaypointGroup.GradientMode.STATIC);
            case PAINT -> {
                // Paint mode needs the route's own design: start from the default one.
                if (group.paint() == null) {
                    WaypointPaint start = config.waypointPainterDefaultPaint();
                    group.setPaint(start != null ? start : new WaypointPaint(config.waypointPainterPalette(),
                            new byte[WaypointPaint.PIXEL_COUNT]));
                }
            }
        }
        recordEdit();
        updateColorModeButtons();
        layoutSidebar();
    }

    private void openWaypointPainter() {
        WaypointGroup editTarget = durableEditTarget();
        if (editTarget == null) return;
        MinecraftCompat.setScreen(minecraft, new WaypointPainterScreen(this, config, manager, editTarget));
    }

    private void updateColorModeButtons() {
        WaypointGroup.GradientMode mode = group.gradientMode();
        colorModeBtn.setMessage(colorModeLabel());
        staticColorBtn.setColor(group.staticColor());
        staticColorBtn.active = mode == WaypointGroup.GradientMode.STATIC;
        boolean gradientActive = mode == WaypointGroup.GradientMode.AUTO;
        gradientStartBtn.setColor(group.gradientStartColor());
        gradientStartBtn.active = gradientActive;
        gradientEndBtn.setColor(group.gradientEndColor());
        gradientEndBtn.active = gradientActive;
    }

    private void openStaticColorPicker() {
        ColorPickerScreen.open(this, Component.translatable("waypointer.screen.group_edit.picker.route"),
                group.staticColor(), this::onStaticColorPicked);
    }

    private void onStaticColorPicked(int picked) {
        group.setStaticColor(picked);
        group.setPaintEnabled(false);
        group.setGradientMode(WaypointGroup.GradientMode.STATIC);
        recordEdit();
        refreshFromGroup();
    }

    private void openGradientPicker(boolean start) {
        ColorPickerScreen.open(this, Component.translatable(start
                        ? "waypointer.screen.group_edit.picker.gradient_start"
                        : "waypointer.screen.group_edit.picker.gradient_end"),
                start ? group.gradientStartColor() : group.gradientEndColor(),
                picked -> onGradientColorPicked(start, picked));
    }

    private void onGradientColorPicked(boolean start, int picked) {
        if (start) group.setGradientStartColor(picked);
        else group.setGradientEndColor(picked);
        group.setPaintEnabled(false);
        recordEdit();
        refreshFromGroup();
    }

    private Component modeLabel() {
        return Component.translatable("waypointer.screen.group_edit.mode",
                Component.translatable(group.loadMode() == WaypointGroup.LoadMode.STATIC
                        ? "waypointer.screen.group_edit.mode.static"
                        : "waypointer.screen.group_edit.mode.sequence"));
    }

    private void toggleLoadMode(Button b) {
        group.setLoadMode(group.loadMode() == WaypointGroup.LoadMode.STATIC
                ? WaypointGroup.LoadMode.SEQUENCE : WaypointGroup.LoadMode.STATIC);
        b.setMessage(modeLabel());
        recordEdit();
    }

    private void bumpRadius(double delta) {
        group.setCustomRadius(group.defaultRadius() + delta);
        recordEdit();
    }

    private Component skipAheadLabel() {
        return Component.translatable("waypointer.screen.group_edit.skip_ahead",
                Component.translatable(group.skipAheadEnabled() ? "options.on" : "options.off"));
    }

    private void toggleSkipAhead(Button b) {
        group.setSkipAheadEnabled(!group.skipAheadEnabled());
        b.setMessage(skipAheadLabel());
        recordEdit();
    }

    private void disableSkipAheadForSequencingEdit() {
        if (group.skipAheadEnabled()) group.setSkipAheadEnabled(false);
        skipAheadBtn.setMessage(skipAheadLabel());
    }

    private void onNameEdited(String value) {
        if (refreshingFromGroup) return;
        group.setName(value);
        editHistory.recordContinuing(NAME_EDIT, captureEdit());
        refreshHistoryButtons();
    }

    // ---------------------------------------------------------------------------------------
    // Undo and redo

    private RouteHistoryEntry captureEdit() {
        return RouteHistoryEntry.capture(manager, group);
    }

    private void recordEdit() {
        editHistory.record(captureEdit());
        afterEditRecorded();
    }

    /** Records typing in a text field: keystrokes in the same field are one undo step. */
    private void recordTypedEdit(Object field) {
        editHistory.recordContinuing(field, captureEdit());
        afterEditRecorded();
    }

    private void afterEditRecorded() {
        refreshHistoryButtons();
        manager.noteRouteEdited(group);
        manager.fireDataChanged();
    }

    private void refreshHistoryButtons() {
        if (undoButton != null) undoButton.active = editHistory.canUndo();
        if (redoButton != null) redoButton.active = editHistory.canRedo();
    }

    private void restoreEdit(boolean redo) {
        if (redo ? !editHistory.canRedo() : !editHistory.canUndo()) return;
        cancelLabelEdit();
        dungeonTypePickerIndex = -1;
        (redo ? editHistory.redo() : editHistory.undo()).restore(group);
        selectedIndex = Math.min(selectedIndex, group.size() - 1);
        manager.fireDataChanged();
        refreshFromGroup();
    }

    /** Brings every sidebar control back in line with the route after it changed underneath them. */
    private void refreshFromGroup() {
        if (nameBox == null) return;
        if (!nameBox.getValue().equals(group.name())) {
            refreshingFromGroup = true;
            try {
                nameBox.setValue(group.name());
            } finally {
                refreshingFromGroup = false;
            }
        }
        modeBtn.setMessage(modeLabel());
        skipAheadBtn.setMessage(skipAheadLabel());
        if (appearanceButton != null) appearanceButton.setMessage(appearanceButtonLabel(routeAppearanceTarget()));
        updateColorModeButtons();
        layoutSidebar();
        coordinateEditorIndex = -1;
        coordinateEditError = null;
        syncCoordinateEditors();
        refreshHistoryButtons();
    }

    // ---------------------------------------------------------------------------------------
    // Coordinates

    private EditBox createCoordinateEditor(String label, int axis, int x, int boxWidth) {
        EditBox box = new EditBox(font, x, 0, boxWidth, BTN_H, Component.literal(label));
        box.setMaxLength(COORDINATE_MAX_LENGTH);
        box.setHint(Component.literal(label));
        box.setResponder(v -> updateSelectedCoordinate(axis, v));
        return box;
    }

    private EditBox coordinateBox(int axis) {
        return axis == 0 ? coordXBox : axis == 1 ? coordYBox : coordZBox;
    }

    private int coordinateAxisAt(double mouseX, double mouseY) {
        for (int axis = 0; axis < 3; axis++) {
            EditBox box = coordinateBox(axis);
            if (box.visible && box.active && box.isMouseOver(mouseX, mouseY)) return axis;
        }
        return -1;
    }

    /** Wheel notches step a coordinate by one; trackpad fractions add up to whole steps. */
    private void scrollCoordinate(int axis, double verticalScroll) {
        if (!hasSelectedWaypoint()) return;
        coordinateWheel += verticalScroll;
        int steps = (int) coordinateWheel;
        coordinateWheel -= steps;
        if (steps == 0) return;
        Waypoint waypoint = group.get(selectedIndex);
        int current = axis == 0 ? waypoint.x() : axis == 1 ? waypoint.y() : waypoint.z();
        int next = coordinateAfterSteps(current, steps);
        if (next != current) coordinateBox(axis).setValue(rowText.numbers().integer(next));
    }

    private void updateSelectedCoordinate(int axis, String raw) {
        if (syncingCoordinateEditors) return;
        if (!hasSelectedWaypoint()) {
            coordinateEditError = null;
            return;
        }
        Integer value = parseCoordinate(raw);
        if (value == null) {
            String axisLabel = axis == 0 ? "X" : axis == 1 ? "Y" : "Z";
            coordinateEditError = Component.translatable(raw == null || raw.trim().isEmpty()
                            ? "waypointer.screen.group_edit.coordinate.required"
                            : "waypointer.screen.group_edit.coordinate.whole_number",
                    axisLabel).getString();
            return;
        }
        Waypoint w = group.get(selectedIndex);
        group.set(selectedIndex, w.withPos(axis == 0 ? value : w.x(), axis == 1 ? value : w.y(),
                axis == 2 ? value : w.z()));
        coordinateEditError = null;
        recordTypedEdit(new CoordinateEdit(selectedIndex, axis));
    }

    private boolean hasSelectedWaypoint() {
        return selectedIndex >= 0 && selectedIndex < group.size();
    }

    private void selectWaypoint(int index) {
        int next = index >= 0 && index < group.size() ? index : -1;
        if (next != selectedIndex) dungeonTypePickerIndex = -1;
        selectedIndex = next;
        coordinateEditError = null;
        syncCoordinateEditors();
    }

    private void syncCoordinateEditors() {
        if (coordXBox == null) return;
        boolean hasSelection = hasSelectedWaypoint();
        for (int axis = 0; axis < 3; axis++) coordinateBox(axis).active = hasSelection;
        moveSelectedHereBtn.active = hasSelection && DungeonRoomWaypointPlacement.canPlaceInCurrentRoom(group);
        if (!hasSelection) {
            coordinateEditorIndex = -1;
            setCoordinateEditorValues("", "", "");
            return;
        }
        if (coordinateEditorIndex == selectedIndex) return;
        Waypoint w = group.get(selectedIndex);
        var numbers = rowText.numbers();
        coordinateEditorIndex = selectedIndex;
        setCoordinateEditorValues(numbers.integer(w.x()), numbers.integer(w.y()), numbers.integer(w.z()));
    }

    private void setCoordinateEditorValues(String x, String y, String z) {
        syncingCoordinateEditors = true;
        try {
            coordXBox.setValue(x);
            coordYBox.setValue(y);
            coordZBox.setValue(z);
        } finally {
            syncingCoordinateEditors = false;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Waypoint actions

    private void moveSelectedHere() {
        if (!hasSelectedWaypoint()) return;
        WaypointGroup editTarget = durableEditTarget();
        if (editTarget == null || selectedIndex >= editTarget.size()) return;
        LocalPlayer p = minecraft.player;
        if (p == null) return;
        PlayerWaypointPlacement.BlockPosition pos = PlayerWaypointPlacement.fromPlayer(p.getX(), p.getY(), p.getZ(), config);
        if (!DungeonRoomWaypointPlacement.moveWaypointToStoredPosition(editTarget, selectedIndex,
                pos.x(), pos.y(), pos.z())) {
            coordinateEditError = DungeonRoomWaypointPlacement.unavailableMessage(editTarget).getString();
            return;
        }
        coordinateEditorIndex = -1;
        syncCoordinateEditors();
        recordEdit();
    }

    private void addNamedHere() {
        if (!CrystalHollowsStructureRoutes.isStructureRoute(group)
                && !DungeonRoomWaypointPlacement.canPlaceInCurrentRoom(group)) {
            coordinateEditError = DungeonRoomWaypointPlacement.unavailableMessage(group).getString();
            return;
        }
        AddNamedWaypointScreen.open(this, manager, config, group);
    }

    private int defaultNewWaypointFlags(int x, int y, int z) {
        return isDungeonRoomGroup() ? DungeonWaypointSkipRules.defaultFlagsAt(x, y, z) : 0;
    }

    private Waypoint newWaypointAtPlayer(WaypointGroup target) {
        LocalPlayer p = minecraft.player;
        if (p == null) return null;
        PlayerWaypointPlacement.BlockPosition pos = PlayerWaypointPlacement.fromPlayer(p.getX(), p.getY(), p.getZ(), config);
        Waypoint stored = DungeonRoomWaypointPlacement.editorDefaultWaypoint(target, new Waypoint(
                pos.x(), pos.y(), pos.z(), "", config.defaultWaypointColor(),
                defaultNewWaypointFlags(pos.x(), pos.y(), pos.z()), 0.0));
        if (stored == null) {
            coordinateEditError = DungeonRoomWaypointPlacement.unavailableMessage(target).getString();
        }
        return stored;
    }

    private void addHere() {
        WaypointGroup editTarget = durableEditTarget();
        if (editTarget == null || minecraft.player == null) return;
        Waypoint stored = newWaypointAtPlayer(editTarget);
        if (stored == null) return;
        editTarget.add(stored);
        int newIndex = editTarget.size() - 1;
        new WaypointAddFlow(manager).afterWaypointAdded(editTarget, newIndex, config.showWaypointChatShareButtons());
        skipAheadBtn.setMessage(skipAheadLabel());
        if (editTarget == group) selectWaypoint(newIndex);
        recordEdit();
    }

    private void addSubwaypointHere(int parentIndex) {
        if (minecraft.player == null || parentIndex < 0 || parentIndex >= group.size()
                || group.isSubwaypoint(parentIndex)) return;
        Waypoint stored = newWaypointAtPlayer(group);
        if (stored == null) return;
        int at = group.childEndExclusive(parentIndex);
        group.insert(at, stored.withSubwaypoint(true));
        new WaypointAddFlow(manager).afterWaypointAdded(group, at, config.showWaypointChatShareButtons());
        skipAheadBtn.setMessage(skipAheadLabel());
        selectWaypoint(at);
        recordEdit();
    }

    private WaypointGroup durableEditTarget() {
        WaypointGroup editTarget = DungeonRoomRouteLibrary.durableEditTarget(manager, group);
        if (editTarget == null) {
            coordinateEditError = Component.translatable(
                    "waypointer.screen.group_edit.downloaded_route_read_only").getString();
        }
        return editTarget;
    }

    private void removeSelected() {
        if (!hasSelectedWaypoint()) return;
        if (editingIndex() == selectedIndex) cancelLabelEdit();
        else commitLabelEdit();
        dungeonTypePickerIndex = -1;
        int removedIndex = selectedIndex;
        group.remove(removedIndex);
        coordinateEditorIndex = -1;
        selectWaypoint(selectedIndexAfterRemoval(removedIndex, group.size()));
        recordEdit();
    }

    private void moveSelected(int delta) {
        commitLabelEdit();
        dungeonTypePickerIndex = -1;
        int movedTo = moveWaypointSelection(group, selectedIndex, delta);
        if (movedTo == selectedIndex) return;
        selectWaypoint(movedTo);
        recordEdit();
    }

    private void export() {
        ExportScreen.openForGroup(this, config, manager, group);
    }

    private void publish() {
        if (CatalogPublishFormModel.unsafeDungeonRoute(group)) return;
        WaypointGroup editTarget = durableEditTarget();
        if (editTarget == null || editTarget.isEmpty()) return;
        if (parent instanceof WaypointerScreen main && !main.acceptsPublishDraft(editTarget)) return;
        if (parent instanceof WaypointerScreen main && main.addToPublishDraft(editTarget)) return;
        RoutePublishScreen.open(this, services, editTarget);
    }

    private void toggleAnyOrder(int index) {
        if (index < 0 || index >= group.size()) return;
        Waypoint waypoint = group.get(index);
        group.set(index, waypoint.withFlags(waypoint.flags() ^ Waypoint.FLAG_STEP_ANY_ORDER));
        recordEdit();
    }

    private void setCurrentWaypoint(int index) {
        selectWaypoint(index);
        DungeonRoomRouteLibrary.setManualCurrentIndex(manager, group, index);
        recordEdit();
    }

    private void toggleSubwaypointAt(int index) {
        if (!group.toggleSubwaypoint(index)) return;
        if (group.isSubwaypoint(index)) disableSkipAheadForSequencingEdit();
        coordinateEditorIndex = -1;
        syncCoordinateEditors();
        recordEdit();
    }

    private void toggleDungeonType(int typeIndex) {
        if (dungeonTypePickerIndex < 0 || dungeonTypePickerIndex >= group.size()
                || typeIndex < 0 || typeIndex >= DungeonWaypointType.values().length) return;
        Waypoint waypoint = group.get(dungeonTypePickerIndex);
        group.set(dungeonTypePickerIndex, DungeonWaypointType.values()[typeIndex].selectExclusive(waypoint));
        recordEdit();
    }

    private void toggleWaypointFlag(int index, int flag) {
        if (index < 0 || index >= group.size() || flag == 0) return;
        Waypoint waypoint = group.get(index);
        group.set(index, waypoint.withFlags(waypoint.flags() ^ flag));
        recordEdit();
    }

    private void openWaypointColorPicker(int index) {
        if (index < 0 || index >= group.size()) return;
        waypointColorPickerState = WaypointColorPickerState.forTarget(group, index);
        ColorPickerScreen.openWaypoint(this, Component.translatable(
                        "waypointer.screen.group_edit.picker.waypoint", rowText.numbers().integer(index + 1)),
                group.get(index).color(), waypointColorPickerState, this::onWaypointColorPicked);
    }

    private void onWaypointColorPicked(int picked) {
        WaypointColorPickerState state = waypointColorPickerState;
        waypointColorPickerState = null;
        if (state == null || !state.applyColor(group, picked)) return;
        group.setPaintEnabled(false);
        recordEdit();
        refreshFromGroup();
    }

    private void unlockWaypointColor(int index) {
        if (index < 0 || index >= group.size()) return;
        group.unlockWaypointColor(index);
        recordEdit();
    }

    private void showNotice(Component notice) {
        lookNotice = notice;
        lookNoticeUntil = System.currentTimeMillis() + NOTICE_MS;
    }

    private void copyWaypointId(String waypointId) {
        if (SafeClipboard.set(waypointId)) {
            copiedWaypointId = waypointId;
            copiedWaypointIdUntil = System.currentTimeMillis() + NOTICE_MS;
        } else {
            showNotice(Component.translatable("waypointer.common.copy_failed"));
        }
    }

    private WaypointGroup idSource() {
        if (RouteIds.routeId(group) != null) return group;
        WaypointGroup stored = DungeonRoomRouteLibrary.durableEditTarget(manager, group);
        return stored != null && stored.size() == group.size() ? stored : null;
    }

    private String waypointId(int index) {
        WaypointGroup source = idSource();
        return source == null ? null : RouteIds.waypointId(source, index);
    }

    private boolean isDungeonRoomGroup() {
        return group.routeKind() == WaypointGroup.RouteKind.DUNGEON;
    }

    // ---------------------------------------------------------------------------------------
    // Context menu

    private void openWaypointMenu(int index, double anchorX, double anchorY) {
        if (index < 0 || index >= group.size()) return;
        commitLabelEdit();
        Waypoint waypoint = group.get(index);
        boolean subwaypoint = group.isSubwaypoint(index);
        boolean editable = DungeonRoomRouteLibrary.durableEditTarget(manager, group) == group;
        String roomCopy = Component.translatable("waypointer.screen.group_edit.menu.appearance.room_copy").getString();
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.goto"),
                null, () -> setCurrentWaypoint(index)).withIcon(Icons.Icon.TARGET));
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.rename"),
                ContextMenuOverlay.hint("double_click"), () -> beginLabelEdit(index)).withIcon(Icons.Icon.PENCIL));
        items.add(ContextMenuOverlay.Item.of(Component.translatable(waypoint.isDisabled()
                                ? "waypointer.screen.group_edit.menu.enable"
                                : "waypointer.screen.group_edit.menu.disable"),
                ContextMenuOverlay.hint("middle_click"), () -> {
                    if (group.toggleWaypointDisabled(index)) recordEdit();
                }).withIcon(waypoint.isDisabled() ? Icons.Icon.EYE : Icons.Icon.EYE_OFF));

        Component subwaypointLabel = Component.translatable(subwaypoint
                ? "waypointer.screen.group_edit.menu.subwaypoint_off"
                : "waypointer.screen.group_edit.menu.subwaypoint_on");
        Icons.Icon subwaypointIcon = subwaypoint ? Icons.Icon.SUB_FILLED : Icons.Icon.SUB_SMALL;
        items.add((!subwaypoint && !group.canMakeSubwaypoint(index)
                ? ContextMenuOverlay.Item.disabled(subwaypointLabel, Component.translatable(index == 0
                        ? "waypointer.screen.group_edit.menu.subwaypoint_first"
                        : "waypointer.screen.group_edit.menu.subwaypoint_no_main").getString())
                : ContextMenuOverlay.Item.of(subwaypointLabel, ContextMenuOverlay.hint("shift_right_click"),
                        () -> toggleSubwaypointAt(index))).withIcon(subwaypointIcon));

        int subwaypointParent = subwaypoint ? group.parentMainIndex(index) : index;
        Component addSubLabel = Component.translatable("waypointer.screen.group_edit.menu.add_subwaypoint");
        items.add((subwaypointParent >= 0 && editable
                ? ContextMenuOverlay.Item.of(addSubLabel, null, () -> addSubwaypointHere(subwaypointParent))
                : ContextMenuOverlay.Item.disabled(addSubLabel, roomCopy)).withIcon(Icons.Icon.PLUS));
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.reposition"),
                ContextMenuOverlay.hint("shift_click"),
                () -> services.repositionMode().start(manager, config, group, index)).withIcon(Icons.Icon.PIN));
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.color"),
                null, () -> openWaypointColorPicker(index)).withIcon(Icons.Icon.DOT));
        if (waypoint.hasFlag(Waypoint.FLAG_LOCKED_COLOR)) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.color_reset"),
                    ContextMenuOverlay.hint("shift_click_color"), () -> unlockWaypointColor(index))
                    .withIcon(Icons.Icon.RESET));
        }

        AppearanceTarget look = waypointAppearanceTarget(index);
        int lookCount = look == null ? 0 : look.scope().count();
        Component lookLabel = Component.translatable("waypointer.screen.group_edit.menu.appearance");
        items.add((look == null
                ? ContextMenuOverlay.Item.disabled(lookLabel, roomCopy)
                : ContextMenuOverlay.Item.of(lookLabel, lookCount == 0 ? null
                        : Component.translatable("waypointer.screen.appearance.set_count", lookCount).getString(),
                        () -> openAppearance(look))).withIcon(Icons.Icon.BRUSH));
        if (look != null) items.addAll(WaypointerScreen.lookClipboardItems(look, this::showNotice));

        if (group.usesDungeonSteps()) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.types"),
                    null, () -> dungeonTypePickerIndex = index).withIcon(Icons.Icon.TAG));
            if (subwaypoint && (waypoint.flags() & Waypoint.DUNGEON_COMPLETION_FLAGS) != 0) {
                Component orderLabel = Component.translatable(waypoint.hasFlag(Waypoint.FLAG_STEP_ANY_ORDER)
                        ? "waypointer.screen.group_edit.menu.in_order"
                        : "waypointer.screen.group_edit.menu.any_order");
                items.add((editable
                        ? ContextMenuOverlay.Item.of(orderLabel, null, () -> toggleAnyOrder(index))
                        : ContextMenuOverlay.Item.disabled(orderLabel, roomCopy)).withIcon(Icons.Icon.PREV_NEXT));
            }
        }
        String waypointId = waypointId(index);
        if (waypointId != null) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.copy_id"),
                    waypointId, () -> copyWaypointId(waypointId)).withIcon(Icons.Icon.SHARE));
        }
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.group_edit.menu.remove"),
                null, () -> {
                    selectWaypoint(index);
                    removeSelected();
                }).withIcon(Icons.Icon.TRASH));

        contextMenu.openAt(font, items, anchorX, anchorY,
                layout.mainLeft(), PAD_OUTER, layout.mainRight(), height - PAD_OUTER);
    }

    // ---------------------------------------------------------------------------------------
    // Rendering

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (peeking && minecraft.level != null) return;
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        refreshHeaderText();
        boolean overlayOpen = contextMenu.isOpen() || dungeonTypePickerIndex >= 0;
        int bx = overlayOpen ? -1 : mouseX;
        int by = overlayOpen ? -1 : mouseY;
        // Header and footer buttons; the sidebar and the name editor are input-only and drawn below.
        super.extractRenderState(g, bx, by, partial);

        renderHeader(g, bx, by);
        GroupEditRows rows = rows();
        renderSidebarPanel(g);
        if (!peeking) {
            int editing = editingIndex();
            // The waypoint being renamed was removed by something other than this screen.
            if (labelEdit != null && editing < 0) stopLabelEdit();
            if (editing >= 0) positionLabelEditor(rows, editing);
            rowRenderer.renderList(g, rows, routeScroll, editing, labelEditorRect(), rowDrag(), bx, by);
            if (labelEditor.visible) {
                // The editor sits on a row, so it scrolls out of the list with it.
                g.enableScissor(layout.mainLeft(), layout.top(), layout.mainRight(), layout.bottom());
                labelEditor.extractRenderState(g, bx, by, partial);
                g.disableScissor();
            }
            rowRenderer.renderPicker(g, rows, mouseX, mouseY);
        }
        for (SidebarSlot slot : sidebarSlots) {
            if (slot.widget().visible) slot.widget().extractRenderState(g, bx, by, partial);
        }

        if (contextMenu.isOpen()) {
            contextMenu.render(g, font, mouseX, mouseY);
        } else if (headerInfoButton().contains(bx, by)) {
            Tooltips.drawInfo(g, font, Component.translatable("waypointer.screen.group_edit.info.title").getString(),
                    routeInfoLabels(isDungeonRoomGroup()).toArray(new String[0]),
                    routeInfoDescriptions(isDungeonRoomGroup()).toArray(new String[0]),
                    ROUTE_INFO_LABEL_COLORS, bx, by, width - PAD_OUTER, layout.bottom());
        } else if (!peeking) {
            Component tooltip = rowRenderer.tooltipAt(rows, bx, by);
            if (tooltip == null && config.showRouteIdsInMenus()) {
                int hovered = rows.rowIndexAt(bx, by);
                String id = hovered < 0 ? null : waypointId(hovered);
                if (id != null && bx < layout.rowLeft() + rowText.coordinateColumnOffset()) {
                    tooltip = Component.translatable("waypointer.screen.group_edit.id_hover", id);
                }
            }
            if (tooltip != null) Tooltips.show(g, font, tooltip, bx, by);
        }
    }

    private void renderHeader(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.text(font, headerClippedTitle, PAD_OUTER, PAD_OUTER, TEXT, false);
        Rect info = headerInfoButton();
        boolean infoHovered = info.contains(mouseX, mouseY);
        if (infoHovered) g.requestCursor(CursorTypes.POINTING_HAND);
        Tooltips.drawInfoButton(g, font, info.x(), info.y(), info.width(), infoHovered);

        long now = System.currentTimeMillis();
        if (coordinateEditError != null) {
            g.text(font, coordinateEditError, PAD_OUTER, NOTICE_Y, DANGER, false);
        } else if (lookNotice != null && now < lookNoticeUntil) {
            g.text(font, lookNotice, PAD_OUTER, NOTICE_Y, TEXT_DIM, false);
        } else if (copiedWaypointId != null && now < copiedWaypointIdUntil) {
            g.text(font, Component.translatable("waypointer.screen.main.copied_id", copiedWaypointId),
                    PAD_OUTER, NOTICE_Y, TEXT_DIM, false);
        } else if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            g.text(font, Component.translatable("waypointer.screen.group_edit.structure_coordinates"),
                    PAD_OUTER, NOTICE_Y, TEXT_DIM, false);
        }
    }

    private void renderSidebarPanel(GuiGraphicsExtractor g) {
        int x1 = layout.sidebarLeft();
        int x2 = layout.sidebarRight();
        g.fill(x1, layout.top(), x2, layout.bottom(), Surfaces.translucent(SIDEBAR_BG));
        g.fill(x2, layout.top(), x2 + 1, layout.bottom(), BORDER);

        if (radiusMinusBtn.visible && radiusPlusBtn.visible) {
            int inlineLeft = radiusMinusBtn.getRight();
            int inlineRight = radiusPlusBtn.getX();
            String text = Component.translatable("waypointer.screen.group_edit.radius",
                    rowText.numbers().oneDecimal(group.defaultRadius())).getString();
            g.text(font, text, inlineLeft + (inlineRight - inlineLeft - font.width(text)) / 2,
                    GuiTokens.opticalTextY(radiusMinusBtn.getY(), BTN_H), TEXT, false);
        }
        sidebarScroll.drawBar(g, x2 - 1, layout.sidebarViewportTop(), layout.sidebarViewportHeight(),
                sidebarScroll.isDragging());
    }

    private GroupEditRowRenderer.RowDrag rowDrag() {
        if (!draggingWaypoint || dragWaypointIndex < 0 || dragWaypointIndex >= group.size()) return null;
        int blockSize = group.isSubwaypoint(dragWaypointIndex) ? 1
                : group.childEndExclusive(dragWaypointIndex) - dragWaypointIndex;
        return new GroupEditRowRenderer.RowDrag(dragWaypointIndex, blockSize, waypointDropSlot);
    }

    static CursorType rowCursor(GroupEditInputRouter.ActionType clickAction, boolean overLabelText) {
        return switch (clickAction) {
            case OPEN_DUNGEON_TYPE_PICKER, TOGGLE_WAYPOINT_CONTROL, TOGGLE_SUBWAYPOINT_STYLE,
                 EDIT_COLOR, UNLOCK_COLOR, BEGIN_ROUTE_SCROLLBAR_DRAG -> CursorTypes.POINTING_HAND;
            default -> overLabelText ? CursorTypes.IBEAM : null;
        };
    }

    /** The open dungeon type picker's frame, or null. */
    GroupEditRows.PickerBounds dungeonTypePickerBounds() {
        return rows().pickerBounds();
    }

    static GroupEditRows.PickerCell dungeonTypePickerCell(GroupEditRows.PickerBounds bounds, int index) {
        return GroupEditRows.pickerCell(bounds, index);
    }

    // ---------------------------------------------------------------------------------------
    // Mouse

    private boolean inPeekedList(double mouseX, double mouseY) {
        return peeking && layout.inMain(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        clearWaypointDrag();
        if (contextMenu.isOpen() && contextMenu.mouseClicked(event.x(), event.y())) return true;
        if (inPeekedList(event.x(), event.y())) return true;
        int selectedBeforeClick = selectedIndex;
        if (labelEdit != null && !labelEditorRect().contains(event.x(), event.y())) commitLabelEdit();

        GroupEditInputRouter.Pointer pointer = new GroupEditInputRouter.Pointer(
                event.x(), event.y(), event.button(), event.hasShiftDown(), doubleClick);
        GroupEditInputRouter.Action action = GroupEditInputRouter.beforeWidgets(pointer,
                new GroupEditInputRouter.State(dungeonTypePickerIndex >= 0, selectedIndex), rows());
        if (action.handledBeforeWidgets()) return applyInputAction(action, pointer, selectedBeforeClick);
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() == MOUSE_BUTTON_LEFT && isOverSidebarBar(event.x(), event.y())) {
            return sidebarScroll.beginDrag(event.y(), layout.sidebarViewportTop(), layout.sidebarViewportHeight());
        }
        GroupEditInputRouter.Action rowAction = GroupEditInputRouter.afterWidgets(pointer,
                new GroupEditInputRouter.State(dungeonTypePickerIndex >= 0, selectedIndex), rows());
        return applyInputAction(rowAction, pointer, selectedBeforeClick);
    }

    private boolean isOverSidebarBar(double x, double y) {
        return sidebarScroll.isOverBar(x, y, layout.sidebarRight() - 1,
                layout.sidebarViewportTop(), layout.sidebarViewportHeight());
    }

    private boolean applyInputAction(GroupEditInputRouter.Action action, GroupEditInputRouter.Pointer pointer,
                                     int selectedBeforeClick) {
        int index = action.rowIndex();
        switch (action.type()) {
            case NONE -> {
                return false;
            }
            case CONSUME -> {
                return true;
            }
            case SELECT_DUNGEON_TYPE -> {
                toggleDungeonType(action.typeIndex());
                playUiClickSound();
            }
            case CLOSE_DUNGEON_PICKER_WITH_SOUND -> {
                dungeonTypePickerIndex = -1;
                playUiClickSound();
            }
            case CLOSE_DUNGEON_PICKER -> dungeonTypePickerIndex = -1;
            case OPEN_CONTEXT_MENU -> {
                selectWaypoint(index);
                openWaypointMenu(index, pointer.x(), pointer.y());
                recordRowClick(index, selectedBeforeClick, pointer, "right-click-row", "open-menu");
            }
            case BEGIN_ROUTE_SCROLLBAR_DRAG -> {
                return routeScroll.beginDrag(pointer.y(), layout.listTop(), layout.listHeight());
            }
            case TOGGLE_DISABLED -> {
                selectWaypoint(index);
                if (group.toggleWaypointDisabled(index)) {
                    recordEdit();
                    playUiClickSound();
                }
                recordRowClick(index, selectedBeforeClick, pointer, "middle-click-row",
                        group.isWaypointDisabled(index) ? "disable" : "enable");
            }
            case TOGGLE_SUBWAYPOINT -> {
                selectWaypoint(index);
                toggleSubwaypointAt(index);
                recordRowClick(index, selectedBeforeClick, pointer, "right-click-row", "toggle-subwaypoint");
            }
            case OPEN_DUNGEON_TYPE_PICKER -> {
                selectWaypoint(index);
                dungeonTypePickerIndex = index;
                playUiClickSound();
            }
            case TOGGLE_WAYPOINT_CONTROL -> {
                WaypointControl control = action.control();
                toggleWaypointFlag(index, control.flagFor(group.usesDungeonSteps()));
                selectWaypoint(index);
                playUiClickSound();
                recordRowClick(index, selectedBeforeClick, pointer, "waypoint-control",
                        "toggle-control-" + control.name().toLowerCase(Locale.ROOT));
            }
            case TOGGLE_SUBWAYPOINT_STYLE -> {
                SubwaypointStyle style = action.style();
                if (group.isSubwaypoint(index)) toggleWaypointFlag(index, style.flag);
                selectWaypoint(index);
                playUiClickSound();
                recordRowClick(index, selectedBeforeClick, pointer, "subwaypoint-style",
                        "toggle-style-" + style.name().toLowerCase(Locale.ROOT));
            }
            case REPOSITION -> {
                selectWaypoint(index);
                services.repositionMode().start(manager, config, group, index);
                recordRowClick(index, selectedBeforeClick, pointer, "shift-row", "start-edit-move");
            }
            case UNLOCK_COLOR, EDIT_COLOR -> {
                playUiClickSound();
                if (action.type() == GroupEditInputRouter.ActionType.UNLOCK_COLOR) unlockWaypointColor(index);
                else openWaypointColorPicker(index);
                selectWaypoint(index);
                recordRowClick(index, selectedBeforeClick, pointer, "color-swatch",
                        pointer.shiftDown() ? "unlock-or-edit-color" : "edit-color");
            }
            case SELECT, RENAME -> {
                selectWaypoint(index);
                boolean rename = action.type() == GroupEditInputRouter.ActionType.RENAME;
                if (rename) {
                    beginLabelEdit(index);
                } else if (!pointer.shiftDown()) {
                    dragWaypointIndex = index;
                    waypointDragStartX = pointer.x();
                    waypointDragStartY = pointer.y();
                }
                recordRowClick(index, selectedBeforeClick, pointer, "waypoint-row",
                        rename ? "rename"
                                : pointer.doubleClick()
                                        ? "double-click ignored: waypoint was not already selected"
                                        : "select");
            }
        }
        return true;
    }

    private void recordRowClick(int index, int selectedBeforeClick, GroupEditInputRouter.Pointer pointer,
                                String gesture, String action) {
        DebugEventLog.record("GroupEditScreen", "waypoint", waypointDebugId(index), index,
                selectionDebugLabel(selectedBeforeClick), selectionDebugLabel(selectedIndex),
                pointer.doubleClick(), pointer.shiftDown(), false, gesture, action);
    }

    private String selectionDebugLabel(int index) {
        return index < 0 || index >= group.size() ? "(none)" : "#" + index;
    }

    private String waypointDebugId(int index) {
        if (index < 0 || index >= group.size()) return "(none)";
        Waypoint waypoint = group.get(index);
        return "#" + index + "@" + waypoint.x() + "," + waypoint.y() + "," + waypoint.z();
    }

    private void playUiClickSound() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event.button() == MOUSE_BUTTON_LEFT && routeScroll.drag(event.y(), layout.listTop(), layout.listHeight())) {
            return true;
        }
        if (event.button() == MOUSE_BUTTON_LEFT
                && sidebarScroll.drag(event.y(), layout.sidebarViewportTop(), layout.sidebarViewportHeight())) {
            refreshSidebarWidgets();
            return true;
        }
        if (dragWaypointIndex >= 0 && event.button() == MOUSE_BUTTON_LEFT) {
            double distanceX = event.x() - waypointDragStartX;
            double distanceY = event.y() - waypointDragStartY;
            if (!draggingWaypoint && !Pointer.isDrag(distanceX, distanceY)) {
                return false;
            }
            draggingWaypoint = true;
            updateWaypointDropSlot(event.x(), event.y());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragWaypointIndex >= 0 && event.button() == MOUSE_BUTTON_LEFT) {
            boolean consumed = draggingWaypoint;
            if (consumed) {
                updateWaypointDropSlot(event.x(), event.y());
                int movedTo = dropWaypointSelection(group, dragWaypointIndex, waypointDropSlot);
                if (movedTo != dragWaypointIndex) {
                    coordinateEditorIndex = -1;
                    selectWaypoint(movedTo);
                    recordEdit();
                }
            }
            clearWaypointDrag();
            if (consumed) return true;
        }
        if (event.button() == MOUSE_BUTTON_LEFT && (routeScroll.isDragging() || sidebarScroll.isDragging())) {
            routeScroll.endDrag();
            sidebarScroll.endDrag();
            return true;
        }
        return super.mouseReleased(event);
    }

    private void clearWaypointDrag() {
        dragWaypointIndex = -1;
        draggingWaypoint = false;
        waypointDropSlot = -1;
    }

    private void updateWaypointDropSlot(double mouseX, double mouseY) {
        int slot = rows().dropSlotAt(mouseX, mouseY);
        waypointDropSlot = slot < 0 ? -1 : waypointDropSlot(group, dragWaypointIndex, slot);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horiz, double vert) {
        if (contextMenu.mouseScrolled(vert)) return true;
        dungeonTypePickerIndex = -1;
        contextMenu.close();
        if (inPeekedList(mouseX, mouseY)) return true;
        int coordinateAxis = coordinateAxisAt(mouseX, mouseY);
        if (coordinateAxis >= 0) {
            scrollCoordinate(coordinateAxis, vert);
            return true;
        }
        if (layout.inSidebar(mouseX, mouseY)) {
            if (sidebarScroll.scroll(vert, SIDEBAR_SCROLL_STEP)) refreshSidebarWidgets();
            return true;
        }
        if (!layout.inMain(mouseX, mouseY)) return false;
        commitLabelEdit();
        syncRouteScroll();
        routeScroll.scroll(vert, ROW_PITCH);
        if (draggingWaypoint) updateWaypointDropSlot(mouseX, mouseY);
        return true;
    }

    // ---------------------------------------------------------------------------------------
    // Keyboard and focus

    @Override
    public boolean keyPressed(KeyEvent event) {
        int k = event.key();
        // The open menu holds row indices: it must close before undo or redo can move rows under it.
        if (contextMenu.keyPressed(k)) return true;
        if (!(getFocused() instanceof EditBox) && event.hasControlDown()
                && (k == InputCompat.KEY_Z || k == InputCompat.KEY_Y)) {
            restoreEdit(k == InputCompat.KEY_Y || event.hasShiftDown());
            return true;
        }
        if (!peeking && k == KEY_MENU && hasSelectedWaypoint()) {
            openWaypointMenu(selectedIndex, layout.mainLeft() + GAP_SECTION, rows().rowTop(selectedIndex) + ROW_H);
            return true;
        }
        if (k == KEY_ESCAPE && dungeonTypePickerIndex >= 0) {
            dungeonTypePickerIndex = -1;
            return true;
        }
        if (labelEdit != null) {
            if (k == KEY_ESCAPE) {
                cancelLabelEdit();
                return true;
            }
            if (k == KEY_ENTER || k == KEY_KP_ENTER) {
                commitLabelEdit();
                return true;
            }
        }
        if (k == KEY_ESCAPE && isSidebarTextField(getFocused())) {
            clearFocus();
            return true;
        }
        if (k == KEY_TAB && focusAdjacentSidebarWidget(event.hasShiftDown())) return true;
        return super.keyPressed(event);
    }

    private boolean isSidebarTextField(GuiEventListener listener) {
        return listener != null && (listener == nameBox || listener == coordXBox
                || listener == coordYBox || listener == coordZBox);
    }

    private boolean focusAdjacentSidebarWidget(boolean backwards) {
        int focusedIndex = -1;
        for (int i = 0; i < sidebarSlots.size(); i++) {
            if (sidebarSlots.get(i).widget() == getFocused()) {
                focusedIndex = i;
                break;
            }
        }
        if (focusedIndex < 0) return false;
        int step = backwards ? -1 : 1;
        for (int i = focusedIndex + step; i >= 0 && i < sidebarSlots.size(); i += step) {
            SidebarSlot target = sidebarSlots.get(i);
            if (!target.widget().active) continue;
            int top = target.homeY() - layout.sidebarViewportTop();
            sidebarScroll.ensureVisible(top, top + target.widget().getHeight());
            refreshSidebarWidgets();
            focusWidget(target.widget());
            return true;
        }
        return false;
    }

    private void focusWidget(AbstractWidget widget) {
        if (getFocused() instanceof AbstractWidget focused) focused.setFocused(false);
        setFocused(widget);
        widget.setFocused(true);
    }

    // ---------------------------------------------------------------------------------------
    // Inline name editor

    /** The row being renamed now, or -1. Follows the waypoint if rows moved underneath it. */
    private int editingIndex() {
        return labelEdit == null ? -1 : labelEdit.indexIn(group);
    }

    private void beginLabelEdit(int index) {
        if (index < 0 || index >= group.size()) return;
        selectWaypoint(index);
        labelEdit = LabelEditSession.begin(group, index);
        showLabelEditor(index, group.get(index).name());
    }

    private void showLabelEditor(int index, String value) {
        positionLabelEditor(rows(), index);
        labelEditor.setValue(value);
        labelEditor.moveCursorToEnd(false);
        labelEditor.setVisible(true);
        focusWidget(labelEditor);
    }

    private void commitLabelEdit() {
        if (labelEdit == null) return;
        int index = editingIndex();
        if (index >= 0) {
            Waypoint w = group.get(index);
            String newName = labelEditor.getValue();
            if (!w.name().equals(newName)) {
                group.set(index, w.withName(newName));
                recordEdit();
            }
        }
        stopLabelEdit();
    }

    private void cancelLabelEdit() {
        stopLabelEdit();
    }

    private void stopLabelEdit() {
        labelEdit = null;
        if (labelEditor == null) return;
        labelEditor.setVisible(false);
        labelEditor.setFocused(false);
        if (getFocused() == labelEditor) setFocused(null);
        labelEditor.setValue("");
    }

    private void positionLabelEditor(GroupEditRows rows, int index) {
        int[] span = rowRenderer.labelTextSpan(rows, index);
        labelEditor.setX(span[0]);
        labelEditor.setY(rows.rowTop(index) + 1);
        labelEditor.setWidth(labelEditorWidth(span[0], span[1]));
    }

    private Rect labelEditorRect() {
        if (labelEditor == null || !labelEditor.visible) return new Rect(0, 0, 0, 0);
        return new Rect(labelEditor.getX(), labelEditor.getY(), labelEditor.getWidth(), BTN_H);
    }

    // ---------------------------------------------------------------------------------------
    // Rebuild memory

    private enum FocusedField { NONE, NAME, COORD_X, COORD_Y, COORD_Z, LABEL }

    /** What a widget rebuild would otherwise lose: typed text, carets and focus. */
    private record EditorResume(FocusedField focus, int nameCursor, String[] coordinates, int[] coordinateCursors,
                                int coordinateIndex, String label, int labelCursor) {
    }

    private EditorResume captureResume() {
        if (nameBox == null) return null;
        GuiEventListener focused = getFocused();
        FocusedField focus = focused == nameBox ? FocusedField.NAME
                : focused == coordXBox ? FocusedField.COORD_X
                : focused == coordYBox ? FocusedField.COORD_Y
                : focused == coordZBox ? FocusedField.COORD_Z
                : focused == labelEditor && labelEditor.visible ? FocusedField.LABEL
                : FocusedField.NONE;
        String[] coordinates = null;
        int[] cursors = new int[3];
        if (hasSelectedWaypoint() && coordinateEditorIndex == selectedIndex) {
            coordinates = new String[3];
            for (int axis = 0; axis < 3; axis++) {
                coordinates[axis] = coordinateBox(axis).getValue();
                cursors[axis] = coordinateBox(axis).getCursorPosition();
            }
        }
        boolean labelOpen = labelEdit != null && labelEditor.visible;
        return new EditorResume(focus, nameBox.getCursorPosition(), coordinates, cursors, selectedIndex,
                labelOpen ? labelEditor.getValue() : null, labelOpen ? labelEditor.getCursorPosition() : 0);
    }

    private void restoreResume(EditorResume resume) {
        if (resume == null) return;
        nameBox.moveCursorTo(Math.min(resume.nameCursor(), nameBox.getValue().length()), false);
        if (resume.coordinates() != null && resume.coordinateIndex() == selectedIndex && hasSelectedWaypoint()) {
            setCoordinateEditorValues(resume.coordinates()[0], resume.coordinates()[1], resume.coordinates()[2]);
            coordinateEditorIndex = selectedIndex;
            for (int axis = 0; axis < 3; axis++) {
                EditBox box = coordinateBox(axis);
                box.moveCursorTo(Math.min(resume.coordinateCursors()[axis], box.getValue().length()), false);
            }
        }
        if (resume.label() != null && labelEditor.visible) {
            labelEditor.setValue(resume.label());
            labelEditor.moveCursorTo(Math.min(resume.labelCursor(), resume.label().length()), false);
        }
        AbstractWidget focusTarget = switch (resume.focus()) {
            case NAME -> nameBox;
            case COORD_X -> coordXBox;
            case COORD_Y -> coordYBox;
            case COORD_Z -> coordZBox;
            case LABEL -> labelEditor.visible ? labelEditor : null;
            case NONE -> null;
        };
        if (focusTarget != null && focusTarget.visible) focusWidget(focusTarget);
    }

    // ---------------------------------------------------------------------------------------
    // Lifecycle

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        lastPublishedName = publishNameChangeIfNeeded(manager, group, lastPublishedName);
        super.removed();
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }
}
