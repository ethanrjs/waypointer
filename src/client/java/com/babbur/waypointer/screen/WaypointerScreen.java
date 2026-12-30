package com.babbur.waypointer.screen;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.config.AppearanceClipboard;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsProjection;
import com.babbur.waypointer.crystal.CrystalHollowsShare;
import com.babbur.waypointer.crystal.CrystalHollowsStructureFolder;
import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.i18n.Counts;
import com.babbur.waypointer.render.HudCaching;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Tooltips;
import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.screen.ui.FooterLayout;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import static com.babbur.waypointer.compat.InputCompat.KEY_A;
import static com.babbur.waypointer.compat.InputCompat.KEY_DELETE;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_ESCAPE;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_MENU;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.DUNGEON_ROOMS_ZONE_ID;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.TEMPORARY_ZONE_ID;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.canMoveRouteZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.currentDungeonRoomZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.displayZoneLabel;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.generatedStructureZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.initialSelectedZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomsZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isStructureBrowseZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isTemporaryZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.newRouteBlockedNotice;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.newRouteTargetZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.retargetRoute;

/**
 * The route menu ("hub"): a zone picker, a searchable route list, and footer actions. The list,
 * the zone dropdown, clipboard import, export targets and show/hide live in their own classes;
 * this screen wires them together and owns the selection.
 */
public final class WaypointerScreen extends Screen {

    static final int TEMPORARY_ACCENT = 0xFF58C878;
    static final int DUNGEON_ROOM_ACCENT = 0xFFFF8A8A;
    static final int HEADER_BTN_Y = PAD_OUTER - 6;

    private static final long CONFIRM_WINDOW_MS = 2500L;
    private static final long MAIN_NOTICE_MS = 2500L;
    private static final long LOOK_NOTICE_MS = 2500L;
    private static final long LABEL_FLASH_MS = 1500L;
    private static final int HUD_CACHING_WARNING = 0xFFFF4040;
    private static final int SEARCH_CLEAR_BTN_W = 52;
    private static final int TOOL_ICON_BTN_W = 24;
    private static final int SEARCH_MIN_COMFORT_W = 120;
    private static final int SEARCH_MIN_W = 80;
    private static final int SEARCH_MAX_W = 180;
    private static final int SEARCH_MAX_CHARS = 80;
    private static final int ZONE_SEARCH_MAX_CHARS = 40;
    private static final int BROWSE_BTN_W = 96;
    private static final int MOVE_ZONE_BTN_W = 92;
    private static final int HIDE_ALL_ROUTES_BTN_W = 80;
    private static final int DONE_BTN_W = 56;
    private static final int REVIEW_BTN_W = 104;
    private static final int ADD_TO_PUBLISH_BTN_W = 104;
    private static final int REMOVE_FROM_PUBLISH_BTN_W = 112;
    private static final int REORDER_BTN_W = 28;
    private static final int SETTINGS_BTN_W = 76;
    private static final int ISLAND_SELECTOR_W = WaypointerZoneDropdown.WIDTH;
    private static final int HEADER_BUTTON_MIN_X_PAST_CENTER = 60;
    private static final int MIN_NOTICE_W = 24;

    /** The footer's actions; buttons are looked up by action, never by label or position. */
    private enum FooterAction { ADD_TO_PUBLISH, REMOVE_FROM_PUBLISH, IMPORT_EXPORT, NEW, MOVE_UP, MOVE_DOWN, DELETE }

    record Layout(int top, int bottom, int mainLeft, int mainRight) {}

    record ReorderActionState(boolean moveUp, boolean moveDown) {
        private static final ReorderActionState DISABLED = new ReorderActionState(false, false);
    }

    final ClientServices services;
    final ActiveGroupManager manager;
    final WaypointerConfig config;
    RoutePickerHost publishDraft;
    String selectedZoneId;
    String selectedDungeonRoomZoneId;
    String selectedGroupId;
    final LinkedHashSet<String> selectedGroupIds = new LinkedHashSet<>();
    String searchQuery = "";

    private final WaypointerRouteList routeList;
    private final WaypointerZoneDropdown zoneDropdown;
    private final RouteMenuImport importer;
    private final ContextMenuOverlay contextMenu = new ContextMenuOverlay();
    private final TimedIdConfirmation hideAllConfirmation = new TimedIdConfirmation();
    private final TimedIdConfirmation deleteConfirmation = new TimedIdConfirmation();
    private final Map<FooterAction, Button> footerButtons = new EnumMap<>(FooterAction.class);
    private String selectionAnchorGroupId;
    private String selectedFolderId;
    private String pendingFocusGroupId;
    private String pendingFocusRoomZoneId;
    private String lastObservedCurrentRoomZoneId;
    private long lastSeenDataGeneration = -1;
    private Layout layout;
    private List<GuiTokens.ButtonSpec> footerSpecs = List.of();
    private GuiTokens.ButtonSpec doneSpec;
    private Map<Runnable, FooterAction> footerActionsByCallback = Map.of();

    private GuiTokens.StyledButton hideAllRoutesBtn;
    private GuiTokens.StyledButton clearSearchButton;
    private GuiTokens.StyledButton browseButton;
    private GuiTokens.StyledButton moveZoneButton;
    private Button islandSelectorBtn;
    private Button restoreStructuresBtn;
    private Button dungeonPacksBtn;
    /** Opens the appearance every dungeon route shares ("All dungeons"). */
    private GuiTokens.StyledButton dungeonLookBtn;
    private EditBox searchBox;
    private EditBox zoneSearchBox;
    private boolean showAllMode;
    private boolean toolsCompact;
    private String mainNotice = "";
    private long mainNoticeUntil;
    private long labelFlashUntil;

    public WaypointerScreen(ClientServices services) {
        super(Component.translatable("waypointer.screen.main.title"));
        this.services = services;
        this.manager = services.manager();
        this.config = services.config();
        this.routeList = new WaypointerRouteList(this);
        this.zoneDropdown = new WaypointerZoneDropdown(this);
        this.importer = new RouteMenuImport(this);
        this.selectedZoneId = initialSelectedZoneId(manager);
        this.lastObservedCurrentRoomZoneId = currentDungeonRoomZoneId(manager);
    }

    public static void open(ClientServices services) {
        WaypointerScreen screen = new WaypointerScreen(services);
        screen.focusCurrentDungeonRoomOnOpen();
        MinecraftCompat.setScreen(Minecraft.getInstance(), screen);
    }

    public static void openDungeonRooms(ClientServices services) {
        WaypointerScreen screen = new WaypointerScreen(services);
        screen.selectedZoneId = DUNGEON_ROOMS_ZONE_ID;
        String roomZoneId = currentDungeonRoomZoneId(services.manager());
        if (roomZoneId != null) {
            screen.lastObservedCurrentRoomZoneId = roomZoneId;
            screen.selectedDungeonRoomZoneId = roomZoneId;
            screen.pendingFocusRoomZoneId = roomZoneId;
        }
        screen.clearRouteSelection();
        MinecraftCompat.setScreen(Minecraft.getInstance(), screen);
    }

    public static void openFocused(ClientServices services, WaypointGroup focus) {
        WaypointerScreen screen = new WaypointerScreen(services);
        if (focus != null) {
            boolean dungeonRoute = !focus.temp() && focus.routeKind() == WaypointGroup.RouteKind.DUNGEON;
            screen.selectedZoneId = focus.temp() ? TEMPORARY_ZONE_ID
                    : dungeonRoute ? DUNGEON_ROOMS_ZONE_ID : focus.zoneId();
            if (dungeonRoute) {
                screen.pendingFocusRoomZoneId = focus.zoneId();
                screen.selectedDungeonRoomZoneId = focus.zoneId();
            }
            screen.pendingFocusGroupId = focus.id();
        }
        MinecraftCompat.setScreen(Minecraft.getInstance(), screen);
    }

