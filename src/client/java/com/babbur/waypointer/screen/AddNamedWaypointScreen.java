package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.dungeon.DungeonRoomWaypointPlacement;
import com.babbur.waypointer.dungeon.DungeonWaypointType;
import com.babbur.waypointer.input.WaypointAddFlow;
import com.babbur.waypointer.placement.PlayerWaypointPlacement;
import com.babbur.waypointer.render.LabelText;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.Tooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BORDER_STRONG;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.opticalTextY;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.GuiTokens.styledCheckbox;

public final class AddNamedWaypointScreen extends Screen {

    private static final int PANEL_W = 280;
    private static final int PANEL_H = 98;
    private static final int OPTIONS_PANEL_H = 158;
    private static final int DUNGEON_OPTIONS_PANEL_H = 174;
    private static final int NAME_BOX_Y = 34;
    private static final int OPTIONS_Y = 66;
    private static final int DUNGEON_TYPE_LABEL_Y = 91;
    private static final int DUNGEON_TYPE_ROW_Y = 104;
    private static final int FOOTER_BUTTON_W = 70;
    private static final int MAX_NAME_LENGTH = 64;
    private static final int DUNGEON_TYPE_BUTTON_SIZE = 20;
    private static final int DUNGEON_TYPE_ROW_WIDTH = PANEL_W - PAD_OUTER * 2;
    private static final int DUNGEON_TYPE_SELECTED_FILL = 0xFF2D6B3E;
    private static final int DUNGEON_TYPE_HOVER_FILL = 0xFF303844;
    private static final int DUNGEON_TYPE_IDLE_FILL = 0xFF20242A;

    private static String rememberedDungeonRoomKey;
    private static DungeonWaypointType rememberedDungeonType;

    /**
     * Where the waypoint goes when it is not placed at the player: the block, its exact
     * (precise) position for small subwaypoints, and the flags to start from.
     */
    record FixedPosition(int x, int y, int z, int preciseX, int preciseY, int preciseZ, int flags) {
        static FixedPosition atBlock(int x, int y, int z, int flags) {
            return new FixedPosition(x, y, z, x * Waypoint.PRECISE_SCALE, y * Waypoint.PRECISE_SCALE,
                    z * Waypoint.PRECISE_SCALE, flags);
        }
    }

    record CreationOptions(boolean subwaypoint, boolean small) {}

    private final Screen parent;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final WaypointGroup targetGroup;
    /** Null when the waypoint is placed where the player stands. */
    private final FixedPosition fixed;
    private final String fixedDungeonRoomIdentity;
    private final boolean showSubtypeOptions;
    private final boolean subwaypointAvailable;
    private final boolean showDungeonTypes;
    private final String dungeonRoomKey;

    private EditBox nameBox;
    private GuiTokens.StyledCheckbox subwaypointCheckbox;
    private GuiTokens.StyledCheckbox smallCheckbox;
    private String enteredName = "";
    private boolean subwaypointSelected;
    private boolean smallSelected;
    private DungeonWaypointType selectedDungeonType;
    private WaypointGroup previewGroup;
    private Component placementError;
    private int panelX;
    private int panelY;
    private int panelH;

    public AddNamedWaypointScreen(Screen parent, ActiveGroupManager manager,
                                  WaypointerConfig config, WaypointGroup targetGroup) {
        this(parent, manager, config, targetGroup, null, false);
    }

    private AddNamedWaypointScreen(Screen parent, ActiveGroupManager manager, WaypointerConfig config,
                                   WaypointGroup targetGroup, FixedPosition fixed, boolean showSubtypeOptions) {
        super(Component.translatable(showSubtypeOptions
                ? "waypointer.screen.add_named.title.waypoint"
                : "waypointer.screen.add_named.title.named"));
        this.parent = parent;
        this.manager = manager;
        this.config = config;
        this.targetGroup = targetGroup;
        this.fixed = fixed;
        boolean dungeonTarget = targetGroup != null
                && targetGroup.routeKind() == WaypointGroup.RouteKind.DUNGEON;
        String roomIdentity = dungeonTarget ? currentDungeonRoomIdentity() : null;
        this.fixedDungeonRoomIdentity = fixed != null ? roomIdentity : null;
        this.showSubtypeOptions = showSubtypeOptions;
        this.subwaypointAvailable = canCreateSubwaypoint(targetGroup);
        this.showDungeonTypes = showSubtypeOptions && dungeonTarget;
        this.dungeonRoomKey = showDungeonTypes ? dungeonRoomSelectionKey(targetGroup, roomIdentity) : null;
        int baseFlags = fixed == null ? 0 : fixed.flags();
        this.selectedDungeonType = showDungeonTypes
                ? selectionForRoom(dungeonRoomKey, DungeonWaypointType.firstType(baseFlags))
                : null;
    }

