package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.crystal.CrystalHollowsProjection;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.config.AppearanceClipboard;
import com.babbur.waypointer.config.AppearanceReset;
import com.babbur.waypointer.config.AppearanceScope;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.debug.ConfigChangeHistory;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.screen.settings.RecentSettings;
import com.babbur.waypointer.screen.settings.Setting;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.babbur.waypointer.screen.settings.SettingsSearch;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.FooterLayout;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static com.babbur.waypointer.compat.InputCompat.KEY_END;
import static com.babbur.waypointer.compat.InputCompat.KEY_F;
import static com.babbur.waypointer.compat.InputCompat.KEY_HOME;
import static com.babbur.waypointer.compat.InputCompat.KEY_PAGE_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_PAGE_UP;
import static com.babbur.waypointer.compat.InputCompat.MOUSE_BUTTON_LEFT;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.GuiTokens.SIDEBAR_W;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.opticalTextY;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.screen.SettingsRows.BUTTON_TEXT_PADDING;
import static com.babbur.waypointer.screen.SettingsRows.CHILD_INDENT;
import static com.babbur.waypointer.screen.SettingsRows.CONTROL_RIGHT_INSET;
import static com.babbur.waypointer.screen.SettingsRows.MIN_CONTROL_W;
import static com.babbur.waypointer.screen.SettingsRows.SETTING_ROW_PITCH;

public final class SettingsScreen extends Screen {

    private static final int SCROLL_BOTTOM_SLACK = 8;
    private static final long HIGHLIGHT_MS = 1_500L;
    /** {@link FocusMemory#slot()} for a row's reset dot. */
    private static final int DOT_SLOT = -1;
    private static final long LOOK_STATUS_MS = 3_000L;
    static final int RAIL_W = Icons.SIZE + GAP * 2 + 4;
    static final int MIN_MAIN_WITH_FULL_SIDEBAR = 340;

    static final String RECENT_ID = "recent";
    static final String CHANGED_ID = "changed";
    static final String UPDATE_ID = "update";
    static final String SCOPED_SECTION_PREFIX = "appearance.";
    static final String SCOPED_VISIBILITY_ID = "scope.visibility";

    private static final int SCOPED_BACKDROP = 0x20000000;
    static final int SCOPED_PANEL = 0x800E1014;

    private static final Set<String> STRUCTURAL_IDS = computeStructuralIds();

    private static String lastCategoryId;


    private final Screen parent;

    private final WaypointerConfig config;
    private final WaypointerConfig globalConfig;
    private final ClientServices services;
    /** The settings code and preset buttons. */
    private final SettingsBulkActions bulkActions;
    /** The category list down the left, or its icon rail on narrow screens. */
    private final SettingsSidebar sidebar;
    private final AppearanceTarget target;
    private final List<SettingsCatalog.Category> categories;
    private Map<String, Component> zoneOverrideTags = Map.of();
    private Button resetLookButton;
    private Button resetEverywhereButton;
    private long everywhereCheckedAt;
    private boolean everywhereAvailable;
    private long zoneResetCheckedAt;
    private String zoneResetCheckedKey;
    private boolean zoneResetAvailable;
    private Button scopeSwitcher;
    private final ContextMenuOverlay contextMenu = new ContextMenuOverlay();
    private final DungeonConfig dungeonConfig;
    private final SettingsSearchBar search;
    private final SettingsRows rows;
    private String activeCategoryId;
    /** The rows' offset in pixels; its content includes {@link #SCROLL_BOTTOM_SLACK}. */
    private final ScrollState scroll = new ScrollState();
    /** Rows, footer and update page need rebuilding; the search box, sidebar and scope switcher stay. */
    private boolean refreshPending;
    /** Everything needs rebuilding, because the layout itself changed. */
    private boolean rebuildPending;
    private Layout layout;
    /** Rows, update page and footer widgets: what {@link #refreshBody()} replaces. */
    private final List<AbstractWidget> bodyWidgets = new ArrayList<>();
    /** The controls that scroll with the rows and are clipped to the row viewport. */
    private final Set<GuiEventListener> rowControls = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<FooterButton> footerButtons = new ArrayList<>();
    private Component headerInfo = Component.empty();
    private ListNavigationWidget sidebarNavigation;
    private boolean refocusSidebarAfterRebuild;
    private String pendingScrollToSettingId;
    private String highlightSettingId;
    private long highlightUntilMillis;
    private Component railTooltip;


    private Component lookStatus;
    private long lookStatusUntil;

    /** The "Update available" page; created on the first {@link #init()}, when the font is known. */
    private SettingsUpdatePage updatePage;
    private boolean peeking;

    // Footer actions are fields so a rebuilt footer can find the same button again.
    private final Runnable resetLookAction = this::resetLook;
    private final Runnable resetEverywhereAction = this::resetLookEverywhere;
    private final Runnable copyLookAction = this::copyLook;
    private final Runnable pasteLookAction = this::pasteLook;
    private final Runnable togglePeekAction = this::togglePeek;

    public SettingsScreen(Screen parent, ClientServices services) {
        this(parent, services, null);
    }

    private SettingsScreen(Screen parent, ClientServices services, AppearanceTarget target) {
        super(target == null
                ? Component.translatable("waypointer.screen.settings.title")
                : Component.translatable("waypointer.screen.appearance.title", target.coloredName()));
        this.parent = parent;
        this.target = target;
        this.services = services;
        this.globalConfig = services.config();
        this.config = target == null ? globalConfig : target.scope().effective();
        this.dungeonConfig = services.dungeonConfig();
        this.bulkActions = new SettingsBulkActions(this, config, dungeonConfig,
                this::afterBulkConfigChange, () -> refreshPending = true);
        Host host = new Host();
        this.search = new SettingsSearchBar(host);
        this.rows = new SettingsRows(host, services, config, globalConfig, dungeonConfig, target, bulkActions);
        this.categories = target == null
                ? SettingsCatalog.categories()
                : appearanceCategories(target::includes);
        this.sidebar = new SettingsSidebar(target, categories, this::updatePageAvailable);
        if (target != null) {
            this.activeCategoryId = target.scope().count() > 0 ? CHANGED_ID : categories.getFirst().id();
            return;
        }
        boolean lastStillValid = categoryById(lastCategoryId) != null
                || (RECENT_ID.equals(lastCategoryId) && !RecentSettings.isEmpty());
        this.activeCategoryId = lastStillValid
                ? lastCategoryId
                : categories.getFirst().id();
    }

    static SettingsScreen forAppearance(Screen parent, ClientServices services, AppearanceTarget target) {
        return new SettingsScreen(parent, services, Objects.requireNonNull(target));
    }