    private void focusCurrentDungeonRoomOnOpen() {
        String roomZoneId = currentDungeonRoomZoneId(manager);
        if (roomZoneId == null) return;
        lastObservedCurrentRoomZoneId = roomZoneId;
        selectedZoneId = DUNGEON_ROOMS_ZONE_ID;
        selectedDungeonRoomZoneId = roomZoneId;
        clearRouteSelection();
        pendingFocusRoomZoneId = roomZoneId;
    }

    // Construction -------------------------------------------------------------------------------

    @Override
    protected void init() {
        hideAllConfirmation.clear();
        deleteConfirmation.clear();
        footerButtons.clear();
        routeList.resetNavigation();
        routeList.listen();
        importer.shown();
        zoneDropdown.close();
        contextMenu.close();
        buildFooterSpecs();
        layout = computeLayout();

        addFooterButtons();
        addSearchTools();
        addHeaderButtons();

        zoneSearchBox = new EditBox(font, 0, 0, ISLAND_SELECTOR_W - GAP - 18, 10,
                Component.translatable("waypointer.screen.main.zone_search"));
        zoneSearchBox.setBordered(false);
        zoneSearchBox.setMaxLength(ZONE_SEARCH_MAX_CHARS);
        zoneSearchBox.setValue(zoneDropdown.zoneSearchQuery());
        zoneSearchBox.setResponder(zoneDropdown::onZoneSearchChanged);
        zoneSearchBox.visible = zoneDropdown.zoneSearchShown();
        addWidget(zoneSearchBox);

        if (pendingFocusRoomZoneId != null) {
            routeList.focusRoomByZoneId(pendingFocusRoomZoneId);
            pendingFocusRoomZoneId = null;
        }
        if (pendingFocusGroupId != null) {
            routeList.selectGroupById(pendingFocusGroupId);
            pendingFocusGroupId = null;
        }
        routeList.buildNavigation(layout.mainLeft(), layout.top(), layout.mainRight(), layout.bottom());
        refreshActionButtons();
    }