    public static void open(Screen parent, ActiveGroupManager manager,
                            WaypointerConfig config, WaypointGroup targetGroup) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new AddNamedWaypointScreen(parent, manager, config, targetGroup));
    }

    public static void openAt(Screen parent, ActiveGroupManager manager,
                              WaypointerConfig config, WaypointGroup targetGroup,
                              int x, int y, int z) {
        openAt(parent, manager, config, targetGroup, x, y, z, 0);
    }

    public static void openAt(Screen parent, ActiveGroupManager manager,
                              WaypointerConfig config, WaypointGroup targetGroup,
                              int x, int y, int z, int flags) {
        MinecraftCompat.setScreen(Minecraft.getInstance(), new AddNamedWaypointScreen(parent, manager, config,
                targetGroup, FixedPosition.atBlock(x, y, z, flags), false));
    }

    public static void openWhereLooking(Screen parent, ActiveGroupManager manager,
                                        WaypointerConfig config, WaypointGroup targetGroup,
                                        int x, int y, int z,
                                        int preciseX, int preciseY, int preciseZ,
                                        int flags) {
        MinecraftCompat.setScreen(Minecraft.getInstance(), new AddNamedWaypointScreen(parent, manager, config,
                targetGroup, new FixedPosition(x, y, z, preciseX, preciseY, preciseZ, flags), true));
    }

    @Override
    protected void init() {
        panelH = panelHeight();
        panelX = (width - PANEL_W) / 2;
        panelY = (height - panelH) / 2;
        int inner = panelX + PAD_OUTER;
        int fieldW = PANEL_W - PAD_OUTER * 2;

        nameBox = new EditBox(font, inner, panelY + NAME_BOX_Y, fieldW, BTN_H,
                Component.translatable("waypointer.screen.add_named.name"));
        nameBox.setMaxLength(MAX_NAME_LENGTH);
        nameBox.setValue(enteredName);
        nameBox.setResponder(this::onNameEdited);
        EditBox box = nameBox;
        nameBox.addFormatter((visible, offset) -> LabelText.editorPreview(
                box.getValue(), offset, visible.length(), Theme.ACCENT & 0xFFFFFF));
        addRenderableWidget(nameBox);

        if (showSubtypeOptions) {
            int optionsY = panelY + OPTIONS_Y;
            int subwaypointBoxX = subwaypointBoxX();
            subwaypointCheckbox = styledCheckbox(subwaypointBoxX, optionsY, BTN_H,
                    subwaypointLabel(), subwaypointSelected, this::onSubwaypointChanged, null);
            addRenderableWidget(subwaypointCheckbox);

            int smallBoxX = smallLabelX() + font.width(smallLabel()) + GAP_TIGHT;
            smallCheckbox = styledCheckbox(smallBoxX, optionsY, BTN_H,
                    smallLabel(), smallSelected, this::onSmallChanged, null);
            addRenderableWidget(smallCheckbox);
            updateSubtypeControls();
        }

        int footerY = panelY + panelH - BTN_H - PAD_OUTER / 2;
        int confirmX = panelX + PANEL_W - PAD_OUTER - FOOTER_BUTTON_W;
        addRenderableWidget(styledButton(confirmX - GAP - FOOTER_BUTTON_W, footerY, FOOTER_BUTTON_W, BTN_H,
                Component.translatable("gui.cancel"), button -> onClose(), null));
        addRenderableWidget(styledButton(confirmX, footerY, FOOTER_BUTTON_W, BTN_H,
                Component.translatable("waypointer.screen.add_named.confirm"), button -> createAndClose(), null));
        updatePreview();
    }

    @Override
    protected void setInitialFocus() {
        setInitialFocus(nameBox);
    }

    private Component subwaypointLabel() {
        return Component.translatable("waypointer.screen.add_named.subwaypoint");
    }

    private Component smallLabel() {
        return Component.translatable("waypointer.screen.add_named.small");
    }

    private int subwaypointBoxX() {
        return panelX + PAD_OUTER + font.width(subwaypointLabel()) + GAP_TIGHT;
    }

    private int smallLabelX() {
        return subwaypointBoxX() + BTN_H + GAP_SECTION;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + PANEL_W, panelY + panelH);
        g.text(font, getTitle(), panelX + PAD_OUTER, panelY + PAD_OUTER, TEXT, false);
        if (placementError != null) {
            int errorY = panelY + panelH + GAP;
            for (var line : font.split(placementError, PANEL_W - PAD_OUTER * 2)) {
                g.text(font, line, panelX + PAD_OUTER, errorY, DANGER, false);
                errorY += font.lineHeight;
            }
        }

        if (showSubtypeOptions) {
            int labelY = opticalTextY(panelY + OPTIONS_Y, BTN_H);
            g.text(font, subwaypointLabel(), panelX + PAD_OUTER, labelY,
                    subwaypointAvailable ? TEXT : TEXT_MUTED, false);
            g.text(font, smallLabel(), smallLabelX(), labelY, subwaypointSelected ? TEXT : TEXT_MUTED, false);
        }
        if (showDungeonTypes) {
            Component selectedType = selectedDungeonType == null
                    ? Component.translatable("waypointer.screen.add_named.none")
                    : Component.literal(selectedDungeonType.label());
            g.text(font, Component.translatable("waypointer.screen.add_named.waypoint_type", selectedType),
                    panelX + PAD_OUTER, panelY + DUNGEON_TYPE_LABEL_Y, TEXT_DIM, false);
        }

        super.extractRenderState(g, mouseX, mouseY, partial);
        if (showDungeonTypes) {
            int hoveredType = dungeonTypeAt(mouseX, mouseY);
            renderDungeonTypes(g, hoveredType);
            if (hoveredType >= 0) {
                Tooltips.show(g, font, Component.literal(DungeonWaypointType.values()[hoveredType].label()),
                        mouseX, mouseY);
            }
        }
    }

    /** Enter creates the waypoint only from the name box; on a focused button or box it presses that. */
    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean enter = event.key() == InputCompat.KEY_ENTER || event.key() == InputCompat.KEY_KP_ENTER;
        if (enter && (getFocused() == null || getFocused() == nameBox)) {
            createAndClose();
            return true;
        }
        return super.keyPressed(event);
    }

    private void createAndClose() {
        String name = sanitizeWaypointName(nameBox == null ? enteredName : nameBox.getValue());
        CreationOptions options = creationOptions(subwaypointAvailable, subwaypointSelected, smallSelected);

        Waypoint waypoint;
        int flags = 0;
        if (fixed != null) {
            flags = creationFlags(fixed.flags(), options, selectedDungeonType);
            waypoint = fixedWaypoint(name, flags, options.small());
        } else {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null) {
                onClose();
                return;
            }
            PlayerWaypointPlacement.BlockPosition pos = PlayerWaypointPlacement.fromPlayer(
                    player.getX(), player.getY(), player.getZ(), config);
            waypoint = new Waypoint(pos.x(), pos.y(), pos.z(), name, config.defaultWaypointColor(), flags, 0.0);
        }
        WaypointGroup target = targetGroup == null
                ? manager.getOrCreateActiveGroup(config.skipAheadMechanicEnabled())
                : targetGroup;
        if (fixed != null && target.routeKind() == WaypointGroup.RouteKind.DUNGEON
                && !Objects.equals(fixedDungeonRoomIdentity, currentDungeonRoomIdentity())) {
            placementError = DungeonRoomWaypointPlacement.unavailableMessage();
            return;
        }

        Waypoint stored = fixed != null
                ? DungeonRoomWaypointPlacement.toStoredWaypoint(target, waypoint)
                : DungeonRoomWaypointPlacement.editorDefaultWaypoint(target, waypoint);
        if (stored == null) {
            placementError = DungeonRoomWaypointPlacement.unavailableMessage(target);
            return;
        }
        target.add(stored);
        new WaypointAddFlow(manager).afterWaypointAdded(target, target.size() - 1,
                config.showWaypointChatShareButtons());
        manager.fireDataChanged();

        onClose();
    }

    /** The waypoint at the fixed position; a small subwaypoint keeps the exact looked-at point. */
    private Waypoint fixedWaypoint(String name, int flags, boolean small) {
        if (small) {
            return new Waypoint(
                    Math.floorDiv(fixed.preciseX(), Waypoint.PRECISE_SCALE),
                    Math.floorDiv(fixed.preciseY(), Waypoint.PRECISE_SCALE),
                    Math.floorDiv(fixed.preciseZ(), Waypoint.PRECISE_SCALE),
                    name, config.defaultWaypointColor(), flags, 0.0,
                    TempMode.NONE, 0L,
                    fixed.preciseX(), fixed.preciseY(), fixed.preciseZ());
        }
        return new Waypoint(fixed.x(), fixed.y(), fixed.z(), name, config.defaultWaypointColor(), flags, 0.0);
    }

    private void onNameEdited(String value) {
        enteredName = value == null ? "" : value;
        updatePreview();
    }

    private void onSubwaypointChanged(boolean selected) {
        subwaypointSelected = subwaypointAvailable && selected;
        if (!subwaypointSelected && smallCheckbox != null) smallCheckbox.setSelected(false);
        updateSubtypeControls();
        updatePreview();
    }

    private void onSmallChanged(boolean selected) {
        smallSelected = subwaypointAvailable && subwaypointSelected && selected;
        updatePreview();
    }

    private void updateSubtypeControls() {
        if (subwaypointCheckbox != null) subwaypointCheckbox.active = subwaypointAvailable;
        if (smallCheckbox != null) smallCheckbox.active = subwaypointAvailable && subwaypointSelected;
    }

    private int panelHeight() {
        if (showDungeonTypes) return DUNGEON_OPTIONS_PANEL_H;
        return showSubtypeOptions ? OPTIONS_PANEL_H : PANEL_H;
    }

    static CreationOptions creationOptions(boolean subwaypoint, boolean small) {
        return new CreationOptions(subwaypoint, subwaypoint && small);
    }

    static CreationOptions creationOptions(boolean parentAvailable,
                                           boolean subwaypoint, boolean small) {
        return creationOptions(parentAvailable && subwaypoint, small);
    }

    static boolean canCreateSubwaypoint(WaypointGroup group) {
        return group != null && group.mainWaypointCount() > 0;
    }

    static int creationFlags(int baseFlags, CreationOptions options) {
        if (options == null || !options.subwaypoint()) return baseFlags;
        int flags = baseFlags | Waypoint.FLAG_SUBWAYPOINT;
        return options.small() ? flags | Waypoint.FLAG_SMALL_SUBWAYPOINT : flags;
    }

    static int creationFlags(int baseFlags, CreationOptions options,
                             DungeonWaypointType dungeonType) {
        int flags = creationFlags(baseFlags, options) & ~Waypoint.DUNGEON_METADATA_FLAGS;
        return dungeonType == null ? flags : dungeonType.applyExclusive(flags);
    }

    static DungeonWaypointType toggleDungeonType(DungeonWaypointType selected,
                                                 DungeonWaypointType clicked) {
        return selected == clicked ? null : clicked;
    }

    static String dungeonRoomSelectionKey(WaypointGroup group, String physicalRoomIdentity) {
        if (group == null || group.routeKind() != WaypointGroup.RouteKind.DUNGEON) return null;
        if (physicalRoomIdentity != null && !physicalRoomIdentity.isBlank()) {
            return physicalRoomIdentity;
        }
        return group.zoneId();
    }

    /** The type remembered for this room, or {@code suggestedType} on entering a different room. */
    static synchronized DungeonWaypointType selectionForRoom(
            String roomKey, DungeonWaypointType suggestedType) {
        if (!Objects.equals(rememberedDungeonRoomKey, roomKey)) {
            rememberedDungeonRoomKey = roomKey;
            rememberedDungeonType = suggestedType;
        }
        return rememberedDungeonType;
    }

    static synchronized void rememberSelection(String roomKey, DungeonWaypointType type) {
        rememberedDungeonRoomKey = roomKey;
        rememberedDungeonType = type;
    }

    static String sanitizeWaypointName(String rawName) {
        String trimmed = rawName == null ? "" : rawName.trim();
        return trimmed.length() > MAX_NAME_LENGTH
                ? trimmed.substring(0, MAX_NAME_LENGTH)
                : trimmed;
    }

    private void updatePreview() {
        if (!showSubtypeOptions || targetGroup == null || fixed == null) return;

        if (previewGroup == null) {
            previewGroup = WaypointGroup.create("Waypoint preview", targetGroup.zoneId());
            previewGroup.setTemp(true);
            previewGroup.setRuntimeOnly(true);
            previewGroup.setLoadMode(WaypointGroup.LoadMode.STATIC);
            previewGroup.setGradientStartColor(targetGroup.gradientStartColor());
            previewGroup.setGradientEndColor(targetGroup.gradientEndColor());
            previewGroup.setStaticColor(targetGroup.staticColor());
            previewGroup.setGradientMode(targetGroup.gradientMode());
            previewGroup.setPaint(targetGroup.paint());
            previewGroup.setPaintEnabled(targetGroup.paintEnabled());
            previewGroup.setStylePresetId(targetGroup.stylePresetId());
            previewGroup.setStyleOverride(targetGroup.styleOverride());
            manager.setWaypointPreview(previewGroup);
        }

        CreationOptions options = creationOptions(subwaypointAvailable, subwaypointSelected, smallSelected);
        int flags = creationFlags(fixed.flags(), options, selectedDungeonType);
        Waypoint preview = fixedWaypoint(enteredName.trim(), flags, options.small());

        List<Waypoint> previewWaypoints = new ArrayList<>(targetGroup.size() + 1);
        for (Waypoint stored : targetGroup.waypoints()) {
            previewWaypoints.add(DungeonRoomWaypointPlacement.toActualWaypoint(targetGroup, stored));
        }
        previewWaypoints.add(preview);
        previewGroup.replaceWaypoints(previewWaypoints);
        previewGroup.focusOnlyVisibleIndex(previewWaypoints.size() - 1);
    }

    private void clearPreview() {
        if (previewGroup == null) return;
        manager.clearWaypointPreview(previewGroup);
        previewGroup = null;
    }

    private static String currentDungeonRoomIdentity() {
        var room = DungeonRoomWaypointPlacement.currentRoom();
        return room == null ? null : room.identityKey();
    }

    private int dungeonTypeRowX() {
        return (width - DUNGEON_TYPE_ROW_WIDTH) / 2;
    }

    private int dungeonTypeRowY() {
        return panelY + DUNGEON_TYPE_ROW_Y;
    }

    static int dungeonTypeCellX(int rowX, int typeIndex) {
        int gapCount = DungeonWaypointType.values().length - 1;
        if (gapCount <= 0) return rowX;
        int usableSpan = DUNGEON_TYPE_ROW_WIDTH - DUNGEON_TYPE_BUTTON_SIZE;
        return rowX + (typeIndex * usableSpan + gapCount / 2) / gapCount;
    }

    private int dungeonTypeAt(double mouseX, double mouseY) {
        return dungeonTypeAt(showDungeonTypes, dungeonTypeRowX(), dungeonTypeRowY(), mouseX, mouseY);
    }

    static int dungeonTypeAt(boolean showDungeonTypes, int rowX, int rowY,
                             double mouseX, double mouseY) {
        if (!showDungeonTypes) return -1;
        for (int i = 0; i < DungeonWaypointType.values().length; i++) {
            if (Rect.contains(dungeonTypeCellX(rowX, i), rowY,
                    DUNGEON_TYPE_BUTTON_SIZE, DUNGEON_TYPE_BUTTON_SIZE, mouseX, mouseY)) {
                return i;
            }
        }
        return -1;
    }

    private void renderDungeonTypes(GuiGraphicsExtractor g, int hoveredType) {
        int rowX = dungeonTypeRowX();
        int rowY = dungeonTypeRowY();
        DungeonWaypointType[] types = DungeonWaypointType.values();
        int size = DUNGEON_TYPE_BUTTON_SIZE;
        for (int i = 0; i < types.length; i++) {
            DungeonWaypointType type = types[i];
            int x = dungeonTypeCellX(rowX, i);
            boolean active = type == selectedDungeonType;
            boolean hovered = hoveredType == i;
            int fill = active ? DUNGEON_TYPE_SELECTED_FILL : hovered ? DUNGEON_TYPE_HOVER_FILL : DUNGEON_TYPE_IDLE_FILL;
            g.fill(x, rowY, x + size, rowY + size, hovered ? BORDER_STRONG : BORDER);
            g.fill(x + 1, rowY + 1, x + size - 1, rowY + size - 1, fill);
            Icons.drawCentered(g, Icons.forDungeonType(type), x, rowY, size, size,
                    active || hovered ? TEXT : TEXT_DIM);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputCompat.MOUSE_BUTTON_LEFT) {
            int typeIndex = dungeonTypeAt(event.x(), event.y());
            if (typeIndex >= 0) {
                selectedDungeonType = toggleDungeonType(
                        selectedDungeonType, DungeonWaypointType.values()[typeIndex]);
                rememberSelection(dungeonRoomKey, selectedDungeonType);
                updatePreview();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        clearPreview();
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        clearPreview();
        super.removed();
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