    public static boolean openRouteAppearance(ClientServices services, WaypointGroup route) {
        ActiveGroupManager manager = services.manager();
        AppearanceTarget target = AppearanceTarget.route(manager, services.config(), route, manager::fireDataChanged);
        if (target == null) return false;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> MinecraftCompat.setScreen(client, forAppearance(null, services, target)));
        return true;
    }

    public static boolean openWaypointAppearance(ClientServices services, WaypointGroup route, int index) {
        ActiveGroupManager manager = services.manager();
        AppearanceTarget target = AppearanceTarget.waypoint(manager, services.config(), route, index,
                manager::fireDataChanged);
        if (target == null) return false;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> MinecraftCompat.setScreen(client, forAppearance(null, services, target)));
        return true;
    }

    public static void openZoneAppearance(ClientServices services, String zoneKey) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> MinecraftCompat.setScreen(client, forAppearance(null, services,
                AppearanceTarget.zone(services.config(), zoneKey))));
    }

    public static void openGlobalAppearance(ClientServices services) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            SettingsScreen screen = new SettingsScreen(null, services);
            screen.activeCategoryId = SettingsCatalog.APPEARANCE_CATEGORY;
            lastCategoryId = SettingsCatalog.APPEARANCE_CATEGORY;
            MinecraftCompat.setScreen(client, screen);
        });
    }

    public static List<String> appearanceZoneKeys(ActiveGroupManager manager,
                                                  WaypointerConfig config) {
        List<String> routeZones = manager.allGroups().stream()
                .filter(group -> !group.temp() && !group.runtimeOnly())
                .map(WaypointGroup::zoneId).distinct().toList();
        return AppearanceTarget.switcherZoneKeys(manager.currentZone(), routeZones, config.zoneStyles().keySet());
    }

    public static Component appearanceZoneLabel(String zoneKey) {
        return AppearanceTarget.zoneLabel(zoneKey);
    }

    public static void open(ClientServices services) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> MinecraftCompat.setScreen(client, new SettingsScreen(null, services)));
    }

    static List<SettingsCatalog.Category> appearanceCategories(Predicate<String> include) {
        Set<String> supported = WaypointStyles.supportedProperties();
        Predicate<Setting> keep = setting -> supported.contains(setting.id())
                && include.test(setting.id())
                && setting.store() == Setting.Store.MAIN
                && setting.kind() != Setting.Kind.HIDDEN && setting.kind() != Setting.Kind.ACTION;
        List<SettingsCatalog.Category> out = new ArrayList<>();
        List<SettingsCatalog.Group> elsewhere = new ArrayList<>();
        for (SettingsCatalog.Category category : SettingsCatalog.categories()) {
            if (SettingsCatalog.APPEARANCE_CATEGORY.equals(category.id())) {
                for (Section section : sections(category)) {
                    List<SettingsCatalog.Group> groups = new ArrayList<>();
                    for (SettingsCatalog.Group group : section.groups()) {
                        SettingsCatalog.Group kept = keptGroup(group, keep);
                        if (kept != null) groups.add(kept);
                    }
                    if (groups.isEmpty()) continue;
                    // Translated up front: the scoped sidebar and search show these labels as they are.
                    String label = section.heading().captioned()
                            ? SettingsText.groupCaption(category, section.heading())
                            : SettingsText.categoryLabel(category);
                    out.add(new SettingsCatalog.Category(SCOPED_SECTION_PREFIX + section.id(),
                            label, null, null, List.copyOf(groups)));
                }
            } else {
                for (SettingsCatalog.Group group : category.groups()) {
                    SettingsCatalog.Group kept = keptGroup(group, keep);
                    if (kept != null) elsewhere.add(kept);
                }
            }
        }
        if (!elsewhere.isEmpty()) {
            out.add(new SettingsCatalog.Category(SCOPED_VISIBILITY_ID, Component.translatable(
                    "waypointer.screen.appearance.section.visibility").getString(), null, null,
                    List.copyOf(elsewhere)));
        }
        return List.copyOf(out);
    }

    private static SettingsCatalog.Group keptGroup(SettingsCatalog.Group group, Predicate<Setting> keep) {
        List<Setting> settings = group.settings().stream().filter(keep).toList();
        if (settings.isEmpty()) return null;
        boolean parentKept = group.parentSettingId() != null
                && settings.getFirst().id().equals(group.parentSettingId());
        return parentKept
                ? new SettingsCatalog.Group(null, group.parentSettingId(),
                        group.childrenVisibleWhen(), settings)
                : new SettingsCatalog.Group(null, null, null, settings);
    }

    public static SettingsScreen atSetting(Screen parent, ClientServices services, String settingId) {
        SettingsScreen screen = new SettingsScreen(parent, services);
        SettingsCatalog.Category home = screen.categoryOf(settingId);
        if (home != null) {
            screen.activeCategoryId = home.id();
            lastCategoryId = home.id();
            screen.pendingScrollToSettingId = settingId;
            screen.highlightSettingId = settingId;
            screen.highlightUntilMillis = System.currentTimeMillis() + HIGHLIGHT_MS;
        }
        return screen;
    }

    /** A settings screen that opens on {@code categoryId}, such as {@link #UPDATE_ID}. */
    static SettingsScreen atCategory(Screen parent, ClientServices services, String categoryId) {
        SettingsScreen screen = new SettingsScreen(parent, services);
        screen.activeCategoryId = categoryId;
        return screen;
    }

    /** The search box; null until the screen is shown, or when it is too narrow for one. */
    EditBox searchBox() {
        return search.box();
    }

    /** The rows on show, top to bottom. */
    List<SettingsRows.Row> shownRows() {
        return rows.all();
    }

    /** Full rebuilds (resize, return from a child screen, layout change) keep the search caret. */
    @Override
    protected void rebuildWidgets() {
        search.beforeRebuild();
        super.rebuildWidgets();
    }

    @Override
    protected void init() {
        search.detach();
        sidebarNavigation = null;
        scopeSwitcher = null;
        clearBody();
        contextMenu.close();
        rebuildPending = false;
        refreshPending = false;
        if (updatePage == null) updatePage = new SettingsUpdatePage(this, font);
        pollUpdate();
        peeking &= peekAvailable();
        List<GuiTokens.ButtonSpec> actions = footerActions();
        layout = layoutFor(actions);
        rows.measure(layout);
        if (!peeking) {
            addScopeSwitcher(layout);
            search.add(layout.mainLeft() + GAP, layout.top() + 4,
                    scopeSwitcher == null ? layout.mainRight() : scopeSwitcher.getX());
            addSidebarNavigation(layout);
        }
        buildBody(actions);
    }

    /**
     * Rebuilds the rows, the update page and the footer in place. The search box keeps its caret and
     * focus; a focused row control or footer button gets focus back after the rebuild.
     */
    private void refreshBody() {
        refreshPending = false;
        List<GuiTokens.ButtonSpec> actions = footerActions();
        if (!layoutFor(actions).equals(layout)) {
            // The footer grew or shrank, so the sidebar and search box move too.
            rebuildPending = true;
            return;
        }
        FocusMemory focus = rememberFocus();
        clearBody();
        buildBody(actions);
        restoreFocus(focus);
    }

    private void clearBody() {
        for (AbstractWidget widget : bodyWidgets) removeWidget(widget);
        bodyWidgets.clear();
        rowControls.clear();
        footerButtons.clear();
        rows.clear();
        sidebar.invalidate();
        resetLookButton = null;
        resetEverywhereButton = null;
        everywhereCheckedAt = 0;
        if (updatePage != null) updatePage.clearWidgets();
    }

    private void buildBody(List<GuiTokens.ButtonSpec> actions) {
        rows.setInheritedSnapshot(target == null ? null : target.scope().inherited());
        zoneOverrideTags = target == null ? zoneOverrideTags(globalConfig) : Map.of();
        if (!peeking) {
            buildRows(layout);
            rows.refreshStates(layout, scroll.offset());
        }
        buildFooter(actions);
    }

    private void buildFooter(List<GuiTokens.ButtonSpec> actions) {
        for (GuiTokens.FooterPlacement placement : GuiTokens.footerPlacements(
                width, height - FooterLayout.HEIGHT, actions, doneSpec(), font, PAD_OUTER, GAP_SECTION)) {
            GuiTokens.ButtonSpec spec = placement.spec();
            Component label = Component.literal(spec.label());
            Button button = spec.icon() == null
                    ? styledButton(placement.x(), placement.y(), placement.width(), BTN_H, label,
                            b -> spec.onClick().run(), spec.tooltip())
                    : styledButton(placement.x(), placement.y(), placement.width(), BTN_H, label,
                            b -> spec.onClick().run(), spec.tooltip(), spec.icon());
            addBodyWidget(button);
            footerButtons.add(new FooterButton(spec.onClick(), button));
            if (spec.onClick() == resetLookAction) resetLookButton = button;
            if (spec.onClick() == resetEverywhereAction) resetEverywhereButton = button;
        }
    }

    private void addBodyWidget(AbstractWidget widget) {
        addRenderableWidget(widget);
        bodyWidgets.add(widget);
    }

    private record FooterButton(Runnable action, Button button) {}

    /** Which control had focus before a rebuild: a row slot by setting id, or a footer button by action. */
    private record FocusMemory(String settingId, int slot, Runnable footerAction) {}

    private FocusMemory rememberFocus() {
        GuiEventListener focused = getFocused();
        if (focused == null) return null;
        for (SettingsRows.Row row : rows.all()) {
            if (row.setting == null) continue;
            for (int i = 0; i < row.widgets.size(); i++) {
                if (row.widgets.get(i).widget() == focused) return new FocusMemory(row.setting.id(), i, null);
            }
            if (row.dot != null && row.dot.widget() == focused) {
                return new FocusMemory(row.setting.id(), DOT_SLOT, null);
            }
        }
        for (FooterButton button : footerButtons) {
            if (button.button() == focused) return new FocusMemory(null, 0, button.action());
        }
        return null;
    }

    private void restoreFocus(FocusMemory memory) {
        if (memory == null) return;
        AbstractWidget widget = null;
        if (memory.footerAction() != null) {
            for (FooterButton button : footerButtons) {
                if (button.action() == memory.footerAction()) widget = button.button();
            }
        } else {
            SettingsRows.Row row = rows.bySettingId(memory.settingId());
            if (row != null && !row.widgets.isEmpty()) {
                boolean dot = memory.slot() == DOT_SLOT && row.dot != null && row.dot.widget().visible;
                widget = dot ? row.dot.widget()
                        : row.widgets.get(Math.clamp(memory.slot(), 0, row.widgets.size() - 1)).widget();
            }
        }
        if (widget != null && widget.visible && widget.active) setInitialFocus(widget);
    }

    private List<GuiTokens.ButtonSpec> footerActions() {
        List<GuiTokens.ButtonSpec> out = new ArrayList<>();
        if (target != null && !peeking) {
            out.add(new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.appearance.reset", target.name()).getString(),
                    -1, resetLookAction,
                    Tooltip.create(Component.translatable("waypointer.screen.appearance.reset.tooltip",
                            inheritedFrom()))));
        }
        if (target == null && !peeking && appearanceCategoryShown()) {
            out.add(new GuiTokens.ButtonSpec(
                    Component.translatable("waypointer.screen.appearance.reset_everywhere").getString(),
                    -1, resetEverywhereAction,
                    Tooltip.create(Component.translatable("waypointer.screen.appearance.reset_everywhere.tooltip"))));
        }
        if (!peeking && (target != null || appearanceCategoryShown())) {
            out.add(new GuiTokens.ButtonSpec(Component.translatable(
                    "waypointer.screen.appearance.copy").getString(), -1, copyLookAction,
                    Tooltip.create(Component.translatable("waypointer.screen.appearance.copy.tooltip",
                            lookName())), Icons.Icon.SHARE));
            AppearanceClipboard.Copied copied = AppearanceClipboard.copied();
            if (copied != null) {
                out.add(new GuiTokens.ButtonSpec(Component.translatable(
                        "waypointer.screen.appearance.paste", copied.count()).getString(), -1, pasteLookAction,
                        Tooltip.create(Component.translatable("waypointer.screen.appearance.paste.tooltip",
                                copied.count(), copied.source(), lookName())), Icons.Icon.DOWNLOAD));
            }
        }
        if (peekAvailable()) {
            out.add(new GuiTokens.ButtonSpec(Component.translatable(peeking
                    ? "waypointer.screen.settings.peek.off"
                    : "waypointer.screen.group_edit.peek").getString(), -1, togglePeekAction)
                    .withIcon(peeking ? Icons.Icon.EYE_OFF : Icons.Icon.EYE));
        }
        return out;
    }

    private void togglePeek() {
        peeking = !peeking;
        contextMenu.close();
        rebuildWidgets();
    }

    /** The global appearance category is open and not hidden behind search results. */
    private boolean appearanceCategoryShown() {
        return SettingsCatalog.APPEARANCE_CATEGORY.equals(activeCategoryId) && !search.active();
    }

    boolean peekAvailable() {
        return minecraft.level != null && (target != null || appearanceCategoryShown());
    }

    /** The level being edited, as the copy and paste tooltips name it. */
    private String lookName() {
        return target == null
                ? Component.translatable("waypointer.screen.appearance.everywhere").getString()
                : target.name().getString();
    }

    private void copyLook() {
        int copied = target == null
                ? AppearanceClipboard.copyGlobal(globalConfig, lookName())
                : AppearanceClipboard.copy(target.scope(), lookName());
        setLookStatus(copied == 0
                ? Component.translatable("waypointer.screen.appearance.copy.nothing", lookName())
                : Component.translatable("waypointer.screen.appearance.copied", copied, lookName()));
        refreshPending = true;
    }

    private void pasteLook() {
        int pasted;
        if (target == null) {
            pasted = AppearanceClipboard.pasteGlobal(globalConfig);
        } else {
            pasted = AppearanceClipboard.paste(target.scope(), target::includes);
            if (pasted > 0) afterScopedWrite();
        }
        AppearanceClipboard.Copied copied = AppearanceClipboard.copied();
        int skipped = copied == null ? 0 : copied.count() - pasted;
        setLookStatus(skipped > 0
                ? Component.translatable("waypointer.screen.appearance.pasted_some", pasted, lookName(), skipped)
                : Component.translatable("waypointer.screen.appearance.pasted", pasted, lookName()));
        refreshPending = true;
    }

    private void setLookStatus(Component status) {
        lookStatus = status;
        lookStatusUntil = System.currentTimeMillis() + LOOK_STATUS_MS;
    }

    /** The copy/paste result, shown for a few seconds above the footer. */
    Component lookStatus() {
        return lookStatus != null && System.currentTimeMillis() < lookStatusUntil ? lookStatus : null;
    }

    /** Clears everything set at this level, after asking, so the look follows its parents again. */
    private void resetLook() {
        AppearanceTarget resetting = target;
        if (resetting == null) return;
        if (resetting.scope().level() == AppearanceScope.Level.ZONE) {
            resetZoneLook(resetting);
            return;
        }
        int count = resetting.scope().count();
        if (count == 0) return;
        ConfirmDialogScreen.askDestructive(this,
                Component.translatable("waypointer.screen.appearance.reset.title", resetting.name()),
                Component.translatable("waypointer.screen.appearance.reset.message", count, inheritedFrom()),
                Component.translatable("waypointer.screen.appearance.reset.action"),
                () -> {
                    if (target != resetting) return;
                    resetting.scope().clear();
                    afterScopedWrite();
                    refreshPending = true;
                });
    }

    /**
     * A zone's reset clears everything set inside it too (its rooms or floors, routes and
     * waypoints), so the zone's look then reaches all of them, as after Reset look everywhere.
     */
    private void resetZoneLook(AppearanceTarget resetting) {
        var manager = services.manager();
        String zoneKey = resetting.scope().key();
        AppearanceReset.Counts planned = AppearanceReset.countInZone(globalConfig, manager.allGroupsList(), zoneKey);
        if (!planned.any()) return;
        ConfirmDialogScreen.askDestructive(this,
                Component.translatable("waypointer.screen.appearance.reset.title", resetting.name()),
                Component.translatable("waypointer.screen.appearance.reset_zone.message",
                        planned.zones(), planned.routes(), planned.waypoints()),
                Component.translatable("waypointer.screen.appearance.reset.action"),
                () -> {
                    if (target != resetting) return;
                    AppearanceReset.Counts done = AppearanceReset.applyInZone(globalConfig,
                            manager.allGroupsList(), zoneKey);
                    if (zoneKey.equals("crystal_hollows")) CrystalHollowsProjection.refreshStyles(manager, globalConfig);
                    if (!done.changedRoutes().isEmpty()) manager.fireDataChangedFor(done.changedRoutes());
                    afterScopedWrite();
                    refreshPending = true;
                });
    }

    /** Whether Reset look has anything to clear; a zone's count covers what is set inside it. */
    private boolean resetLookAvailable() {
        if (target == null) return false;
        if (target.scope().level() != AppearanceScope.Level.ZONE) return target.scope().count() > 0;
        long now = System.currentTimeMillis();
        if (now >= zoneResetCheckedAt + 500 || !target.scope().key().equals(zoneResetCheckedKey)) {
            zoneResetCheckedAt = now;
            zoneResetCheckedKey = target.scope().key();
            zoneResetAvailable = AppearanceReset.countInZone(globalConfig, services.manager().allGroupsList(),
                    zoneResetCheckedKey).any();
        }
        return zoneResetAvailable;
    }

    /** Reset look everywhere is greyed out, saying why, while nothing has its own look. */
    private void refreshResetEverywhere() {
        long now = System.currentTimeMillis();
        if (everywhereCheckedAt != 0 && now < everywhereCheckedAt + 500) return;
        everywhereCheckedAt = now;
        boolean available = AppearanceReset.count(globalConfig, services.manager().allGroupsList()).any();
        if (available == everywhereAvailable && resetEverywhereButton.active == available) return;
        everywhereAvailable = available;
        resetEverywhereButton.active = available;
        resetEverywhereButton.setTooltip(Tooltip.create(Component.translatable(available
                ? "waypointer.screen.appearance.reset_everywhere.tooltip"
                : "waypointer.screen.appearance.reset_everywhere.nothing")));
    }

    /** Clears the look of every zone, route and waypoint, after asking, so all follow Global. */
    private void resetLookEverywhere() {
        var manager = services.manager();
        AppearanceReset.Counts planned = AppearanceReset.count(globalConfig, manager.allGroupsList());
        if (!planned.any()) {
            setLookStatus(Component.translatable("waypointer.screen.appearance.reset_everywhere.nothing"));
            return;
        }
        ConfirmDialogScreen.askDestructive(this,
                Component.translatable("waypointer.screen.appearance.reset_everywhere.title"),
                Component.translatable("waypointer.screen.appearance.reset_everywhere.message",
                        planned.zones(), planned.routes(), planned.waypoints()),
                Component.translatable("waypointer.screen.appearance.reset.action"),
                () -> {
                    AppearanceReset.Counts done = AppearanceReset.apply(globalConfig, manager.allGroupsList());
                    CrystalHollowsProjection.refreshStyles(manager, globalConfig);
                    if (!done.changedRoutes().isEmpty()) manager.fireDataChangedFor(done.changedRoutes());
                    sidebar.invalidate();
                    refreshPending = true;
                });
    }

    /**
     * Whether the look being edited applies where the player is, so the world behind the screen
     * shows it: the screen then lightens to let it be seen. A zone you are not in, or a route of
     * another zone, keeps the normal dark background.
     */
    private boolean previewsHere() {
        if (target == null || services == null || services.manager() == null) return false;
        var manager = services.manager();
        AppearanceScope scope = target.scope();
        return switch (scope.level()) {
            case ZONE -> zoneHere(manager.currentZone(), scope.key()) || zoneHere(manager.locationZone(), scope.key());
            case ROUTE -> routeHere(manager, scope.key());
            case WAYPOINT -> routeHere(manager, scope.key().replaceFirst("#\\d+$", ""));
            default -> true;
        };
    }

    private static boolean zoneHere(Zone zone, String zoneKey) {
        return zone != null && WaypointStyles.zoneKeys(zone.id()).contains(zoneKey);
    }

    private static boolean routeHere(ActiveGroupManager manager, String groupId) {
        WaypointGroup group = manager.get(groupId);
        if (group == null) return false;
        Zone current = manager.currentZone();
        Zone location = manager.locationZone();
        return current != null && Zone.sharesRoutes(group.zoneId(), current.id())
                || location != null && Zone.sharesRoutes(group.zoneId(), location.id());
    }

    /** Where this level's look comes from once nothing is set here. */
    private Component inheritedFrom() {
        return Component.translatable(switch (target.scope().level()) {
            case WAYPOINT -> "waypointer.screen.appearance.reset.parent.waypoint";
            case ROUTE -> "waypointer.screen.appearance.reset.parent.route";
            default -> "waypointer.screen.appearance.reset.parent.zone";
        });
    }

    private static Map<String, Component> zoneOverrideTags(WaypointerConfig config) {
        Map<String, List<String>> zonesByProperty = new HashMap<>();
        config.zoneStyles().forEach((zone, style) -> style.values().keySet().forEach(
                property -> zonesByProperty.computeIfAbsent(property, k -> new ArrayList<>()).add(zone)));
        Map<String, Component> tags = new HashMap<>();
        zonesByProperty.forEach((property, zones) -> tags.put(property, zones.size() == 1
                ? Component.translatable("waypointer.screen.appearance.zone_overrides",
                        AppearanceTarget.zoneLabel(zones.getFirst()))
                : Component.translatable("waypointer.screen.appearance.zones_override", zones.size())));
        return tags;
    }

    private void addScopeSwitcher(Layout layout) {
        boolean zoneScope = target != null && target.scope().level() == AppearanceScope.Level.ZONE;
        boolean globalAppearance = target == null
                && SettingsCatalog.APPEARANCE_CATEGORY.equals(activeCategoryId);
        if (!zoneScope && !globalAppearance) return;
        Component label = Component.translatable("waypointer.screen.appearance.editing",
                zoneScope ? target.name()
                        : Component.translatable("waypointer.screen.appearance.everywhere"));
        int w = Math.max(GuiTokens.SelectButton.naturalWidth(font, label),
                ContextMenuOverlay.naturalWidth(font, scopeMenuItems()));
        w = Math.min(w, (layout.mainRight() - layout.mainLeft()) / 2);
        scopeSwitcher = new GuiTokens.SelectButton(layout.mainRight() - GAP - w, layout.top() + 4, w, BTN_H,
                label, this::toggleScopeMenu, contextMenu::isOpen);
        addRenderableWidget(scopeSwitcher);
    }

    private List<ContextMenuOverlay.Item> scopeMenuItems() {
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        boolean zoneScope = target != null;
        ContextMenuOverlay.Item everywhere = ContextMenuOverlay.Item.of(
                Component.translatable("waypointer.screen.appearance.everywhere"),
                zoneScope ? this::onClose : contextMenu::close);
        items.add(zoneScope ? everywhere : everywhere.withIcon(Icons.Icon.CHECK));
        var manager = services.manager();
        List<String> routeZones = manager.allGroups().stream()
                .filter(group -> !group.temp() && !group.runtimeOnly())
                .map(WaypointGroup::zoneId).distinct().toList();
        for (String key : AppearanceTarget.switcherZoneKeys(manager == null ? null : manager.currentZone(),
                routeZones, globalConfig.zoneStyles().keySet())) {
            boolean current = zoneScope && key.equals(target.scope().key());
            int count = WaypointStyles.setCount(globalConfig.zoneStyle(key));
            String hint = count > 0
                    ? Component.translatable("waypointer.screen.appearance.set_count", count).getString() : null;
            ContextMenuOverlay.Item item = ContextMenuOverlay.Item.of(AppearanceTarget.zoneLabel(key), hint, () -> {
                contextMenu.close();
                if (current) return;
                Screen back = zoneScope ? parent : this;
                MinecraftCompat.setScreen(minecraft, forAppearance(back, services,
                        AppearanceTarget.zone(globalConfig, key)));
            });
            items.add(current ? item.withIcon(Icons.Icon.CHECK) : item);
        }
        return items;
    }

    private void toggleScopeMenu(Button anchor) {
        if (contextMenu.isOpen()) {
            contextMenu.close();
            return;
        }
        contextMenu.openUnder(font, scopeMenuItems(), anchor.getX(), anchor.getY() + anchor.getHeight() + GAP_TIGHT,
                anchor.getWidth(), layout.mainLeft(), layout.top(), layout.mainRight(), height - FooterLayout.HEIGHT);
    }

    @Override
    protected void setInitialFocus() {
        if (search.restoreFocus()) return;
        if (refocusSidebarAfterRebuild && sidebarNavigation != null) {
            refocusSidebarAfterRebuild = false;
            setInitialFocus(sidebarNavigation);
            return;
        }
        super.setInitialFocus();
    }

    private GuiTokens.ButtonSpec doneSpec() {
        return new GuiTokens.ButtonSpec(
                Component.translatable("gui.done").getString(), -1, this::onClose,
                null);
    }

    @Override
    public void tick() {
        super.tick();
        if (updatePage.pollDue() && pollUpdate()) onUpdateChanged();
        if (refreshPending) refreshBody();
        if (rebuildPending) rebuildWidgets();
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public boolean isPauseScreen() {
        return target == null && super.isPauseScreen();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if ((previewsHere() || peeking) && minecraft.level != null) return;
        if (Surfaces.seeThroughBackground(g, width, height)) return;
        super.extractBackground(g, mouseX, mouseY, partial);
    }

    private Layout layoutFor(List<GuiTokens.ButtonSpec> footerActions) {
        int footerSpace = GuiTokens.footerHeight(width, footerActions, doneSpec(), font);
        int top = PAD_OUTER + font.lineHeight + GAP;
        int bottom = height - footerSpace - GAP_SECTION;
        int sidebarLeft = PAD_OUTER;
        int sidebarRight = sidebarLeft + sidebarWidth(width);
        int mainLeft = sidebarRight + GAP;
        int mainRight = width - PAD_OUTER;
        int rowsTop = top + 4 + BTN_H + GAP;
        return new Layout(top, bottom, sidebarLeft, sidebarRight, mainLeft, mainRight, rowsTop);
    }

    record Layout(int top, int bottom, int sidebarLeft, int sidebarRight,
                          int mainLeft, int mainRight, int rowsTop) {
        boolean rail() {
            return sidebarRight - sidebarLeft < SIDEBAR_W;
        }
    }

    static int sidebarWidth(int screenWidth) {
        int mainWithFull = screenWidth - PAD_OUTER * 2 - SIDEBAR_W - GAP;
        return mainWithFull >= MIN_MAIN_WITH_FULL_SIDEBAR ? SIDEBAR_W : RAIL_W;
    }

    /** What the rows scroll over: their height plus a little room below the last one. */
    static int scrollContentHeight(int contentHeight) {
        return Math.max(0, contentHeight) + SCROLL_BOTTOM_SLACK;
    }

    static boolean inContentDeadStrip(double mx, double my, int mainLeft, int mainRight,
                                      int top, int rowsTop, int bottom, int footerTop) {
        if (mx < mainLeft || mx > mainRight) return false;
        if (my >= top && my < rowsTop) return true;
        return my > bottom && my < footerTop;
    }

    /** Where the footer's topmost button row starts; a wrapped footer starts higher. */
    static int footerTop(int contentBottom) {
        return contentBottom + GAP_SECTION;
    }

    /** Whether a row control at this height is cut off by the row viewport, so it must not take input. */
    static boolean rowControlsClippedAt(double my, int rowsTop, int bottom) {
        return my < rowsTop || my >= bottom;
    }

    /** Row controls are drawn clipped to the row viewport, so they are only hit inside it. */
    @Override
    public Optional<GuiEventListener> getChildAt(double mx, double my) {
        boolean clipped = layout != null && rowControlsClippedAt(my, layout.rowsTop(), layout.bottom());
        for (GuiEventListener child : children()) {
            if (clipped && rowControls.contains(child)) continue;
            if (child.isMouseOver(mx, my)) return Optional.of(child);
        }
        return Optional.empty();
    }

    private void buildRows(Layout layout) {
        search.clearCounts();
        headerInfo = Component.empty();
        if (RECENT_ID.equals(activeCategoryId) && RecentSettings.isEmpty()
                || CHANGED_ID.equals(activeCategoryId) && (target == null || target.scope().count() == 0)
                || UPDATE_ID.equals(activeCategoryId) && !updatePageAvailable()) {
            activeCategoryId = categories.getFirst().id();
        }

        if (search.active()) {
            List<SettingsSearch.Match> matches = search.results(categories);
            rows.buildSearch(matches, categories, layout);
            headerInfo = SettingsSearchBar.matchCount(matches.size());
        } else if (RECENT_ID.equals(activeCategoryId)) {
            rows.buildRecent(categories, layout);
        } else if (CHANGED_ID.equals(activeCategoryId)) {
            rows.buildChanged(categories, layout);
        } else if (UPDATE_ID.equals(activeCategoryId)) {
            buildUpdatePage(layout);
        } else {
            rows.buildCategory(categoryById(activeCategoryId), layout);
        }

        scroll.setBounds(layout.bottom() - layout.rowsTop(), scrollContentHeight(rows.contentHeight()));
        consumePendingScroll(layout);
    }

    record Section(String id, SettingsCatalog.Group heading, List<SettingsCatalog.Group> groups) {}

    static List<Section> sections(SettingsCatalog.Category category) {
        List<Section> sections = new ArrayList<>();
        for (SettingsCatalog.Group group : category.groups()) {
            if (group.id() != null || sections.isEmpty()) {
                sections.add(new Section(group.id() == null ? "general" : group.id(),
                        group, new ArrayList<>()));
            }
            sections.getLast().groups().add(group);
        }
        return sections;
    }

    static String sectionForSetting(SettingsCatalog.Category category, String settingId) {
        for (Section section : sections(category)) {
            for (SettingsCatalog.Group group : section.groups()) {
                if (group.settings().stream().anyMatch(setting -> setting.id().equals(settingId))) {
                    return section.id();
                }
            }
        }
        return null;
    }

    private void consumePendingScroll(Layout layout) {
        if (pendingScrollToSettingId == null) return;
        SettingsRows.Row target = rows.bySettingId(pendingScrollToSettingId);
        if (target == null) {
            target = rows.bySettingId(parentIdOf(pendingScrollToSettingId));
        }
        if (target != null) {
            int viewportH = layout.bottom() - layout.rowsTop();
            scroll.setOffset(target.y - Math.max(0, (viewportH - target.height) / 3));
        }
        pendingScrollToSettingId = null;
    }

    private String parentIdOf(String settingId) {
        for (SettingsCatalog.Category category : categories) {
            for (SettingsCatalog.Group group : category.groups()) {
                for (Setting setting : group.settings()) {
                    if (!setting.id().equals(settingId)) continue;
                    if (group.parentSettingId() != null
                            && !group.parentSettingId().equals(settingId)) {
                        return group.parentSettingId();
                    }
                    return category.masterSettingId();
                }
            }
        }
        return null;
    }

    private SettingsCatalog.Category categoryOf(String settingId) {
        return SettingsRows.categoryOf(categories, settingId);
    }

    private SettingsCatalog.Category categoryById(String id) {
        return SettingsRows.categoryById(categories, id);
    }

    private static Set<String> computeStructuralIds() {
        Set<String> out = new HashSet<>();
        for (SettingsCatalog.Category category : SettingsCatalog.categories()) {
            if (category.masterSettingId() != null) out.add(category.masterSettingId());
            for (SettingsCatalog.Group group : category.groups()) {
                if (group.parentSettingId() != null) out.add(group.parentSettingId());
            }
        }
        for (Setting setting : SettingsCatalog.allSettings()) {
            if (setting.affectsOther()) out.add(setting.id());
        }
        return out;
    }

    private static int childGuideHeight(int rowHeight, boolean lastChild) {
        return lastChild ? 13 : rowHeight;
    }

    private void inherit(Setting setting) {
        target.scope().inherit(setting.id());
        afterScopedWrite();
        refreshPending = true;
    }

    private void afterScopedWrite() {
        WaypointStyles.applyTo(config, WaypointStyles.capture(target.scope().effective()));
        target.afterWrite().run();
        sidebar.invalidate();
    }

    private void applySetting(Setting setting, Object value) {
        sidebar.invalidate();
        if (target != null) {
            setting.set(config, dungeonConfig, value);
            target.scope().capture(config, setting.id());
            target.afterWrite().run();
            if (STRUCTURAL_IDS.contains(setting.id())
                    || CHANGED_ID.equals(activeCategoryId) && !target.scope().isSetHere(setting.id())) {
                refreshPending = true;
            }
            return;
        }
        String before = setting.formatValue(setting.get(config, dungeonConfig));
        setting.set(config, dungeonConfig, value);
        String after = setting.formatValue(setting.get(config, dungeonConfig));
        ConfigChangeHistory.recordSetting(setting.id(), before, after);
        RecentSettings.record(setting.id());
        if (STRUCTURAL_IDS.contains(setting.id())) {
            refreshPending = true;
        }
    }

    private void afterBulkConfigChange() {
        CrystalHollowsProjection.refreshStyles(services.manager(), config);
        RecentSettings.clear();
        search.reset();
        refreshPending = true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (peeking) {
            super.extractRenderState(g, mouseX, mouseY, partial);
            return;
        }
        rows.refreshStates(layout, scroll.offset());

        boolean menuOpen = contextMenu.isOpen();
        int widgetMouseX = menuOpen ? -1 : mouseX;
        int widgetMouseY = menuOpen ? -1 : mouseY;
        boolean preview = previewsHere();
        g.fill(0, 0, width, height, Surfaces.translucent(preview ? SCOPED_BACKDROP : SURFACE));
        if (preview) {
            g.fill(0, 0, width, layout.top(), Surfaces.translucent(SCOPED_PANEL));
            g.fill(0, layout.bottom(), width, height, Surfaces.translucent(SCOPED_PANEL));
        }
        int titleW;
        if (target == null) {
            var title = font.substrByWidth(getTitle(), Math.max(0, width / 2 - PAD_OUTER));
            titleW = font.width(title);
            g.text(font, Language.getInstance().getVisualOrder(title), PAD_OUTER, PAD_OUTER, TEXT, false);
        } else {
            titleW = drawScopedTitle(g, Math.max(0, width / 2 - PAD_OUTER));
        }
        Component status = lookStatus();
        Component hint = status != null ? status : target == null ? Component.empty() : breadcrumb();
        var hintText = font.substrByWidth(hint, Math.max(0, width - PAD_OUTER * 2 - titleW - GAP_SECTION));
        g.text(font, Language.getInstance().getVisualOrder(hintText),
                width - PAD_OUTER - font.width(hintText), PAD_OUTER, status != null ? TEXT : TEXT_DIM, false);

        railTooltip = sidebar.render(g, font, layout, widgetMouseX, widgetMouseY, activeCategoryId, search.active(),
                search.categoryCounts());

        g.fill(layout.mainLeft(), layout.top(), layout.mainRight(), layout.bottom(),
                Surfaces.translucent(preview ? SCOPED_PANEL : SURFACE_SUBTLE));
        Component headerTooltip = renderHeaderStrip(g, layout, widgetMouseX, widgetMouseY);
        if (resetLookButton != null) resetLookButton.active = resetLookAvailable();
        if (resetEverywhereButton != null) refreshResetEverywhere();

        super.extractRenderState(g, widgetMouseX, widgetMouseY, partial);

        g.enableScissor(layout.mainLeft(), layout.rowsTop(), layout.mainRight(), layout.bottom());
        for (SettingsRows.Row row : rows.all()) {
            int rowTop = layout.rowsTop() + row.y - scroll.offset();
            if (rowTop + row.height <= layout.rowsTop() || rowTop >= layout.bottom()) continue;
            renderRow(g, row, rowTop, layout, widgetMouseX, widgetMouseY, partial);
        }
        if (updatePage.built() && !search.active()) {
            updatePage.render(g, layout.mainLeft() + GAP_SECTION, layout.rowsTop(), layout.bottom(), scroll.offset());
        }
        g.disableScissor();

        scroll.drawBar(g, layout.mainRight() - 2, layout.rowsTop(), layout.bottom() - layout.rowsTop(),
                !menuOpen && scroll.overBar(mouseX, mouseY));
        if (menuOpen) {
            contextMenu.render(g, font, mouseX, mouseY);
        } else if (railTooltip != null) {
            g.setTooltipForNextFrame(font, railTooltip, mouseX, mouseY);
        } else if (headerTooltip != null) {
            g.setTooltipForNextFrame(font, font.split(headerTooltip, Math.max(120, width / 3)), mouseX, mouseY);
        }
    }

    private int drawScopedTitle(GuiGraphicsExtractor g, int maxWidth) {
        Component heading = Component.translatable("waypointer.settings.category.appearance");
        g.text(font, heading, PAD_OUTER, PAD_OUTER, TEXT, false);
        int x = PAD_OUTER + font.width(heading) + GAP;
        int color = 0xFF000000 | (target.color() == AppearanceTarget.NO_COLOR
                ? ACCENT & 0xFFFFFF : AppearanceTarget.readable(target.color()));
        Icons.Icon icon = switch (target.scope().level()) {
            case ZONE -> Icons.Icon.GLOBE;
            case WAYPOINT -> Icons.Icon.MARKER;
            default -> Icons.Icon.ROUTE;
        };
        int textX = x + 4 + Icons.SIZE;
        Component room = target.roomName();
        String label = room == null ? target.name().getString()
                : room.getString() + " \u00b7 " + target.name().getString();
        String plain = ChatFormatting.stripFormatting(label);
        String name = TextFit.ellipsize(font, plain == null ? "" : plain,
                Math.max(20, PAD_OUTER + maxWidth - textX - 6));
        int right = textX + font.width(name) + 5;
        int top = PAD_OUTER - 4, bottom = PAD_OUTER + 12;
        g.fill(x, top, right, bottom, (color & 0xFFFFFF) | 0x2E000000);
        g.fill(x, top, right, top + 1, (color & 0xFFFFFF) | 0xA0000000);
        g.fill(x, bottom - 1, right, bottom, (color & 0xFFFFFF) | 0xA0000000);
        g.fill(x, top + 1, x + 1, bottom - 1, (color & 0xFFFFFF) | 0xA0000000);
        g.fill(right - 1, top + 1, right, bottom - 1, (color & 0xFFFFFF) | 0xA0000000);
        Icons.draw(g, icon, x + 2, top, color);
        g.text(font, name, textX, PAD_OUTER, color, false);
        return right - PAD_OUTER;
    }

    private Component breadcrumb() {
        MutableComponent out = Component.empty();
        List<Component> crumbs = target.breadcrumb();
        for (int i = 0; i < crumbs.size(); i++) {
            if (i > 0) out.append(" \u203a ");
            out.append(crumbs.get(i));
        }
        return out;
    }

    private Component renderHeaderStrip(GuiGraphicsExtractor g, Layout layout, int mouseX, int mouseY) {
        Component info = headerInfo;
        int infoRight = (scopeSwitcher == null ? layout.mainRight() : scopeSwitcher.getX()) - GAP;
        Button clear = search.clearButton();
        int infoLeft = clear == null ? layout.mainLeft() + GAP : clear.getX() + clear.getWidth() + GAP;
        String infoText = TextFit.ellipsize(font, info.getString(), Math.max(0, infoRight - infoLeft));
        int infoX = infoRight - font.width(infoText);
        g.text(font, infoText, infoX, layout.top() + 10, target != null ? TEXT : TEXT_DIM, false);
        boolean clipped = !infoText.equals(info.getString());
        Component tooltip = clipped && mouseX >= infoX && mouseX <= infoRight
                && mouseY >= layout.top() + 6 && mouseY <= layout.top() + 20 ? info : null;

        if (rows.isEmpty() && search.active()) {
            int textX = layout.mainLeft() + GAP;
            g.text(font, Component.translatable("waypointer.screen.settings.empty"),
                    textX, layout.rowsTop() + 8, TEXT, false);
        }
        return tooltip;
    }

    private void addSidebarNavigation(Layout layout) {
        int rowsTop = SettingsSidebar.rowsTop(layout.top());
        int rowsBottom = layout.bottom() - GAP_TIGHT;
        if (rowsBottom <= rowsTop) return;
        int viewport = rowsBottom - rowsTop;
        sidebarNavigation = new ListNavigationWidget(
                layout.sidebarLeft(), rowsTop, layout.sidebarRight() - layout.sidebarLeft(), viewport,
                new ListNavigationWidget.Metrics(0, ROW_H, ROW_H), new ListNavigationWidget.Rows() {
                    @Override
                    public int count() {
                        return sidebar.entries().size();
                    }

                    @Override
                    public int initialIndex() {
                        return activeSidebarIndex();
                    }

                    @Override
                    public Component narration(int index) {
                        List<SettingsSidebar.Entry> entries = sidebar.entries();
                        return index >= 0 && index < entries.size()
                                ? Component.literal(entries.get(index).label())
                                : Component.empty();
                    }

                    @Override
                    public void activate(int index) {
                        selectSidebarEntry(index);
                    }

                    @Override
                    public int scrollOffset() {
                        return sidebar.scroll().offset();
                    }

                    @Override
                    public void reveal(int index) {
                        sidebar.reveal(index, viewport);
                    }
                });
        addRenderableWidget(sidebarNavigation);
    }

    private int activeSidebarIndex() {
        List<SettingsSidebar.Entry> entries = sidebar.entries();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(activeCategoryId)) return i;
        }
        return 0;
    }

    private void selectSidebarEntry(int index) {
        List<SettingsSidebar.Entry> entries = sidebar.entries();
        if (index < 0 || index >= entries.size()) return;
        String categoryId = entries.get(index).id();
        refocusSidebarAfterRebuild = !categoryId.equals(activeCategoryId) || search.active();
        selectCategory(categoryId);
    }

    private boolean updatePageAvailable() {
        return updatePage != null && updatePage.available();
    }

    /** Re-reads the updater's state; returns whether the page changed. */
    private boolean pollUpdate() {
        boolean wasAvailable = updatePageAvailable();
        boolean changed = updatePage.poll(target == null);
        if (wasAvailable != updatePageAvailable()) sidebar.invalidate();
        return changed;
    }

    private void onUpdateChanged() {
        boolean onUpdatePage = UPDATE_ID.equals(activeCategoryId) && !search.active();
        if (!onUpdatePage) return;
        if (updatePage.needsRebuild()) {
            refreshPending = true;
        } else {
            updatePage.refreshButtons();
        }
    }

    private void startInstall() {
        updatePage.startInstall();
        if (pollUpdate()) onUpdateChanged();
    }

    private void cancelInstall() {
        updatePage.cancelInstall();
        if (pollUpdate()) onUpdateChanged();
    }

    private void buildUpdatePage(Layout layout) {
        int x = layout.mainLeft() + GAP_SECTION;
        rows.setContentHeight(updatePage.build(x, layout.mainRight() - GAP_SECTION, layout.rowsTop(),
                MIN_CONTROL_W, BUTTON_TEXT_PADDING, this::startInstall, this::cancelInstall, this::addBodyWidget));
    }

    private void renderRow(GuiGraphicsExtractor g, SettingsRows.Row row, int rowTop, Layout layout,
                           int mouseX, int mouseY, float partial) {
        int labelX = layout.mainLeft() + GAP + (row.child ? CHILD_INDENT : 0);

        if (row.status != null) {
            Component status = row.status.get();
            int maxW = layout.mainRight() - CONTROL_RIGHT_INSET - labelX;
            if (font.width(status) <= maxW) {
                g.text(font, status, labelX, rowTop + 5, TEXT_DIM, false);
            } else {
                g.text(font, TextFit.ellipsize(font, status.getString(), maxW),
                        labelX, rowTop + 5, TEXT_DIM, false);
            }
            return;
        }

        if (row.caption != null) {
            g.text(font, Component.literal(row.caption).withStyle(ChatFormatting.BOLD),
                    labelX, rowTop + 5, TEXT_MUTED, false);
            return;
        }

        Setting setting = row.setting;
        if (setting == null) {
            for (SettingsRows.WidgetSlot slot : row.widgets) slot.widget().extractRenderState(g, mouseX, mouseY, partial);
            return;
        }
        boolean enabled = setting.isEnabled(config, dungeonConfig);

        if (isHighlighted(setting)) {
            g.fill(layout.mainLeft() + 1, rowTop, layout.mainRight() - 8,
                    rowTop + row.height, SELECTED);
            g.fill(layout.mainLeft() + 1, rowTop, layout.mainLeft() + 3,
                    rowTop + row.height, ACCENT);
        }

        if (target != null && target.scope().isSetHere(setting.id())) {
            g.fill(layout.mainLeft() + 1, rowTop + 3, layout.mainLeft() + 3,
                    rowTop + row.height - 3, ACCENT);
        }

        boolean jumpHovered = row.jumpTargetId != null
                && mouseX >= labelX && mouseX < SettingsRows.labelLimit(row, layout)
                && mouseY >= rowTop && mouseY < rowTop + row.height
                && mouseY >= layout.rowsTop() && mouseY < layout.bottom();
        if (jumpHovered) g.requestCursor(CursorTypes.POINTING_HAND);

        if (row.chip != null) {
            g.text(font, row.chip, labelX, rowTop + 8, TEXT_MUTED, false);
            labelX += font.width(row.chip) + 6;
        }

        if (row.header) {
            GuiTokens.drawDirectionGlyph(g,
                    row.expanded ? GuiTokens.Direction.DOWN : GuiTokens.Direction.RIGHT,
                    labelX + 4, rowTop + 12, TEXT_DIM);
            labelX += 14;
        }

        if (row.child) {
            int guideX = layout.mainLeft() + GAP + 14;
            g.fill(guideX, rowTop, guideX + 1,
                    rowTop + childGuideHeight(row.height, row.lastChild), BORDER);
            g.fill(guideX, rowTop + 12, labelX - 6, rowTop + 13, BORDER);
        }

        int labelMaxW = SettingsRows.labelLimit(row, layout) - labelX;
        Component tag = sourceTag(row);
        if (tag != null) {
            String tagText = TextFit.ellipsize(font, tag.getString(), Math.max(0, labelMaxW / 2));
            int tagX = SettingsRows.labelLimit(row, layout) - font.width(tagText);
            g.text(font, tagText, tagX, rowTop + 8, TEXT_MUTED, false);
            labelMaxW = tagX - GAP_TIGHT - labelX;
        }
        Component label = row.header
                ? SettingsText.label(setting).copy().withStyle(ChatFormatting.BOLD)
                : SettingsText.label(setting);
        var clipped = font.substrByWidth(label, Math.max(12, labelMaxW));
        int labelColor = row.header ? TEXT : !enabled ? TEXT_MUTED : row.child ? TEXT_DIM : TEXT;
        g.text(font, Language.getInstance().getVisualOrder(clipped),
                labelX, setting.kind() == Setting.Kind.ACTION && !row.widgets.isEmpty()
                        ? opticalTextY(row.widgets.getFirst().widget().getY(), row.widgets.getFirst().widget().getHeight())
                        : rowTop + 8, labelColor, false);

        for (SettingsRows.WidgetSlot slot : row.widgets) {
            slot.widget().extractRenderState(g, mouseX, mouseY, partial);
        }
        if (row.dot != null) {
            row.dot.widget().extractRenderState(g, mouseX, mouseY, partial);
        }
    }

    private Component sourceTag(SettingsRows.Row row) {
        if (row.chip != null) return null;
        String id = row.setting.id();
        if (target == null) return zoneOverrideTags.get(id);
        if (target.scope().isSetHere(id)) return null;
        AppearanceScope.Layer source = target.scope().source(id);
        return source == null ? null : target.sourceLabel(source);
    }

    private boolean isHighlighted(Setting setting) {
        return setting != null
                && setting.id().equals(highlightSettingId)
                && System.currentTimeMillis() < highlightUntilMillis;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (peeking) return super.mouseClicked(event, doubleClick);
        double mx = event.x();
        double my = event.y();
        if (contextMenu.isOpen() && contextMenu.mouseClicked(mx, my)) return true;

        EditBox searchBox = search.box();
        if (searchBox != null && searchBox.isMouseOver(mx, my)) {
            setFocused(searchBox);
            searchBox.setFocused(true);
            return searchBox.mouseClicked(event, doubleClick);
        }
        Button searchClear = search.clearButton();
        if (searchClear != null && searchClear.isMouseOver(mx, my)) {
            return searchClear.mouseClicked(event, doubleClick);
        }
        if (scopeSwitcher != null && scopeSwitcher.isMouseOver(mx, my)) {
            return scopeSwitcher.mouseClicked(event, doubleClick);
        }

        if (inContentDeadStrip(mx, my, layout.mainLeft(), layout.mainRight(),
                layout.top(), layout.rowsTop(), layout.bottom(), footerTop(layout.bottom()))) {
            return true;
        }
        if (event.button() == MOUSE_BUTTON_LEFT && scroll.pressBar(mx, my)) return true;

        if (super.mouseClicked(event, doubleClick)) return true;

        if (mx >= layout.sidebarLeft() && mx <= layout.sidebarRight()
                && my >= layout.top() && my <= layout.bottom()) {
            int rowsTop = SettingsSidebar.rowsTop(layout.top());
            int rowsBottom = layout.bottom() - GAP_TIGHT;
            if (my >= rowsTop && my < rowsBottom) {
                List<SettingsSidebar.Entry> entries = sidebar.entries();
                int index = (int) ((my - rowsTop + sidebar.scroll().offset()) / ROW_H);
                if (index >= 0 && index < entries.size()) {
                    if (sidebarNavigation != null) {
                        sidebarNavigation.setCursor(index);
                        sidebarNavigation.playDownSound(minecraft.getSoundManager());
                    }
                    selectCategory(entries.get(index).id());
                }
            }
            return true;
        }

        if (mx >= layout.mainLeft() && mx <= layout.mainRight()
                && my >= layout.rowsTop() && my <= layout.bottom()) {
            SettingsRows.Row row = rows.at(my, layout, scroll.offset());
            if (row != null && row.jumpTargetId != null && mx < SettingsRows.labelLimit(row, layout)) {
                jumpToSetting(row.jumpTargetId);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (scroll.dragBar(event.y())) return true;
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (scroll.releaseBar()) return true;
        return super.mouseReleased(event);
    }

    private void jumpToSetting(String settingId) {
        SettingsCatalog.Category home = categoryOf(settingId);
        if (home == null) return;
        activeCategoryId = home.id();
        if (target == null) lastCategoryId = home.id();
        search.forget();
        pendingScrollToSettingId = settingId;
        highlightSettingId = settingId;
        highlightUntilMillis = System.currentTimeMillis() + HIGHLIGHT_MS;
        rebuildWidgets();
    }

    private void selectCategory(String categoryId) {
        if (categoryId.equals(activeCategoryId) && !search.active()) return;
        activeCategoryId = categoryId;
        if (target == null && !RECENT_ID.equals(categoryId)) lastCategoryId = categoryId;
        search.forget();
        scroll.reset();
        rebuildWidgets();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (peeking) return super.keyPressed(event);
        if (contextMenu.keyPressed(event.key())) return true;
        EditBox searchBox = search.box();
        if (event.key() == KEY_F && event.hasControlDown() && searchBox != null) {
            setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }
        if (super.keyPressed(event)) return true;

        int viewportH = layout.bottom() - layout.rowsTop();
        int page = Math.max(SETTING_ROW_PITCH, viewportH - SETTING_ROW_PITCH);
        switch (event.key()) {
            case KEY_PAGE_UP -> {
                scroll.setOffset(scroll.offset() - page);
                return true;
            }
            case KEY_PAGE_DOWN -> {
                scroll.setOffset(scroll.offset() + page);
                return true;
            }
            case KEY_HOME -> {
                scroll.setOffset(0);
                return true;
            }
            case KEY_END -> {
                scroll.setOffset(scroll.maxOffset());
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /** What the rows and the search box may do to this screen. */
    private final class Host implements SettingsScreenHost {
        @Override
        public Font font() {
            return font;
        }

        @Override
        public Screen screen() {
            return SettingsScreen.this;
        }

        @Override
        public void open(Screen screen) {
            MinecraftCompat.setScreen(minecraft, screen);
        }

        @Override
        public void addRowWidget(AbstractWidget widget) {
            addWidget(widget);
            bodyWidgets.add(widget);
            rowControls.add(widget);
        }

        @Override
        public void addFixedWidget(AbstractWidget widget) {
            addRenderableWidget(widget);
        }

        @Override
        public void focusInitially(AbstractWidget widget) {
            setInitialFocus(widget);
        }

        @Override
        public void applySetting(Setting setting, Object value) {
            SettingsScreen.this.applySetting(setting, value);
        }

        @Override
        public void inherit(Setting setting) {
            SettingsScreen.this.inherit(setting);
        }

        @Override
        public void requestRefresh() {
            refreshPending = true;
        }

        @Override
        public void searchChanged() {
            scroll.reset();
            refreshBody();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horiz, double vert) {
        if (peeking) return false;
        if (contextMenu.mouseScrolled(vert)) return true;
        if (mouseX >= layout.sidebarLeft() && mouseX <= layout.sidebarRight()
                && mouseY >= layout.top() && mouseY <= layout.bottom()) {
            int rowsTop = SettingsSidebar.rowsTop(layout.top());
            sidebar.scroll().setBounds(layout.bottom() - GAP_TIGHT - rowsTop, sidebar.entries().size() * ROW_H);
            sidebar.scroll().scroll(vert, ROW_H);
            return true;
        }
        if (mouseX >= layout.mainLeft() && mouseX <= layout.mainRight()
                && mouseY >= layout.top() && mouseY <= layout.bottom()) {
            scroll.scroll(vert, SETTING_ROW_PITCH);
            return true;
        }
        return false;
    }

}