    private void buildFooterSpecs() {
        Map<Runnable, FooterAction> byCallback = new IdentityHashMap<>();
        List<GuiTokens.ButtonSpec> specs = new ArrayList<>();
        if (publishDraft != null) {
            specs.add(footerSpec(byCallback, FooterAction.ADD_TO_PUBLISH, new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.route_publish.action.add_selected").getString(),
                    ADD_TO_PUBLISH_BTN_W, this::addSelectionToPublishDraft)));
            specs.add(footerSpec(byCallback, FooterAction.REMOVE_FROM_PUBLISH, new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.route_publish.action.remove_selected").getString(),
                    REMOVE_FROM_PUBLISH_BTN_W, this::removeSelectionFromPublishDraft)));
        } else {
            specs.add(footerSpec(byCallback, FooterAction.IMPORT_EXPORT, new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.main.import_export").getString(),
                    -1, this::toggleImportExportMenu, null).withIcon(Icons.Icon.SHARE)));
            specs.add(footerSpec(byCallback, FooterAction.NEW, new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.main.new").getString(),
                    -1, this::toggleNewMenu, null).withIcon(Icons.Icon.PLUS)));
            specs.add(footerSpec(byCallback, FooterAction.MOVE_UP, GuiTokens.ButtonSpec.arrow(
                    GuiTokens.Direction.UP, Component.translatable("waypointer.screen.main.move_up.tooltip").getString(),
                    REORDER_BTN_W, () -> moveSelectedRouteBy(-1))));
            specs.add(footerSpec(byCallback, FooterAction.MOVE_DOWN, GuiTokens.ButtonSpec.arrow(
                    GuiTokens.Direction.DOWN, Component.translatable("waypointer.screen.main.move_down.tooltip").getString(),
                    REORDER_BTN_W, () -> moveSelectedRouteBy(1))));
            specs.add(footerSpec(byCallback, FooterAction.DELETE, new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.main.delete").getString(),
                    -1, this::onDeleteClicked).withIcon(Icons.Icon.TRASH)));
        }
        footerSpecs = List.copyOf(specs);
        footerActionsByCallback = byCallback;
        doneSpec = new GuiTokens.ButtonSpec(
                Component.translatable(publishDraft == null ? "gui.done"
                        : "waypointer.screen.route_publish.action.review").getString(),
                publishDraft == null ? DONE_BTN_W : REVIEW_BTN_W, this::onClose);
    }

    private static GuiTokens.ButtonSpec footerSpec(Map<Runnable, FooterAction> byCallback, FooterAction action,
                                                   GuiTokens.ButtonSpec spec) {
        byCallback.put(spec.onClick(), action);
        return spec;
    }

    private void addFooterButtons() {
        int footerY = height - FooterLayout.HEIGHT;
        List<GuiTokens.FooterPlacement> placements = GuiTokens.footerPlacements(width, footerY, footerSpecs,
                doneSpec, font, layout.mainLeft(), width - layout.mainRight());
        int[] placed = {0};
        // layoutFooter builds its buttons in footerPlacements order; the callback survives fitting.
        GuiTokens.layoutFooter(width, footerY, footerSpecs, doneSpec, button -> {
            FooterAction action = footerActionsByCallback.get(placements.get(placed[0]++).spec().onClick());
            if (action != null) footerButtons.put(action, button);
            addRenderableWidget(button);
        }, font, layout.mainLeft(), width - layout.mainRight());
        resetDeleteButton();
    }

    private void addSearchTools() {
        searchBox = new EditBox(font, 0, 0, 100, BTN_H, Component.translatable("waypointer.screen.main.search"));
        searchBox.setMaxLength(SEARCH_MAX_CHARS);
        searchBox.setValue(searchQuery);
        searchBox.setHint(Component.translatable("waypointer.screen.main.search"));
        searchBox.setResponder(this::onSearchChanged);
        addWidget(searchBox);

        clearSearchButton = toolButton(SEARCH_CLEAR_BTN_W, "waypointer.common.clear", Icons.Icon.CLOSE,
                b -> clearRouteSearch());
        browseButton = toolButton(BROWSE_BTN_W, "waypointer.screen.main.browse", Icons.Icon.GLOBE,
                b -> RouteCatalogScreen.open(this, services));
        RouteCatalogScreen.warmUp();
        moveZoneButton = toolButton(MOVE_ZONE_BTN_W, "waypointer.screen.main.move_zone", Icons.Icon.EXPORT,
                b -> startZoneMoveForSelection());
        hideAllRoutesBtn = toolButton(HIDE_ALL_ROUTES_BTN_W, "waypointer.screen.main.hide_all", Icons.Icon.EYE_OFF,
                b -> onHideAllRoutesClicked());
        updateClearSearchButton();
        syncSearchBoxGeometry();
    }

    /** A toolbar button drawn above the list panel, so it is registered for input only. */
    private GuiTokens.StyledButton toolButton(int width, String key, Icons.Icon icon, Button.OnPress onPress) {
        GuiTokens.StyledButton button = new GuiTokens.StyledButton(0, 0, width, BTN_H,
                Component.translatable(key), onPress).icon(icon);
        addWidget(button);
        return button;
    }

    private void addHeaderButtons() {
        GuiTokens.StyledButton settingsButton = new GuiTokens.StyledButton(PAD_OUTER, HEADER_BTN_Y,
                SETTINGS_BTN_W, BTN_H, Component.translatable("waypointer.screen.main.settings"), b -> openSettings())
                .icon(Icons.Icon.GEAR);
        addRenderableWidget(settingsButton);

        islandSelectorBtn = new GuiTokens.StyledButton(width - PAD_OUTER - ISLAND_SELECTOR_W, HEADER_BTN_Y,
                ISLAND_SELECTOR_W, BTN_H, islandSelectorLabel(), b -> toggleIslandDropdown());
        addRenderableWidget(islandSelectorBtn);

        Component restoreLabel = Component.translatable("waypointer.screen.main.restore_structures");
        int restoreW = font.width(restoreLabel) + 16;
        restoreStructuresBtn = new GuiTokens.StyledButton(islandSelectorBtn.getX() - GAP - restoreW, HEADER_BTN_Y,
                restoreW, BTN_H, restoreLabel, b -> restoreStructuresFolder());
        addRenderableWidget(restoreStructuresBtn);

        Component packsLabel = Component.translatable("waypointer.dungeon.packs.button");
        int packsW = GuiTokens.iconButtonWidth(font, packsLabel, Icons.Icon.FOLDER);
        dungeonPacksBtn = new GuiTokens.StyledButton(islandSelectorBtn.getX() - GAP - packsW, HEADER_BTN_Y,
                packsW, BTN_H, packsLabel,
                b -> MinecraftCompat.setScreen(minecraft, new DungeonRoutePacksScreen(this, services)))
                .icon(Icons.Icon.FOLDER);
        addRenderableWidget(dungeonPacksBtn);
        Component lookLabel = Component.translatable("waypointer.screen.main.dungeon_look");
        dungeonLookBtn = new GuiTokens.StyledButton(dungeonPacksBtn.getX() - GAP - BTN_H, HEADER_BTN_Y,
                BTN_H, BTN_H, lookLabel,
                b -> MinecraftCompat.setScreen(minecraft, SettingsScreen.forAppearance(this, services,
                        AppearanceTarget.zone(services.config(), "dungeon"))));
        dungeonLookBtn.icon(Icons.Icon.BRUSH);
        dungeonLookBtn.setIconOnly(true);
        dungeonLookBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(lookLabel));
        addRenderableWidget(dungeonLookBtn);
        syncHeaderButtons();
    }

    private Layout computeLayout() {
        int mainLeft = PAD_OUTER;
        int mainRight = width - PAD_OUTER;
        int footerSpace = GuiTokens.footerHeight(width, footerSpecs, doneSpec, font, mainLeft, width - mainRight);
        int top = HEADER_BTN_Y + BTN_H + GAP;
        int bottom = height - footerSpace - GAP_SECTION;
        return new Layout(top, bottom, mainLeft, mainRight);
    }

    private Layout layout() {
        if (layout == null) {
            buildFooterSpecs();
            layout = computeLayout();
        }
        return layout;
    }

    Layout layoutForRouteList() {
        return layout();
    }

    Font routeListFont() {
        return font;
    }

    EditBox zoneSearchBox() {
        return zoneSearchBox;
    }

    Button islandSelectorButton() {
        return islandSelectorBtn;
    }

    long dataGeneration() {
        return routeList.dataGeneration();
    }

    void registerRouteListNavigation(ListNavigationWidget navigation) {
        // Drawn by the route list above its panel, so it is registered for input only.
        addWidget(navigation);
    }

    // Per-tick state -----------------------------------------------------------------------------

    @Override
    public void tick() {
        super.tick();
        zoneDropdown.tick();
        followCurrentRoom();
        long now = System.currentTimeMillis();
        if (hideAllConfirmation.expire(now)) resetHideAllRoutesButton();
        if (deleteConfirmation.expire(now)) resetDeleteButton();
        if (labelFlashUntil != 0 && now > labelFlashUntil) {
            labelFlashUntil = 0;
            if (!deleteConfirmation.isArmed(now)) resetDeleteButton();
        }
        if (mainNoticeUntil != 0 && now > mainNoticeUntil) {
            mainNotice = "";
            mainNoticeUntil = 0;
        }
        long generation = routeList.dataGeneration();
        if (generation != lastSeenDataGeneration) {
            lastSeenDataGeneration = generation;
            refreshActionButtons();
        } else {
            syncHeaderButtons();
        }
    }

    /**
     * Keeps the dungeon rooms list on the room the player walks into. It never switches away from
     * another zone and never clears a selection the user made.
     */
    private void followCurrentRoom() {
        String currentRoomZoneId = currentDungeonRoomZoneId(manager);
        if (Objects.equals(currentRoomZoneId, lastObservedCurrentRoomZoneId)) return;
        lastObservedCurrentRoomZoneId = currentRoomZoneId;
        if (currentRoomZoneId == null || !isDungeonRoomsZone(selectedZoneId) || !selectedGroupIds.isEmpty()) return;
        selectedDungeonRoomZoneId = currentRoomZoneId;
        routeList.revealRoom(currentRoomZoneId);
        refreshActionButtons();
    }

    private void syncHeaderButtons() {
        if (islandSelectorBtn != null) islandSelectorBtn.setMessage(islandSelectorLabel());
        if (restoreStructuresBtn != null) restoreStructuresBtn.visible = restoreStructuresShown();
        if (dungeonPacksBtn != null) dungeonPacksBtn.visible = dungeonPacksShown();
        if (dungeonLookBtn != null) dungeonLookBtn.visible = dungeonPacksBtn != null && dungeonPacksBtn.visible
                && dungeonLookBtn.getX() > width / 2 + HEADER_BUTTON_MIN_X_PAST_CENTER;
    }

    @Override
    public void removed() {
        routeList.stopListening();
        importer.hidden();
        WaypointerZoneCatalog.rememberSelection(manager, selectedZoneId);
        super.removed();
    }

    @Override
    public void onClose() {
        if (publishDraft != null) MinecraftCompat.setScreen(minecraft, publishDraft.screen());
        else super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // Rendering ----------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        boolean allowBackgroundHover = backgroundHoverAllowed(zoneDropdown.isOpen(), contextMenu.isOpen());
        int backgroundMouseX = allowBackgroundHover ? mouseX : -1;
        int backgroundMouseY = allowBackgroundHover ? mouseY : -1;
        super.extractRenderState(g, backgroundMouseX, backgroundMouseY, partial);

        if (islandSelectorBtn != null) zoneDropdown.renderSelectorDirection(g);
        boolean hudCached = HudCaching.detected();
        boolean infoHovered = renderHeaderTitle(g, hudCached, backgroundMouseX, backgroundMouseY);

        Layout layout = layout();
        routeList.render(g, layout.mainLeft(), layout.top(), layout.mainRight(), layout.bottom(),
                backgroundMouseX, backgroundMouseY);
        renderMainNotice(g, layout.mainLeft(), layout.top(), layout.mainRight());
        routeList.renderNavigationOverlay(g, backgroundMouseX, backgroundMouseY, partial);
        renderSearchTools(g, backgroundMouseX, backgroundMouseY, partial);

        zoneDropdown.render(g, mouseX, mouseY, partial);
        contextMenu.render(g, font, mouseX, mouseY);
        if (hudCached) {
            int warningX = PAD_OUTER + SETTINGS_BTN_W + GAP_TIGHT;
            int warningY = HEADER_BTN_Y + (BTN_H - Icons.SIZE) / 2;
            Icons.draw(g, Icons.Icon.WARNING, warningX, warningY, HUD_CACHING_WARNING);
            if (Rect.contains(warningX, warningY, Icons.SIZE, Icons.SIZE, backgroundMouseX, backgroundMouseY)) {
                Tooltips.show(g, font, hudCachingWarning(), mouseX, mouseY);
            }
        }
        if (infoHovered) routeList.renderInfoTooltip(g, mouseX, mouseY, width, layout.bottom());
    }

    /** Draws the centred title and its info button; returns whether the info button is hovered. */
    private boolean renderHeaderTitle(GuiGraphicsExtractor g, boolean hudCached, int mouseX, int mouseY) {
        String headerTitle = publishDraft == null ? getTitle().getString()
                : Component.translatable("waypointer.screen.route_publish.selection_title",
                        Counts.of("route", publishDraft.routeCount())).getString();
        int warningX = PAD_OUTER + SETTINGS_BTN_W + GAP_TIGHT;
        int titleLeftLimit = hudCached ? warningX + Icons.SIZE + 1 : PAD_OUTER + SETTINGS_BTN_W + GAP;
        int titleRightLimit = width - PAD_OUTER - ISLAND_SELECTOR_W - GAP;
        // The zone's own header button, when shown, sits left of the zone selector.
        if (restoreStructuresBtn != null && restoreStructuresBtn.visible) {
            titleRightLimit = Math.min(titleRightLimit, restoreStructuresBtn.getX() - GAP);
        }
        if (dungeonPacksBtn != null && dungeonPacksBtn.visible) {
            titleRightLimit = Math.min(titleRightLimit, dungeonPacksBtn.getX() - GAP);
        }
        if (dungeonLookBtn != null && dungeonLookBtn.visible) {
            titleRightLimit = Math.min(titleRightLimit, dungeonLookBtn.getX() - GAP);
        }
        int infoSpan = GAP_TIGHT + 1 + WaypointerRouteList.INFO_BUTTON_SIZE;
        String clippedTitle = TextFit.ellipsize(font, headerTitle,
                Math.max(0, titleRightLimit - titleLeftLimit - infoSpan));
        if (clippedTitle.isEmpty()) return false;
        int titleW = font.width(clippedTitle);
        int titleX = MathUtil.clamp((width - titleW - infoSpan) / 2,
                titleLeftLimit, Math.max(titleLeftLimit, titleRightLimit - titleW - infoSpan));
        g.text(font, clippedTitle, titleX, PAD_OUTER, TEXT, false);
        int infoX = titleX + titleW + GAP_TIGHT + 1;
        int infoY = GuiTokens.opticalInfoButtonY(PAD_OUTER);
        boolean hovered = Rect.contains(infoX, infoY, WaypointerRouteList.INFO_BUTTON_SIZE,
                WaypointerRouteList.INFO_BUTTON_SIZE, mouseX, mouseY);
        routeList.renderInfoButton(g, infoX, infoY, hovered);
        return hovered;
    }

    static Component hudCachingWarning() {
        return Component.translatable("waypointer.screen.main.hud_caching",
                Component.translatable("waypointer.screen.main.hud_caching.name").withStyle(ChatFormatting.BOLD));
    }

    static boolean backgroundHoverAllowed(boolean islandDropdownOpen, boolean menuOpen) {
        return !islandDropdownOpen && !menuOpen;
    }

    private void renderSearchTools(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (searchBox != null) searchBox.extractRenderState(g, mouseX, mouseY, partial);
        for (GuiTokens.StyledButton tool : List.of(clearSearchButton, browseButton, moveZoneButton, hideAllRoutesBtn)) {
            if (tool != null && tool.visible) tool.extractRenderState(g, mouseX, mouseY, partial);
        }
    }

    void renderMainNotice(GuiGraphicsExtractor g, int x1, int y1, int x2) {
        if (mainNotice.isEmpty()) return;
        int noticeX = searchBox == null ? x1 + GAP * 2 : searchBox.getX() + searchBox.getWidth() + GAP;
        if (clearSearchButton != null) {
            noticeX = Math.max(noticeX, clearSearchButton.getX() + clearSearchButton.getWidth() + GAP);
        }
        int rightLimit = x2 - GAP;
        if (hideAllRoutesBtn != null) rightLimit = Math.min(rightLimit, hideAllRoutesBtn.getX() - GAP);
        int maxWidth = rightLimit - noticeX;
        if (maxWidth < MIN_NOTICE_W) return;
        g.text(font, TextFit.ellipsize(font, mainNotice, maxWidth), noticeX, y1 + 10, TEXT_DIM, false);
    }

    void fillOutlinedOverlay(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        Tooltips.drawPanel(g, x1, y1, x2, y2);
    }

    // Search and toolbar -------------------------------------------------------------------------

    private void onSearchChanged(String raw) {
        String next = raw == null ? "" : raw;
        if (next.equals(searchQuery)) return;
        searchQuery = next;
        routeList.scrollToTop();
        clearRouteSelection();
        refreshActionButtons();
        updateClearSearchButton();
    }

    private void clearRouteSearch() {
        if (searchBox != null) searchBox.setValue("");
        onSearchChanged("");
    }

    private void updateClearSearchButton() {
        if (clearSearchButton != null) clearSearchButton.active = !searchQuery.isEmpty();
    }

    private void syncSearchBoxGeometry() {
        if (searchBox == null) return;
        Layout layout = layout();
        int left = layout.mainLeft() + GAP;
        int toolbarY = layout.top() + 4;
        searchBox.setX(left);
        searchBox.setY(toolbarY);
        int availableWidth = layout.mainRight() - layout.mainLeft() - GAP * 2;
        boolean showBrowseButton = publishDraft == null;
        boolean showMoveZoneButton = Zone.PRIVATE_WORLD.id().equals(selectedZoneId);
        int fullTools = SEARCH_CLEAR_BTN_W + GAP_TIGHT
                + (showBrowseButton ? BROWSE_BTN_W + GAP : 0)
                + (showMoveZoneButton ? MOVE_ZONE_BTN_W + GAP : 0)
                + HIDE_ALL_ROUTES_BTN_W + GAP;
        boolean compact = availableWidth - fullTools < SEARCH_MIN_COMFORT_W;
        toolsCompact = compact;
        int clearW = compact ? TOOL_ICON_BTN_W : SEARCH_CLEAR_BTN_W;
        int browseW = compact ? TOOL_ICON_BTN_W : BROWSE_BTN_W;
        int moveZoneW = compact ? TOOL_ICON_BTN_W : MOVE_ZONE_BTN_W;
        int hideAllW = compact ? TOOL_ICON_BTN_W : HIDE_ALL_ROUTES_BTN_W;
        int searchWidth = MathUtil.clamp(availableWidth
                - (clearW + GAP_TIGHT)
                - (showBrowseButton ? browseW + GAP : 0)
                - (showMoveZoneButton ? moveZoneW + GAP : 0)
                - (hideAllW + GAP), SEARCH_MIN_W, SEARCH_MAX_W);
        searchBox.setWidth(searchWidth);

        placeTool(clearSearchButton, left + searchWidth + GAP_TIGHT, toolbarY, clearW, compact, true);
        placeTool(browseButton, clearSearchButton.getX() + clearW + GAP, toolbarY, browseW, compact,
                showBrowseButton);
        int rightEdge = layout.mainRight() - GAP;
        placeTool(hideAllRoutesBtn, rightEdge - hideAllW, toolbarY, hideAllW, compact, true);
        rightEdge -= hideAllW + GAP;
        placeTool(moveZoneButton, rightEdge - moveZoneW, toolbarY, moveZoneW, compact, showMoveZoneButton);
    }

    /** Positions a toolbar button; an icon-only button shows its label as a tooltip. */
    private static void placeTool(GuiTokens.StyledButton button, int x, int y, int width, boolean compact,
                                  boolean visible) {
        button.setIconOnly(compact);
        button.setTooltip(compact ? Tooltip.create(button.getMessage()) : null);
        button.visible = visible;
        button.setX(x);
        button.setY(y);
        button.setWidth(width);
    }

    private void openSettings() {
        MinecraftCompat.setScreen(minecraft, new SettingsScreen(this, services));
    }

    private Component islandSelectorLabel() {
        return Component.literal(isDungeonRoomsZone(selectedZoneId)
                ? Component.translatable("waypointer.screen.main.dungeon_routes").getString()
                : displayZoneLabel(selectedZoneId));
    }

    private boolean restoreStructuresShown() {
        boolean fits = restoreStructuresBtn == null
                || restoreStructuresBtn.getX() > width / 2 + HEADER_BUTTON_MIN_X_PAST_CENTER;
        return fits && config.crystalHollowsHideStructuresFolder() && selectedZoneId != null
                && ("crystal_hollows".equals(selectedZoneId)
                    || CrystalHollowsStructureZones.isStructureZone(selectedZoneId));
    }

    private boolean dungeonPacksShown() {
        boolean fits = dungeonPacksBtn == null
                || dungeonPacksBtn.getX() > width / 2 + HEADER_BUTTON_MIN_X_PAST_CENTER;
        return fits && isDungeonRoomsZone(selectedZoneId) && !zoneDropdown.movingRoute();
    }

    private void restoreStructuresFolder() {
        config.setCrystalHollowsHideStructuresFolder(false);
        services.crystalHollowsTracker().rebuildProjection();
        if (restoreStructuresBtn != null) restoreStructuresBtn.visible = false;
    }

    // Zone dropdown ------------------------------------------------------------------------------

    static boolean zoneMatchesSearch(String zoneId, String label, String query) {
        return zoneMatchesSearch(zoneId, label, searchTokens(query));
    }

    static String[] searchTokens(String query) {
        if (query == null || query.isBlank()) return new String[0];
        return query.trim().toLowerCase(Locale.ROOT).split(" +");
    }

    static boolean zoneMatchesSearch(String zoneId, String label, String[] tokens) {
        if (tokens.length == 0) return true;
        String haystack = ((label == null ? "" : label) + " " + (zoneId == null ? "" : zoneId)
                + " " + (zoneId == null ? "" : zoneId.replace('_', ' '))).toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (!token.isEmpty() && !haystack.contains(token)) return false;
        }
        return true;
    }

    static int dropdownRowIndexAt(double mouseY, int rowsTop, int rowsBottom, int scrollOffset, int zoneCount) {
        if (mouseY < rowsTop || mouseY >= rowsBottom) return -1;
        int index = (int) ((mouseY - rowsTop + scrollOffset) / ROW_H);
        return index >= 0 && index < zoneCount ? index : -1;
    }

    private void toggleIslandDropdown() {
        contextMenu.close();
        zoneDropdown.toggle();
    }

    /** Shows a zone (and, in the dungeon bucket, a room) with a fresh selection and scroll. */
    void showZone(String zoneId, String roomZoneId) {
        selectedZoneId = zoneId;
        selectedDungeonRoomZoneId = roomZoneId;
        routeList.scrollToTop();
        clearRouteSelection();
        refreshActionButtons();
        syncSearchBoxGeometry();
    }

    void moveRouteToZone(WaypointGroup group, String zoneId) {
        if (!retargetRoute(group, zoneId)) return;
        manager.fireDataChangedFor(group);
        clearRouteSelection();
        flashMainNotice(Component.translatable("waypointer.screen.main.moved",
                RouteListPresentation.displayGroupName(group), displayZoneLabel(group.zoneId())));
        refreshActionButtons();
        syncSearchBoxGeometry();
    }

    private void startZoneMoveForSelection() {
        List<WaypointGroup> selected = selectedVisibleGroups();
        if (selected.size() != 1) {
            flashMainNotice(Component.translatable("waypointer.screen.main.move_zone.select_one"));
            return;
        }
        startZoneMove(selected.getFirst());
    }

    void startZoneMove(WaypointGroup group) {
        if (!canMoveRouteZone(group)) {
            flashMainNotice(Component.translatable(
                    group != null && group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                            ? "waypointer.screen.main.move_zone.dungeon_blocked"
                            : "waypointer.screen.main.move_zone.generated_blocked"));
            return;
        }
        selectOnlyGroupId(group.id());
        contextMenu.close();
        zoneDropdown.startMove(group);
    }

    // Menus --------------------------------------------------------------------------------------

    private void toggleImportExportMenu() {
        if (isStructureBrowseZone(selectedZoneId)) return;
        zoneDropdown.close();
        if (contextMenu.isOpen()) {
            contextMenu.close();
            return;
        }
        List<ContextMenuOverlay.Item> items = List.of(
                ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.import_clipboard"),
                        this::importFromClipboard).withIcon(Icons.Icon.DOWNLOAD),
                ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.export"),
                        this::exportSelection).withIcon(Icons.Icon.EXPORT));
        openAboveFooterButton(FooterAction.IMPORT_EXPORT, items);
    }

    private void toggleNewMenu() {
        if (isStructureBrowseZone(selectedZoneId)) return;
        zoneDropdown.close();
        if (contextMenu.isOpen()) {
            contextMenu.close();
            return;
        }
        boolean regularZone = !isTemporaryZone(selectedZoneId) && !isDungeonRoomsZone(selectedZoneId);
        Component folderLabel = Component.translatable("waypointer.screen.main.folder");
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.new_route"),
                this::createGroup).withIcon(Icons.Icon.ROUTE));
        items.add((regularZone
                ? ContextMenuOverlay.Item.of(folderLabel, this::openNewFolderEditor)
                : ContextMenuOverlay.Item.disabled(folderLabel, null)).withIcon(Icons.Icon.FOLDER));
        if (minecraft.player != null) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.new_temp"),
                    () -> AddTempScreen.open(this, manager, config)).withIcon(Icons.Icon.CLOCK));
        }
        openAboveFooterButton(FooterAction.NEW, items);
    }

    private void openAboveFooterButton(FooterAction action, List<ContextMenuOverlay.Item> items) {
        Button anchor = footerButtons.get(action);
        int anchorX = anchor == null ? PAD_OUTER : anchor.getX();
        int anchorBottom = anchor == null ? height - FooterLayout.HEIGHT : anchor.getY() - GAP_TIGHT;
        contextMenu.openAbove(font, items, anchorX, anchorBottom, PAD_OUTER, PAD_OUTER, width - PAD_OUTER);
    }

    void openRouteRowMenu(WaypointGroup group, double anchorX, double anchorY) {
        if (group == null) return;
        zoneDropdown.close();
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        Component visibilityLabel = Component.translatable(group.enabled()
                ? "waypointer.screen.main.menu.hide" : "waypointer.screen.main.menu.show");
        Icons.Icon visibilityIcon = group.enabled() ? Icons.Icon.EYE_OFF : Icons.Icon.EYE;
        if (group.runtimeOnly()) {
            items.add(ContextMenuOverlay.Item.of(visibilityLabel, ContextMenuOverlay.hint("space"),
                    () -> toggleRouteEnabled(group)).withIcon(visibilityIcon));
            String structureReference = CrystalHollowsProjection.structureReferenceForGroup(group.id());
            if (structureReference != null) {
                items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.crystal.action.share"),
                        null, () -> CrystalHollowsShare.send(services.crystalHollowsTracker(),
                                structureReference)).withIcon(Icons.Icon.SHARE));
            }
            openContextMenuAt(items, anchorX, anchorY);
            return;
        }
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.edit"),
                ContextMenuOverlay.hint("double_click"), () -> openGroupEditor(group)).withIcon(Icons.Icon.PENCIL));
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.icon"),
                null, () -> RouteIconPickerScreen.open(this, group.icon(), group.zoneId(), spec -> {
                    group.setIcon(spec);
                    manager.noteRouteEdited(group);
                    manager.fireDataChanged();
                })).withIcon(Icons.Icon.TAG));
        AppearanceTarget look = AppearanceTarget.route(manager, config, group, manager::fireDataChanged);
        if (look != null) {
            int lookCount = look.scope().count();
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.appearance"),
                    lookCount == 0 ? null
                            : Component.translatable("waypointer.screen.appearance.set_count", lookCount).getString(),
                    () -> MinecraftCompat.setScreen(minecraft, SettingsScreen.forAppearance(
                            this, services, look))).withIcon(Icons.Icon.BRUSH));
            items.addAll(lookClipboardItems(look, this::flashMainNotice));
        }
        items.add(ContextMenuOverlay.Item.of(visibilityLabel, ContextMenuOverlay.hint("space"),
                () -> toggleRouteEnabled(group)).withIcon(visibilityIcon));
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.export"),
                null, () -> exportRoute(group)).withIcon(Icons.Icon.EXPORT));
        String routeId = RouteIds.routeId(DungeonRoomRouteLibrary.durableEditTarget(manager, group));
        if (routeId != null) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.copy_route_id"),
                    routeId, () -> flashMainNotice(SafeClipboard.set(routeId)
                            ? Component.translatable("waypointer.screen.main.copied_id", routeId)
                            : Component.translatable("waypointer.common.copy_failed"))).withIcon(Icons.Icon.SHARE));
        }
        Component moveLabel = Component.translatable("waypointer.screen.main.menu.move_zone");
        String moveHint = ContextMenuOverlay.hint("shift_right_click");
        items.add((canMoveRouteZone(group)
                ? ContextMenuOverlay.Item.of(moveLabel, moveHint, () -> startZoneMove(group))
                : ContextMenuOverlay.Item.disabled(moveLabel, moveHint)).withIcon(Icons.Icon.EXPORT));
        List<WaypointGroup> deleteTargets = deleteTargets(group, selectedGroupIds, selectedVisibleGroups());
        items.add(ContextMenuOverlay.Item.of(deleteTargets.size() > 1
                        ? Component.translatable("waypointer.screen.main.menu.delete.many", deleteTargets.size())
                        : Component.translatable("waypointer.screen.main.menu.delete.one"),
                ContextMenuOverlay.hint("delete"), () -> requestDelete(deleteTargets)).withIcon(Icons.Icon.TRASH));
        openContextMenuAt(items, anchorX, anchorY);
    }

    /**
     * The routes "Delete" on a row's menu removes, and so the count its label shows: the visible
     * selection if the row is part of it, otherwise just the row.
     */
    static List<WaypointGroup> deleteTargets(WaypointGroup group, Set<String> selectedIds,
                                             List<WaypointGroup> selectedVisible) {
        if (!selectedIds.contains(group.id()) || selectedVisible.isEmpty()) return List.of(group);
        return List.copyOf(selectedVisible);
    }

    void openFolderRowMenu(RouteFolder folder, double anchorX, double anchorY) {
        if (folder == null) return;
        zoneDropdown.close();
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.folder.select"),
                null, () -> selectFolderRoutes(folder)).withIcon(Icons.Icon.CHECK));
        if (folder.runtimeOnly() && CrystalHollowsStructureFolder.FOLDER_ID.equals(folder.id())) {
            boolean hidden = config.crystalHollowsHideStructuresFolder();
            items.add(ContextMenuOverlay.Item.of(Component.translatable(hidden
                    ? "waypointer.screen.main.menu.show" : "waypointer.screen.main.menu.hide"), null, () -> {
                config.setCrystalHollowsHideStructuresFolder(!config.crystalHollowsHideStructuresFolder());
                services.crystalHollowsTracker().rebuildProjection();
                clearRouteSelection();
            }).withIcon(hidden ? Icons.Icon.EYE : Icons.Icon.EYE_OFF));
        }
        if (!folder.runtimeOnly()) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.folder.edit"),
                    null, () -> openFolderEditor(folder, List.of())).withIcon(Icons.Icon.PENCIL));
        }
        items.add(ContextMenuOverlay.Item.of(Component.translatable(folder.collapsed()
                        ? "waypointer.screen.main.menu.expand" : "waypointer.screen.main.menu.collapse"),
                ContextMenuOverlay.hint("space"), () -> routeList.toggleFolderCollapsed(folder))
                .withIcon(folder.collapsed() ? Icons.Icon.FOLDER_OPEN : Icons.Icon.FOLDER));
        openContextMenuAt(items, anchorX, anchorY);
    }

    private void openContextMenuAt(List<ContextMenuOverlay.Item> items, double anchorX, double anchorY) {
        contextMenu.openAt(font, items, anchorX, anchorY, PAD_OUTER, PAD_OUTER, width - PAD_OUTER, layout().bottom());
    }

    /** Copy look / Paste look for a route or waypoint menu (issue #196). */
    static List<ContextMenuOverlay.Item> lookClipboardItems(AppearanceTarget look, Consumer<Component> notice) {
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        String name = look.name().getString();
        if (look.scope().count() > 0) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable("waypointer.screen.main.menu.copy_look"),
                    null, () -> notice.accept(Component.translatable("waypointer.screen.appearance.copied",
                            AppearanceClipboard.copy(look.scope(), name), name))).withIcon(Icons.Icon.SHARE));
        }
        AppearanceClipboard.Copied copied = AppearanceClipboard.copied();
        if (copied != null) {
            items.add(ContextMenuOverlay.Item.of(Component.translatable(
                    "waypointer.screen.main.menu.paste_look", copied.count()), copied.source(), () -> {
                int pasted = AppearanceClipboard.paste(look.scope(), look::includes);
                if (pasted > 0) look.afterWrite().run();
                int skipped = copied.count() - pasted;
                notice.accept(skipped > 0
                        ? Component.translatable("waypointer.screen.appearance.pasted_some", pasted, name, skipped)
                        : Component.translatable("waypointer.screen.appearance.pasted", pasted, name));
            }).withIcon(Icons.Icon.DOWNLOAD));
        }
        return items;
    }

    private void flashMainNotice(Component notice) {
        mainNotice = notice == null ? "" : notice.getString();
        mainNoticeUntil = System.currentTimeMillis() + MAIN_NOTICE_MS;
    }

    // Input --------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (contextMenu.isOpen() && contextMenu.mouseClicked(event.x(), event.y())) return true;
        if (zoneDropdown.mouseClicked(event, doubleClick)) return true;
        if (super.mouseClicked(event, doubleClick)) return true;
        Layout layout = layout();
        return routeList.mouseClicked(event, doubleClick,
                layout.mainLeft(), layout.top(), layout.mainRight(), layout.bottom());
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (zoneDropdown.mouseDragged(event.y())) return true;
        Layout layout = layout();
        if (routeList.mouseDragged(event, layout.mainLeft(), layout.top(), layout.mainRight(), layout.bottom())) {
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (zoneDropdown.mouseReleased()) return true;
        if (routeList.mouseReleased(event)) return true;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horiz, double vert) {
        if (contextMenu.mouseScrolled(vert)) return true;
        if (zoneDropdown.mouseScrolled(mouseX, mouseY, vert)) return true;
        Layout layout = layout();
        routeList.scroll(vert, layout.top(), layout.bottom());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (contextMenu.keyPressed(event.key())) return true;
        if (event.key() == KEY_ESCAPE && zoneDropdown.isOpen()) {
            zoneDropdown.close();
            return true;
        }
        if (zoneDropdown.zoneSearchShown() && zoneSearchBox != null && getFocused() == zoneSearchBox) {
            if (event.key() == KEY_ENTER || event.key() == KEY_KP_ENTER) return zoneDropdown.confirmZoneSearch();
            super.keyPressed(event);
            return true;
        }
        if (super.keyPressed(event)) return true;
        if (zoneDropdown.isOpen()) return false;
        if (event.key() == KEY_A && event.hasControlDown()) {
            selectAllMatchingRoutes();
            return true;
        }
        if (event.key() == KEY_MENU && routeList.openContextMenuAtCursor()) return true;
        if (event.key() == KEY_DELETE) {
            onDeleteClicked();
            return true;
        }
        return false;
    }

    // Selection ----------------------------------------------------------------------------------

    void applyRouteRowSelection(WaypointGroup group, List<String> visibleGroupIds,
                                boolean shiftDown, boolean controlDown) {
        if (group == null) return;
        String clickedGroupId = group.id();
        replaceRouteSelection(RouteSelectionPolicy.afterClick(visibleGroupIds, selectedGroupIds,
                selectionAnchorGroupId, clickedGroupId, controlDown, shiftDown));
        if (!shiftDown || selectionAnchorGroupId == null || !visibleGroupIds.contains(selectionAnchorGroupId)) {
            selectionAnchorGroupId = clickedGroupId;
        }
        selectedGroupId = selectedGroupIds.contains(clickedGroupId)
                ? clickedGroupId
                : RouteSelectionPolicy.firstVisibleSelection(visibleGroupIds, selectedGroupIds);
        syncAuthoringRouteFocus();
    }

    private void replaceRouteSelection(Set<String> nextSelectionIds) {
        replaceRouteSelection(nextSelectionIds, null);
    }

    private void replaceRouteSelection(Set<String> nextSelectionIds, String folderId) {
        selectedGroupIds.clear();
        if (nextSelectionIds != null) {
            for (String id : nextSelectionIds) {
                if (id != null) selectedGroupIds.add(id);
            }
        }
        selectedFolderId = folderId;
        selectedGroupId = selectedGroupIds.isEmpty() ? null : selectedGroupIds.iterator().next();
        clearHideAllConfirmation();
        deleteConfirmation.clear();
    }

    void selectOnlyGroupId(String groupId) {
        if (groupId == null) {
            clearRouteSelection();
            return;
        }
        LinkedHashSet<String> singleton = new LinkedHashSet<>();
        singleton.add(groupId);
        replaceRouteSelection(singleton);
        selectionAnchorGroupId = groupId;
        syncAuthoringRouteFocus();
    }

    private void selectAllMatchingRoutes() {
        replaceRouteSelection(selectableRouteIds(routeList.visibleGroups()));
        selectionAnchorGroupId = selectedGroupId;
        syncAuthoringRouteFocus();
        refreshActionButtons();
    }

    static Set<String> selectableRouteIds(Iterable<WaypointGroup> matchingRoutes) {
        Set<String> ids = new LinkedHashSet<>();
        for (WaypointGroup route : matchingRoutes) {
            if (route != null && !route.runtimeOnly()) ids.add(route.id());
        }
        return ids;
    }

    void selectFolderRoutes(RouteFolder folder) {
        if (folder == null) return;
        LinkedHashSet<String> folderRoutes = new LinkedHashSet<>();
        for (String groupId : manager.groupIdsInFolder(folder.id())) {
            WaypointGroup group = manager.get(groupId);
            if (group != null && !group.temp() && (!group.runtimeOnly() || folder.runtimeOnly())) {
                folderRoutes.add(groupId);
            }
        }
        replaceRouteSelection(folderRoutes, folder.id());
        selectionAnchorGroupId = folderRoutes.isEmpty() ? null : folderRoutes.iterator().next();
        syncAuthoringRouteFocus();
        refreshActionButtons();
    }

    void clearRouteSelection() {
        selectedGroupIds.clear();
        selectedGroupId = null;
        selectionAnchorGroupId = null;
        selectedFolderId = null;
        syncAuthoringRouteFocus();
        clearHideAllConfirmation();
        deleteConfirmation.clear();
    }

    private void syncAuthoringRouteFocus() {
        manager.focusRouteForAuthoring(selectedGroupId == null ? null : manager.get(selectedGroupId));
    }

    private List<WaypointGroup> selectedVisibleGroups() {
        return routeList.selectedVisibleGroups();
    }

    /** After an import: clears the search, shows the route's zone and selects it. */
    void showImportedRoute(WaypointGroup first) {
        if (searchBox != null) searchBox.setValue("");
        onSearchChanged("");
        selectedZoneId = first.routeKind() == WaypointGroup.RouteKind.DUNGEON ? DUNGEON_ROOMS_ZONE_ID : first.zoneId();
        clearRouteSelection();
        routeList.invalidateRows();
        routeList.selectGroupById(first.id());
        refreshActionButtons();
        syncSearchBoxGeometry();
    }

    // Route actions ------------------------------------------------------------------------------

    void openGroupEditor(WaypointGroup group) {
        String structureZoneId = generatedStructureZoneId(group);
        if (structureZoneId != null) {
            zoneDropdown.selectZone(structureZoneId);
            return;
        }
        if (group == null || group.temp() || group.runtimeOnly()) return;
        MinecraftCompat.setScreen(minecraft, new GroupEditScreen(this, services, group));
    }

    private void createGroup() {
        if (isStructureBrowseZone(selectedZoneId)) return;
        Zone current = manager.currentZone();
        String targetZoneId = newRouteTargetZoneId(selectedZoneId, selectedDungeonRoomZoneId,
                current == null ? null : current.id());
        if (targetZoneId == null) {
            flashMainNotice(newRouteBlockedNotice(selectedZoneId));
            return;
        }
        WaypointGroup g = WaypointGroup.create(
                RouteListPresentation.nextRouteName(manager.groupsForZone(targetZoneId)),
                targetZoneId, config.skipAheadMechanicEnabled());
        boolean dungeon = isDungeonRoomsZone(selectedZoneId);
        if (dungeon) g.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        g.setDefaultRadius(config.defaultReachRadius());
        g.setRadiusSource(WaypointGroup.RadiusSource.DEFAULT);
        manager.add(g);
        if (CrystalHollowsStructureZones.isStructureZone(targetZoneId)) manager.noteRouteEdited(g);
        selectedZoneId = dungeon ? DUNGEON_ROOMS_ZONE_ID : targetZoneId;
        if (dungeon) selectedDungeonRoomZoneId = targetZoneId;
        selectOnlyGroupId(g.id());
        MinecraftCompat.setScreen(minecraft, new GroupEditScreen(this, services, g));
    }

    void toggleRouteEnabled(WaypointGroup group) {
        if (group == null) return;
        RouteVisibility.toggle(manager, services.dungeonConfig(), group);
        refreshActionButtons();
    }

    private void onHideAllRoutesClicked() {
        if (showAllMode) {
            RouteVisibility.setAll(manager, services.dungeonConfig(), RouteVisibility.hiddenRoutes(manager, selectedZoneId), true);
            refreshActionButtons();
            return;
        }
        List<WaypointGroup> shownRoutes = RouteVisibility.shownRoutes(manager, selectedZoneId);
        if (shownRoutes.isEmpty()) {
            clearHideAllConfirmation();
            refreshActionButtons();
            return;
        }
        long now = System.currentTimeMillis();
        LinkedHashSet<String> shownRouteIds = routeIds(shownRoutes);
        if (!hideAllConfirmation.matches(shownRouteIds, now)) {
            hideAllConfirmation.arm(shownRouteIds, now, CONFIRM_WINDOW_MS);
            hideAllRoutesBtn.setMessage(GuiTokens.colored(Component.translatable("waypointer.common.confirm"), DANGER));
            return;
        }
        RouteVisibility.setAll(manager, services.dungeonConfig(), shownRoutes, false);
        clearHideAllConfirmation();
        deleteConfirmation.clear();
        refreshActionButtons();
    }

    private void openNewFolderEditor() {
        if (isStructureBrowseZone(selectedZoneId)) return;
        if (isTemporaryZone(selectedZoneId) || isDungeonRoomsZone(selectedZoneId)) return;
        openFolderEditor(null, List.copyOf(selectedGroupIds));
    }

    void openFolderEditor(RouteFolder folder, List<String> selectedIds) {
        if (folder != null && folder.runtimeOnly()) return;
        String zoneId = folder == null ? selectedZoneId : folder.zoneId();
        MinecraftCompat.setScreen(minecraft, new RouteFolderEditScreen(this, manager, zoneId, folder, selectedIds));
    }

    private void moveSelectedRouteBy(int delta) {
        if (!searchQuery.isBlank()) return;
        List<WaypointGroup> selected = selectedVisibleGroups();
        if (selected.size() != 1) return;
        WaypointGroup group = selected.getFirst();
        if (!manager.moveGroupBy(group.id(), delta)) return;
        selectOnlyGroupId(group.id());
        refreshActionButtons();
    }

    private void onDeleteClicked() {
        requestDelete(selectedVisibleGroups());
    }

    /**
     * Deletes {@code targets} on the second press within the confirmation window; the first press
     * arms the Delete button. The routes removed are exactly the ones the press was for.
     */
    private void requestDelete(List<WaypointGroup> targets) {
        Button deleteBtn = footerButtons.get(FooterAction.DELETE);
        if (targets.isEmpty()) {
            flashDeleteLabel(Component.translatable("waypointer.screen.main.delete.select"));
            return;
        }
        LinkedHashSet<String> ids = routeIds(targets);
        long now = System.currentTimeMillis();
        if (deleteConfirmation.matches(ids, now)) {
            manager.removeAll(ids);
            clearRouteSelection();
            refreshActionButtons();
            resetDeleteButton();
            return;
        }
        deleteConfirmation.arm(ids, now, CONFIRM_WINDOW_MS);
        if (deleteBtn != null) {
            Component target = targets.size() == 1
                    ? Component.translatable("waypointer.screen.main.delete.target.one",
                            RouteListPresentation.displayGroupName(targets.getFirst()))
                    : Component.translatable("waypointer.screen.main.delete.target.many", targets.size());
            deleteBtn.setMessage(GuiTokens.colored(Component.translatable("waypointer.common.confirm"), DANGER));
            deleteBtn.setTooltip(Tooltip.create(
                    Component.translatable("waypointer.screen.main.delete.confirm.tooltip", target)));
        }
    }

    private static LinkedHashSet<String> routeIds(Collection<WaypointGroup> groups) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (WaypointGroup group : groups) {
            if (group != null) ids.add(group.id());
        }
        return ids;
    }

    private void resetDeleteButton() {
        Button deleteBtn = footerButtons.get(FooterAction.DELETE);
        if (deleteBtn == null) return;
        deleteBtn.setMessage(Component.translatable("waypointer.screen.main.delete"));
        deleteBtn.setTooltip(Tooltip.create(Component.translatable("waypointer.screen.main.delete.tooltip")));
    }

    private void flashDeleteLabel(Component message) {
        Button deleteBtn = footerButtons.get(FooterAction.DELETE);
        if (deleteBtn == null) return;
        deleteBtn.setMessage(message);
        deleteBtn.setTooltip(null);
        labelFlashUntil = System.currentTimeMillis() + LABEL_FLASH_MS;
    }

    private void clearHideAllConfirmation() {
        hideAllConfirmation.clear();
        resetHideAllRoutesButton();
    }

    private void resetHideAllRoutesButton() {
        if (hideAllRoutesBtn == null) return;
        hideAllRoutesBtn.setMessage(Component.translatable(showAllMode
                ? "waypointer.screen.main.show_all" : "waypointer.screen.main.hide_all"));
        hideAllRoutesBtn.icon(showAllMode ? Icons.Icon.EYE : Icons.Icon.EYE_OFF);
        hideAllRoutesBtn.setTooltip(toolsCompact ? Tooltip.create(hideAllRoutesBtn.getMessage()) : null);
    }

    /** Re-derives every footer and toolbar button's state from the selection and the routes. */
    void refreshActionButtons() {
        boolean browseOnly = isStructureBrowseZone(selectedZoneId);
        setActive(FooterAction.NEW, !browseOnly);
        setActive(FooterAction.IMPORT_EXPORT, !browseOnly);
        if (browseButton != null) browseButton.active = !browseOnly;
        if (publishDraft != null) refreshPublishButtons();
        if (hideAllRoutesBtn != null) {
            boolean hasShownRoutes = !RouteVisibility.shownRoutes(manager, selectedZoneId).isEmpty();
            boolean hasHiddenRoutes = !RouteVisibility.hiddenRoutes(manager, selectedZoneId).isEmpty();
            showAllMode = !hasShownRoutes && hasHiddenRoutes;
            hideAllRoutesBtn.active = hasShownRoutes || hasHiddenRoutes;
            if (!hasShownRoutes) hideAllConfirmation.clear();
            if (!hideAllConfirmation.isArmed(System.currentTimeMillis())) resetHideAllRoutesButton();
        }
        List<WaypointGroup> selected = selectedVisibleGroups();
        if (moveZoneButton != null) {
            moveZoneButton.visible = Zone.PRIVATE_WORLD.id().equals(selectedZoneId);
            moveZoneButton.active = moveZoneButton.visible && selected.size() == 1;
        }
        ReorderActionState reorder = reorderActionState(manager, selectedZoneId, searchQuery, selected);
        setActive(FooterAction.MOVE_UP, reorder.moveUp());
        setActive(FooterAction.MOVE_DOWN, reorder.moveDown());
        syncHeaderButtons();
        syncSearchBoxGeometry();
    }

    private void setActive(FooterAction action, boolean active) {
        Button button = footerButtons.get(action);
        if (button != null) button.active = active;
    }

    static ReorderActionState reorderActionState(ActiveGroupManager manager, String selectedZoneId,
                                                 String searchQuery, List<WaypointGroup> selected) {
        if (manager == null || selected == null || selected.size() != 1
                || isTemporaryZone(selectedZoneId)
                || searchQuery != null && !searchQuery.isBlank()) {
            return ReorderActionState.DISABLED;
        }
        WaypointGroup group = selected.getFirst();
        boolean correctView = group != null && (isDungeonRoomsZone(selectedZoneId)
                ? group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                : group.routeKind() == WaypointGroup.RouteKind.REGULAR && group.zoneId().equals(selectedZoneId));
        if (!correctView) return ReorderActionState.DISABLED;
        return new ReorderActionState(manager.canMoveGroupBy(group.id(), -1), manager.canMoveGroupBy(group.id(), 1));
    }

    // Publish draft ------------------------------------------------------------------------------

    private List<WaypointGroup> selectedPublishGroups() {
        return RouteMenuExport.logicalSelectedGroups(manager, selectedZoneId, selectedGroupIds);
    }

    private void addSelectionToPublishDraft() {
        publishDraft.addRoutes(selectedPublishGroups());
        refreshActionButtons();
    }

    private void removeSelectionFromPublishDraft() {
        publishDraft.removeRoutes(selectedPublishGroups());
        refreshActionButtons();
    }

    private void refreshPublishButtons() {
        List<WaypointGroup> selectedForPublish = selectedPublishGroups();
        RoutePickerHost draft = publishDraft;
        Button add = footerButtons.get(FooterAction.ADD_TO_PUBLISH);
        if (add != null) {
            boolean compatible = selectedForPublish.stream().allMatch(draft::accepts);
            boolean mixed = draft.routeKind() != null && selectedForPublish.stream()
                    .anyMatch(group -> group.routeKind() != draft.routeKind());
            add.active = compatible && selectedForPublish.stream().anyMatch(group -> !draft.contains(group));
            add.setTooltip(mixed ? Tooltip.create(Component.translatable(
                    "waypointer.screen.route_publish.validation.mixed_routes")) : null);
        }
        Button remove = footerButtons.get(FooterAction.REMOVE_FROM_PUBLISH);
        if (remove != null) {
            long selectedCount = selectedForPublish.stream().filter(draft::contains).count();
            remove.active = selectedCount > 0 && selectedCount < draft.routeCount();
        }
    }

    boolean addToPublishDraft(WaypointGroup group) {
        if (publishDraft == null) return false;
        if (!CatalogPublishFormModel.eligible(group) || !acceptsPublishDraft(group)) return false;
        publishDraft.addRoutes(List.of(group));
        MinecraftCompat.setScreen(minecraft, publishDraft.screen());
        return true;
    }

    boolean togglePublishDraft(WaypointGroup group) {
        if (publishDraft == null) return false;
        if (publishDraft.contains(group)) {
            if (publishDraft.routeCount() > 1) publishDraft.removeRoutes(List.of(group));
        } else if (CatalogPublishFormModel.eligible(group) && acceptsPublishDraft(group)) {
            publishDraft.addRoutes(List.of(group));
        }
        refreshActionButtons();
        return true;
    }

    boolean acceptsPublishDraft(WaypointGroup group) {
        return publishDraft == null || publishDraft.routeKind() == null
                || group.routeKind() == publishDraft.routeKind();
    }

    // Import and export --------------------------------------------------------------------------

    private void importFromClipboard() {
        if (isStructureBrowseZone(selectedZoneId)) return;
        Zone current = manager.currentZone();
        importer.importFromClipboard(minecraft.keyboardHandler.getClipboard(),
                WaypointerZoneCatalog.importTargetZoneId(selectedZoneId, current == null ? null : current.id()));
    }

    private void exportRoute(WaypointGroup group) {
        if (!selectedGroupIds.contains(group.id())) {
            selectOnlyGroupId(group.id());
            refreshActionButtons();
        }
        exportSelection();
    }

    private void exportSelection() {
        RouteMenuExport.Targets targets = RouteMenuExport.resolve(manager, selectedZoneId, selectedGroupIds,
                selectedFolderId, routeList.visibleGroups());
        if (targets.isEmpty()) {
            flashMainNotice(RouteMenuExport.emptyExportNotice(selectedZoneId));
            return;
        }
        List<WaypointGroup> groups = targets.groups();
        if (targets.source() == RouteMenuExport.Source.FOLDER) {
            ExportScreen.openForFolder(this, config, manager, targets.label(), groups);
        } else if (groups.size() == 1) {
            ExportScreen.openForGroup(this, config, manager, groups.getFirst());
        } else if (targets.source() == RouteMenuExport.Source.SELECTION) {
            ExportScreen.openForSelectedGroups(this, config, manager, groups);
        } else {
            ExportScreen.openForGroups(this, config, manager, groups, targets.label());
        }
    }
}
