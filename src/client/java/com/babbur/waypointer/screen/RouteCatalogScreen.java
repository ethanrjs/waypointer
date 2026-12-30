package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.crystal.CrystalHollowsTracker;
import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.catalog.InstallTokenStore;
import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;
import com.babbur.waypointer.api.ImportSummary;
import com.babbur.waypointer.catalog.CatalogPage;
import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.CatalogInstallState;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRouteInstaller;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.CatalogRouteTooNewException;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.catalog.CatalogWorker;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.MinecraftAccountLinker;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import com.babbur.waypointer.catalog.CatalogErrors;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Tooltips;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.nio.file.LinkOption;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;
import static com.babbur.waypointer.compat.InputCompat.KEY_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_ESCAPE;
import static com.babbur.waypointer.compat.InputCompat.KEY_F;
import static com.babbur.waypointer.compat.InputCompat.KEY_F5;
import static com.babbur.waypointer.compat.InputCompat.KEY_HOME;
import static com.babbur.waypointer.compat.InputCompat.KEY_END;
import static com.babbur.waypointer.compat.InputCompat.KEY_PAGE_UP;
import static com.babbur.waypointer.compat.InputCompat.KEY_PAGE_DOWN;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_UP;

public final class RouteCatalogScreen extends Screen {
    private static final int PANEL_MARGIN = 12;
    private static final int DETAIL_LINE_H = Theme.LINE_H_LOOSE;
    private static final int ROW_H = CatalogRouteRowButton.HEIGHT;
    private static final int DETAIL_ICON = 36;
    private static final int ROW_PITCH = ROW_H;
    private static final int WIDE_BREAKPOINT = 420;
    private static final int LOAD_MORE_W = 108;
    private static final int BACK_W = 72;
    private static final int PRIMARY_W = 84;
    private static final int SCROLLBAR_W = 3;
    private static final int SCROLLBAR_INSET = 2;
    private static final int ICON_BTN_W = 24;
    private static final int SEARCH_DEBOUNCE_TICKS = 4;
    private static final int ZONE_ROW_H = Theme.ROW_H;
    private static final int ZONE_DROPDOWN_MIN_W = 150;
    private static final long MANUAL_REFRESH_COOLDOWN_NANOS = 10_000_000_000L;
    /** Tab order: toolbar first, then the list (recreated as results change), then the footer. */
    private static final int TAB_LIST = 1;
    private static final int TAB_FOOTER = 2;
    private static final int MIN_SEARCH_W = 110;
    private static final int COMFORTABLE_SEARCH_W = 180;

    private static final int STATUS_OK = Theme.SUCCESS;
    private static final int STATUS_ERROR = Theme.DANGER;


    private final Screen parent;
    private final RouteCatalogClient catalogClient;
    private final ClientServices services;
    private final ActiveGroupManager manager;
    private final CatalogBrowserModel browser = new CatalogBrowserModel();
    private final CatalogScreenRequestTracker requests = new CatalogScreenRequestTracker();

    private boolean listRequested;
    /** Set when another screen covered this one, so the next {@code init()} is a return, not a resize. */
    private boolean returning;
    private boolean listLoading;
    private boolean appending;
    private boolean restartAppendOnReentry;
    private boolean detailLoading;
    private boolean initializing;
    private boolean lastLoadFailed;
    private Component statusText = Component.empty();
    private int statusColor = TEXT_DIM;
    private int searchDebounceTicks;
    private boolean searchViewDirty;
    private boolean manualRefreshCooldownArmed;
    private long manualRefreshAllowedAtNanos;
    private int displayedRefreshCooldownSeconds = -1;
    private final CatalogSessionCache session;
    private final LinkedHashMap<String, CatalogPage> searchCache;
    private boolean searchFocusedBeforeDropdown;
    private boolean zoneDropdownOpen;
    private boolean onlyNotInstalled;
    private final ScrollState zoneDropdownScroll = new ScrollState();
    private List<String> zoneDropdownIds = List.of();
    private final ContextMenuOverlay sortMenu = new ContextMenuOverlay();
    private boolean showingDetail;
    private boolean wideLayout;

    private final LinkedHashMap<String, CatalogRoutePreview> previews;
    private final Set<String> previewFailures = new HashSet<>();
    private final Set<String> previewLoading = new HashSet<>();
    private final Map<String, CatalogInstallState> installStates = new HashMap<>();
    private final List<AbstractWidget> listWidgets = new ArrayList<>();
    private final ScrollState.Wheel listWheel = new ScrollState.Wheel();
    /** The list {@link #zoneColumn} was measured for; the model swaps the list when it changes. */
    private List<CatalogRouteSummary> zoneColumnRoutes;
    private int zoneColumn;
    /** Draws the list's scrollbar; the browser model owns the list's offset, in rows. */
    private final ScrollState listBar = new ScrollState();

    private EditBox searchBox;
    private Button zoneFilterButton;
    private Button sortButton;
    private Button refreshButton;
    private Button clearSearchButton;
    private Button loadMoreButton;
    private Button installButton;
    private Button copyCodeButton;
    /** Only for catalog administrators: opens Route settings on the selected route. */
    private Button manageButton;
    /** Set once the catalog confirms this publisher is an administrator. */
    private PublisherIdentity adminIdentity;
    private MinecraftAccountLinker adminLinker;
    private boolean adminChecked;
    private CatalogFilterChip hideInstalledChip;
    private CatalogFilterChip miningCultChip;
    private int headerTextWidth;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int contentRight;
    private int chipsY;
    private int listX;
    private int listY;
    private int listW;
    private int listH;
    private int detailX;
    private int detailY;
    private int detailW;
    private int detailH;
    private int statusX;
    private int statusY;
    private int statusMaxW;
    private int dropdownBottom;
    private final ScrollState descriptionScroll = new ScrollState();
    private CatalogDetailText detailText;

    public RouteCatalogScreen(Screen parent, RouteCatalogClient catalogClient, ClientServices services) {
        super(Component.translatable("waypointer.screen.route_catalog.title.community"));
        this.parent = parent;
        this.catalogClient = catalogClient;
        this.services = services;
        this.manager = Objects.requireNonNull(services.manager(), "manager");
        this.session = CatalogSessionCache.forApiRoot(catalogClient.apiRoot());
        this.searchCache = session.pages;
        this.previews = session.previews;
        browser.setHere(playerPlace(manager, services.crystalHollowsTracker()));
    }

    private static List<String> playerPlace(ActiveGroupManager manager, CrystalHollowsTracker tracker) {
        Zone current = manager.currentZone();
        String structure = null;
        if (current != null && "crystal_hollows".equals(current.id()) && tracker != null && tracker.active()
                && tracker.sidebarStructure() != null
                && CrystalHollowsStructureZones.supports(tracker.sidebarStructure())) {
            structure = CrystalHollowsStructureZones.zoneId(tracker.sidebarStructure());
        }
        return CatalogRecommendation.here(current, structure);
    }

    public static void open(Screen parent, ClientServices services) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new RouteCatalogScreen(parent, RouteCatalogClient.production(), services));
    }

    /**
     * Loads the unfiltered catalog list in the background (at most once a minute) so the
     * community browser opens on it at once. Called when the main Waypointer screen opens.
     */
    public static void warmUp() {
        RouteCatalogClient client = RouteCatalogClient.production();
        CatalogSessionCache.forApiRoot(client.apiRoot()).firstPage(
                cursor -> client.listRoutes(null, null, cursor), RouteCatalogScreen::runOnClient);
    }

    @Override
    protected void init() {
        requests.activate();
        checkAdminOnce();
        zoneColumnRoutes = null;
        initializing = true;
        // Routes may have been installed or deleted on another screen since the last visit.
        installStates.clear();
        listWidgets.clear();
        browser.filterInstalled(catalogClient.apiRoot(), manager, onlyNotInstalled);

        boolean compact = height < 300;
        int margin = compact ? GAP_TIGHT : PANEL_MARGIN;
        panelX = width > margin * 2 ? margin : 0;
        panelY = height > margin * 2 ? margin : 0;
        panelW = Math.max(1, width - panelX * 2);
        panelH = Math.max(1, height - panelY * 2);
        int panelPad = panelPad();
        int contentX = panelX + panelPad;
        int contentW = Math.max(40, panelW - panelPad * 2);
        contentRight = contentX + contentW;
        wideLayout = contentW >= WIDE_BREAKPOINT;
        if (wideLayout || selectedRoute() == null) showingDetail = false;

        int titleY = panelY + panelPad;
        Component refreshLabel = refreshButtonLabel(System.nanoTime());
        GuiTokens.StyledButton refresh = styledButton(
                contentRight - ICON_BTN_W, titleY, ICON_BTN_W, BTN_H, refreshLabel,
                button -> requestManualRefresh(),
                null,
                Icons.Icon.RESET);
        refresh.setIconOnly(true);
        refreshButton = refresh;
        refreshButton.active = refreshCooldownSeconds(System.nanoTime()) == 0 && !listLoading;
        addRenderableWidget(refreshButton);
        Component mineLabel = Component.translatable("waypointer.screen.route_publish.action.manage");
        int mineW = Math.min(contentW / 2, GuiTokens.iconButtonWidth(font, mineLabel, Icons.Icon.UPLOAD));
        addRenderableWidget(styledButton(contentRight - ICON_BTN_W - GAP_TIGHT - mineW, titleY, mineW, BTN_H,
                mineLabel, button -> PublishedRoutesScreen.open(this, services, catalogClient,
                        PublisherIdentityStore.defaultLocation(), CatalogPublicationRegistry.defaultLocation()),
                null,
                Icons.Icon.UPLOAD));
        headerTextWidth = Math.max(1, contentW - mineW - ICON_BTN_W - GAP * 2);

        int toolbarY = titleY + BTN_H + GAP;
        int zoneW = MathUtil.clamp(widestZoneOptionWidth() + 28, 96, 150);
        int sortW = widestSortLabelWidth() + 28;
        if (contentW - zoneW - sortW - GAP * 2 < COMFORTABLE_SEARCH_W) {
            zoneW = 96;
            sortW = Math.min(sortW, 96);
        }
        boolean stacked = contentW - zoneW - sortW - GAP * 2 < MIN_SEARCH_W;
        int searchW = stacked ? contentW : contentW - zoneW - sortW - GAP * 2;
        int clearW = BTN_H + 2;
        int inputW = Math.max(20, searchW - clearW - GAP_TIGHT);
        searchBox = new EditBox(font, contentX, toolbarY, inputW, BTN_H,
                Component.translatable("waypointer.screen.route_catalog.search"));
        searchBox.setMaxLength(80);
        Component searchHint = Component.translatable("waypointer.screen.route_catalog.search.hint");
        searchBox.setHint(font.width(searchHint) + 8 <= inputW ? searchHint
                : Component.translatable("waypointer.screen.route_catalog.search"));
        searchBox.setValue(browser.query());
        searchBox.setResponder(this::handleSearchEdit);
        addRenderableWidget(searchBox);
        GuiTokens.StyledButton clearSearch = styledButton(
                contentX + inputW + GAP_TIGHT, toolbarY, clearW, BTN_H,
                Component.translatable("waypointer.common.clear"),
                button -> {
                    searchBox.setValue("");
                    runPendingSearch();
                    focusSearchBox();
                }, null,
                Icons.Icon.CLOSE);
        clearSearch.setIconOnly(true);
        clearSearch.active = !browser.query().isEmpty();
        clearSearchButton = clearSearch;
        addRenderableWidget(clearSearch);

        int filtersY = stacked ? toolbarY + BTN_H + GAP_TIGHT : toolbarY;
        if (stacked) {
            sortW = Math.min(sortW, contentW / 2);
            zoneW = contentW - sortW - GAP;
        }
        int zoneX = stacked ? contentX : contentX + searchW + GAP;
        zoneFilterButton = new ZoneFilterButton(zoneX, filtersY, zoneW, BTN_H, zoneFilterLabel());
        zoneFilterButton.setTooltip(null);
        addRenderableWidget(zoneFilterButton);
        sortButton = new SortButton(zoneX + zoneW + GAP, filtersY, sortW, BTN_H, sortLabel());
        addRenderableWidget(sortButton);

        chipsY = filtersY + BTN_H + GAP_TIGHT + 1;
        hideInstalledChip = new CatalogFilterChip(contentX, chipsY,
                Component.translatable("waypointer.screen.route_catalog.filter.hide_installed"),
                onlyNotInstalled, ACCENT, null, () -> {
                    onlyNotInstalled = !onlyNotInstalled;
                    applyFilters();
                });
        hideInstalledChip.setTooltip(null);
        addRenderableWidget(hideInstalledChip);
        miningCultChip = null;
        syncMiningCultChip();

        int bodyY = chipsY + CatalogFilterChip.HEIGHT + GAP;
        int footerY = panelY + panelH - panelPad - BTN_H;
        dropdownBottom = footerY - GAP_TIGHT;
        int bodyH = Math.max(40, footerY - GAP - bodyY);
        if (wideLayout) {
            listX = contentX;
            listY = bodyY;
            listW = catalogListWidth(contentW);
            listH = bodyH;
            detailX = listX + listW + GAP;
            detailY = bodyY;
            detailW = contentRight - detailX;
            detailH = bodyH;
        } else if (showingDetail) {
            listX = contentX;
            listY = bodyY;
            listW = contentW;
            listH = 0;
            detailX = contentX;
            detailY = bodyY;
            detailW = contentW;
            detailH = bodyH;
        } else {
            listX = contentX;
            listY = bodyY;
            listW = contentW;
            listH = bodyH;
            detailX = contentX;
            detailY = bodyY;
            detailW = contentW;
            detailH = 0;
        }

        loadMoreButton = null;
        if (listH > 0) addRouteRows();
        listWheel.reset();

        Component copyLabel = Component.translatable("waypointer.screen.published_routes.action.copy_code");
        int copyW = GuiTokens.iconButtonWidth(font, copyLabel, Icons.Icon.SHARE);
        int installW = Math.max(PRIMARY_W, Math.max(
                GuiTokens.iconButtonWidth(font, installButtonLabel(), Icons.Icon.DOWNLOAD),
                GuiTokens.iconButtonWidth(font, Component.translatable(
                        "waypointer.screen.published_routes.action.open_routes"), Icons.Icon.DOWNLOAD)));
        Button backButton = addRenderableWidget(styledButton(contentX, footerY, BACK_W, BTN_H,
                Component.translatable("gui.back"), button -> onBack(), null, Icons.Icon.ARROW_LEFT));
        boolean actionsShown = wideLayout || showingDetail;
        copyCodeButton = styledButton(contentRight - installW - GAP - copyW, footerY,
                copyW, BTN_H, copyLabel, button -> copySelectedCode(),
                null, Icons.Icon.SHARE);
        installButton = styledButton(contentRight - installW, footerY, installW, BTN_H,
                installButtonLabel(), button -> installSelectedRoute(), null, Icons.Icon.DOWNLOAD);
        copyCodeButton.visible = actionsShown;
        installButton.visible = actionsShown;
        manageButton = null;
        if (adminIdentity != null) {
            Component manageLabel = Component.translatable("waypointer.screen.route_catalog.action.manage");
            int manageW = GuiTokens.iconButtonWidth(font, manageLabel, Icons.Icon.PENCIL);
            manageButton = styledButton(copyCodeButton.getX() - GAP - manageW, footerY, manageW, BTN_H,
                    manageLabel, button -> manageSelectedRoute(), null, Icons.Icon.PENCIL);
            manageButton.visible = actionsShown;
            manageButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                    Component.translatable("waypointer.screen.route_catalog.action.manage.tooltip")));
            addRenderableWidget(manageButton);
            manageButton.setTabOrderGroup(TAB_FOOTER);
        }
        addRenderableWidget(copyCodeButton);
        addRenderableWidget(installButton);
        backButton.setTabOrderGroup(TAB_FOOTER);
        copyCodeButton.setTabOrderGroup(TAB_FOOTER);
        installButton.setTabOrderGroup(TAB_FOOTER);
        statusX = contentX + BACK_W + GAP;
        statusY = GuiTokens.opticalTextY(footerY, BTN_H);
        statusMaxW = Math.max(0, (actionsShown ? (manageButton != null ? manageButton.getX() : copyCodeButton.getX())
                - GAP : contentRight) - statusX);
        refreshPrimaryButtons();

        initializing = false;
        if (!listRequested) {
            boolean restartAppend = restartAppendOnReentry
                    && browser.nextCursor() != null;
            restartAppendOnReentry = false;
            if (restartAppend) {
                requestPage(browser.nextCursor(), true);
            } else if (!showSessionPage()) {
                refreshCatalog();
            }
        } else if (returning && !listLoading && !appending) {
            if (!session.pagesFresh(System.nanoTime())) revalidatePage();
        }
        returning = false;
    }

    private int panelPad() {
        return height < 300 || panelW < 320 ? GAP : PAD_OUTER;
    }

    private void applyFilters() {
        browser.filterInstalled(catalogClient.apiRoot(), manager, onlyNotInstalled);
        requests.selectionChanged();
        descriptionScroll.reset();
        if (browser.selectedRoute() == null && !browser.routes().isEmpty()) {
            browser.select(browser.routes().getFirst());
        }
        updateListStatus();
        hideInstalledChip.setOn(onlyNotInstalled);
        refreshContent();
    }

    private void onBack() {
        if (showingDetail) {
            showingDetail = false;
            rebuildWidgets();
            return;
        }
        onClose();
    }

    static int catalogListWidth(int contentWidth) {
        return contentWidth < WIDE_BREAKPOINT ? contentWidth
                : Math.max(224, (contentWidth - GAP_SECTION) * 54 / 100);
    }

    static <V> LinkedHashMap<String, V> boundedPageCache(int limit) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > limit;
            }
        };
    }

    static String searchCacheKey(String zone, String query) {
        return (zone == null ? "" : zone) + '\n' + (query == null ? "" : query);
    }

    static String searchCacheKey(String zone, String query, String tag, CatalogBrowserModel.Sort sort) {
        String key = searchCacheKey(zone, query);
        boolean plain = tag == null && (sort == null || sort == CatalogBrowserModel.Sort.RECOMMENDED);
        return plain ? key : key + '\n' + (tag == null ? "" : tag) + '\n' + sort.id;
    }

    private void handleSearchEdit(String value) {
        if (initializing) return;
        applySearchEdit(browser, value, () -> {
            requests.invalidateForSearch();
            listLoading = false;
            appending = false;
            detailLoading = false;
            lastLoadFailed = false;
            searchDebounceTicks = SEARCH_DEBOUNCE_TICKS;
            statusText = Component.empty();
            statusColor = TEXT_DIM;
        }, () -> searchViewDirty = true);
    }

    static boolean applySearchEdit(
            CatalogBrowserModel browser, String value,
            Runnable updateState, Runnable scheduleRebuild) {
        if (!browser.editSearch(value)) return false;
        updateState.run();
        scheduleRebuild.run();
        return true;
    }

    private void focusSearchBox() {
        setFocused(searchBox);
    }

    /**
     * Shows new results without touching the toolbar: only the route rows are recreated, so the
     * search box keeps its text, caret and focus, and a focused row stays focused while on show.
     */
    private void refreshContent() {
        if (!requests.active()) return;
        GuiEventListener focused = getFocused();
        String focusedRouteId = focused instanceof CatalogRouteRowButton row ? row.route.id() : null;
        for (AbstractWidget widget : listWidgets) removeWidget(widget);
        listWidgets.clear();
        if (listH > 0) addRouteRows();
        else syncLoadMoreButton();
        syncMiningCultChip();
        clearSearchButton.active = !browser.query().isEmpty();
        zoneFilterButton.setMessage(zoneFilterLabel());
        sortButton.setMessage(sortLabel());
        detailText = null;
        refreshPrimaryButtons();
        if (focusedRouteId != null) {
            for (AbstractWidget widget : listWidgets) {
                if (widget instanceof CatalogRouteRowButton row && row.route.id().equals(focusedRouteId)) {
                    setFocused(row);
                    break;
                }
            }
        }
    }

    /** The Mining Cult filter chip shows once a loaded route carries the tag, or while it filters. */
    private void syncMiningCultChip() {
        boolean wanted = browser.anyLoadedRouteHas(CatalogRouteSummary.TAG_MINING_CULT)
                || browser.tagFilter() != null;
        if (wanted && miningCultChip == null) {
            miningCultChip = new CatalogFilterChip(hideInstalledChip.getX() + hideInstalledChip.getWidth() + GAP_TIGHT,
                    chipsY, Component.translatable("waypointer.screen.route_catalog.tag.mining_cult"),
                    false, CatalogRouteRowButton.MINING_CULT, Icons.Icon.BADGE_GEM, () -> {
                        boolean on = CatalogRouteSummary.TAG_MINING_CULT.equals(browser.tagFilter());
                        browser.setTagFilter(on ? null : CatalogRouteSummary.TAG_MINING_CULT);
                        refetchForServerFilters();
                    });
            miningCultChip.setTooltip(null);
            addRenderableWidget(miningCultChip);
        } else if (!wanted && miningCultChip != null) {
            removeWidget(miningCultChip);
            miningCultChip = null;
        }
        if (miningCultChip != null) {
            miningCultChip.setOn(CatalogRouteSummary.TAG_MINING_CULT.equals(browser.tagFilter()));
        }
    }

    /** Moves the selection highlight in place; rows are only recreated when the list changes. */
    private void syncRowSelection() {
        String selected = browser.selectedRouteId();
        List<CatalogRouteRowButton> rows = new ArrayList<>();
        for (AbstractWidget widget : listWidgets) {
            if (widget instanceof CatalogRouteRowButton row) rows.add(row);
        }
        for (int i = 0; i < rows.size(); i++) {
            boolean isSelected = rows.get(i).route.id().equals(selected);
            boolean nextSelected = i + 1 < rows.size() && rows.get(i + 1).route.id().equals(selected);
            rows.get(i).setSelection(isSelected, !isSelected && !nextSelected);
        }
    }

    private void addRouteRows() {
        List<CatalogRouteSummary> filtered = browser.routes();
        int visibleRows = visibleRowCount();
        browser.clampScroll(visibleRows);
        boolean scrollable = filtered.size() > visibleRows;
        int rowW = scrollable ? listW - SCROLLBAR_W - SCROLLBAR_INSET * 2 : listW;
        if (filtered != zoneColumnRoutes) {
            // Measuring every loaded route's zone is per list, not per wheel notch.
            zoneColumnRoutes = filtered;
            zoneColumn = CatalogRouteRowButton.zoneColumnWidth(font, filtered);
        }
        for (int row = 0; row < visibleRows; row++) {
            int index = browser.scrollOffset() + row;
            if (index >= filtered.size()) break;
            CatalogRouteSummary route = filtered.get(index);
            int y = listY + row * ROW_PITCH;
            boolean selected = route.id().equals(browser.selectedRouteId());
            boolean nextSelected = index + 1 < filtered.size()
                    && filtered.get(index + 1).id().equals(browser.selectedRouteId());
            CatalogRouteRowButton button = new CatalogRouteRowButton(
                    listX, y, rowW, ROW_H, route, selected, !selected && !nextSelected,
                    installState(route).action(), zoneColumn,
                    () -> openRoute(route));
            button.setTabOrderGroup(TAB_LIST);
            listWidgets.add(addRenderableWidget(button));
        }
        syncLoadMoreButton();
    }

    /**
     * Shows, relabels or hides Load more in place. It is not recreated, because the click that pressed
     * it focuses it after its handler has already refreshed the list.
     */
    private void syncLoadMoreButton() {
        boolean wanted = listH > 0 && (browser.nextCursor() != null || appending);
        if (!wanted) {
            if (loadMoreButton != null) removeWidget(loadMoreButton);
            loadMoreButton = null;
            return;
        }
        Component label = Component.translatable(appending
                ? "waypointer.screen.route_catalog.load_more.loading"
                : "waypointer.screen.route_catalog.load_more");
        if (loadMoreButton == null) {
            int buttonW = Math.min(LOAD_MORE_W, Math.max(60, listW - GAP * 2));
            loadMoreButton = styledButton(listX + (listW - buttonW) / 2, listY + listH - BTN_H - GAP_TIGHT,
                    buttonW, BTN_H, label, button -> loadMore(), null);
            loadMoreButton.setTabOrderGroup(TAB_LIST);
            addRenderableWidget(loadMoreButton);
        } else {
            loadMoreButton.setMessage(label);
        }
        loadMoreButton.active = !listLoading && !appending && browser.nextCursor() != null;
    }

    private void openRoute(CatalogRouteSummary route) {
        boolean opensDetail = !wideLayout && !showingDetail;
        if (!wideLayout) showingDetail = true;
        selectRoute(route);
        // The narrow layout swaps the list for the detail pane: that is a new layout, so rebuild.
        if (opensDetail) rebuildWidgets();
    }

    private void refreshCatalog() {
        searchDebounceTicks = 0;
        browser.submitPendingSearch();
        requestPage(null, false);
    }

    private void runPendingSearch() {
        searchDebounceTicks = 0;
        browser.submitPendingSearch();
        CatalogPage cached = cachedSearchPage(searchCache, browser.zoneFilter(),
                browser.normalizedQuery(), browser.tagFilter(), browser.sort());
        if (cached != null) {
            showCachedPage(cached);
            return;
        }
        requestPage(null, false);
    }

    static CatalogPage cachedSearchPage(Map<String, CatalogPage> cache, String zone, String query) {
        return cachedSearchPage(cache, zone, query, null, CatalogBrowserModel.Sort.RECOMMENDED);
    }

    static CatalogPage cachedSearchPage(Map<String, CatalogPage> cache, String zone, String query,
                                        String tag, CatalogBrowserModel.Sort sort) {
        CatalogPage exact = cache.get(searchCacheKey(zone, query, tag, sort));
        if (exact != null) return exact;
        CatalogPage complete = cache.get(searchCacheKey(zone, ""));
        if (complete == null || complete.hasMore()) {
            complete = cache.get(searchCacheKey(null, ""));
        }
        if (complete == null || complete.hasMore()) return null;
        return new CatalogPage(complete.routes().stream()
                .filter(route -> zone == null || zone.equals(route.zoneId()))
                .filter(route -> tag == null || route.hasTag(tag))
                .filter(route -> route.matches(query)).toList(), false, null);
    }

    private void showCachedPage(CatalogPage page) {
        requests.invalidateForSearch();
        listRequested = true;
        listLoading = false;
        appending = false;
        lastLoadFailed = false;
        applyPage(page, false);
        refreshContent();
    }

    private String emptyListKey() {
        if (onlyNotInstalled) return "waypointer.screen.route_catalog.empty.not_installed";
        return emptyListKey(browser.query().isBlank(), browser.zoneFilter() != null);
    }

    static String emptyListKey(boolean queryBlank, boolean zoneFiltered) {
        if (!queryBlank) return "waypointer.screen.route_catalog.empty.search";
        return zoneFiltered
                ? "waypointer.screen.route_catalog.empty.zone"
                : "waypointer.screen.route_catalog.empty";
    }

    private Component zoneFilterLabel() {
        return browser.zoneFilter() == null
                ? Component.translatable("waypointer.screen.route_catalog.filter.all_zones")
                : Component.literal(Zone.fromId(browser.zoneFilter()).displayName());
    }

    static int[] filterSelectGeometry(int x, int y, int w, int h) {
        return new int[] {x + GAP, Math.max(12, w - 27), x + w - 13, y + h / 2 - 1};
    }

    private final class ZoneFilterButton extends GuiTokens.StyledButton {
        ZoneFilterButton(int x, int y, int width, int height, Component label) {
            super(x, y, width, height, label, button -> toggleZoneDropdown());
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            boolean highlighted = active && isHoveredOrFocused();
            GuiTokens.drawControlFrame(g, getX(), getY(), getWidth(), getHeight(),
                    active, highlighted, isFocused());
            int[] geo = filterSelectGeometry(getX(), getY(), getWidth(), getHeight());
            g.text(font, TextFit.ellipsize(font, getMessage().getString(), geo[1]),
                    geo[0], GuiTokens.opticalTextY(getY(), getHeight()),
                    active ? TEXT : TEXT_MUTED, false);
            GuiTokens.drawDirectionGlyph(g,
                    zoneDropdownOpen ? GuiTokens.Direction.UP : GuiTokens.Direction.DOWN,
                    geo[2], geo[3],
                    zoneDropdownOpen ? ACCENT : highlighted ? TEXT : TEXT_DIM);
        }
    }

    private final class SortButton extends GuiTokens.StyledButton {
        SortButton(int x, int y, int width, int height, Component label) {
            super(x, y, width, height, label, button -> toggleSortMenu());
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            boolean highlighted = active && isHoveredOrFocused();
            GuiTokens.drawControlFrame(g, getX(), getY(), getWidth(), getHeight(),
                    active, highlighted, isFocused());
            int[] geo = filterSelectGeometry(getX(), getY(), getWidth(), getHeight());
            g.text(font, TextFit.ellipsize(font, getMessage().getString(), geo[1]),
                    geo[0], GuiTokens.opticalTextY(getY(), getHeight()), active ? TEXT : TEXT_MUTED, false);
            GuiTokens.drawDirectionGlyph(g,
                    sortMenu.isOpen() ? GuiTokens.Direction.UP : GuiTokens.Direction.DOWN,
                    geo[2], geo[3], sortMenu.isOpen() ? ACCENT : highlighted ? TEXT : TEXT_DIM);
        }
    }

    private static String sortKey(CatalogBrowserModel.Sort sort) {
        return "waypointer.screen.route_catalog.sort." + sort.id;
    }

    private Component sortLabel() {
        return Component.translatable(sortKey(browser.sort()));
    }

    private int widestSortLabelWidth() {
        int widest = 0;
        for (CatalogBrowserModel.Sort sort : CatalogBrowserModel.Sort.values()) {
            widest = Math.max(widest, font.width(Component.translatable(sortKey(sort))));
        }
        return widest;
    }

    private void toggleSortMenu() {
        if (sortMenu.isOpen()) {
            sortMenu.close();
            return;
        }
        closeZoneDropdown();
        List<ContextMenuOverlay.Item> items = new ArrayList<>();
        for (CatalogBrowserModel.Sort sort : CatalogBrowserModel.Sort.values()) {
            ContextMenuOverlay.Item item = ContextMenuOverlay.Item.of(
                    Component.translatable(sortKey(sort)), () -> chooseSort(sort));
            items.add(sort == browser.sort() ? item.withIcon(Icons.Icon.CHECK) : item);
        }
        sortMenu.openAt(font, items, sortButton.getX(), sortButton.getY() + BTN_H + GAP_TIGHT,
                panelX + GAP, panelY, panelX + panelW - GAP, dropdownBottom);
    }

    private void chooseSort(CatalogBrowserModel.Sort sort) {
        sortMenu.close();
        if (!browser.setSort(sort)) return;
        refetchForServerFilters();
    }

    private void refetchForServerFilters() {
        requests.invalidateForSearch();
        listLoading = false;
        appending = false;
        detailLoading = false;
        lastLoadFailed = false;
        descriptionScroll.reset();
        runPendingSearch();
    }

    private int widestZoneOptionWidth() {
        int widest = 0;
        for (String id : zoneFilterDropdownIds()) {
            widest = Math.max(widest, font.width(zoneOptionLabel(id)));
        }
        return widest;
    }

    private String zoneOptionLabel(String id) {
        return id.isEmpty()
                ? Component.translatable(
                        "waypointer.screen.route_catalog.filter.all_zones").getString()
                : Zone.fromId(id).displayName();
    }

    static List<String> zoneFilterDropdownIds() {
        List<String> ids = new ArrayList<>();
        for (Zone zone : Zone.knownZones()) ids.add(zone.id());
        ids.sort(Comparator
                .comparing((String id) -> Zone.fromId(id).displayName()
                        .toLowerCase(Locale.ROOT))
                .thenComparing(id -> id));
        List<String> out = new ArrayList<>(ids.size() + 1);
        out.add("");
        out.addAll(ids);
        return List.copyOf(out);
    }

    private void toggleZoneDropdown() {
        if (zoneDropdownOpen) {
            closeZoneDropdown();
            return;
        }
        sortMenu.close();
        // Runs inside the button's click, before the click moves focus onto the button.
        searchFocusedBeforeDropdown = searchBox.isFocused();
        zoneDropdownIds = zoneFilterDropdownIds();
        zoneDropdownOpen = true;
        ZoneDropdownGeometry geo = zoneDropdownGeometry(zoneDropdownIds.size());
        zoneDropdownScroll.setBounds(geo.rowsBottom() - geo.rowsTop(), zoneDropdownIds.size() * ZONE_ROW_H);
        zoneDropdownScroll.setOffset(centeredDropdownScroll(zoneDropdownIds.indexOf(selectedZoneFilter()),
                zoneDropdownIds.size(), geo.rowsBottom() - geo.rowsTop()));
    }

    private void closeZoneDropdown() {
        zoneDropdownOpen = false;
        zoneDropdownScroll.releaseBar();
        if (searchFocusedBeforeDropdown) {
            searchFocusedBeforeDropdown = false;
            focusSearchBox();
        }
    }

    private void chooseZoneFilter(String id) {
        closeZoneDropdown();
        String next = id == null || id.isEmpty() ? null : id;
        if (!browser.setZoneFilter(next)) return;
        requests.invalidateForSearch();
        listLoading = false;
        appending = false;
        detailLoading = false;
        lastLoadFailed = false;
        runPendingSearch();
    }

    private String selectedZoneFilter() {
        return browser.zoneFilter() == null ? "" : browser.zoneFilter();
    }

    static int centeredDropdownScroll(int index, int rowCount, int viewport) {
        if (index <= 0) return 0;
        int target = index * ZONE_ROW_H - Math.max(0, viewport / 2 - ZONE_ROW_H / 2);
        return Math.min(Math.max(0, target), Math.max(0, rowCount * ZONE_ROW_H - Math.max(0, viewport)));
    }

    record ZoneDropdownGeometry(
            int x1, int y1, int x2, int y2, int rowsTop, int rowsBottom) {
    }

    private ZoneDropdownGeometry zoneDropdownGeometry(int rowCount) {
        return zoneDropdownGeometry(zoneFilterButton.getX(), zoneFilterButton.getY() + BTN_H,
                zoneFilterButton.getWidth(), panelX, panelW, dropdownBottom, rowCount);
    }

    static ZoneDropdownGeometry zoneDropdownGeometry(
            int anchorX, int anchorBottom, int buttonW,
            int panelX, int panelW, int statusY, int rowCount) {
        int w = Math.min(Math.max(ZONE_DROPDOWN_MIN_W, buttonW),
                Math.max(60, panelW - GAP * 2));
        int x1 = MathUtil.clampLowWins(anchorX, panelX + 1, panelX + panelW - 1 - w);
        int x2 = x1 + w;
        int y1 = anchorBottom + GAP_TIGHT;
        int maxBottom = Math.max(y1 + ZONE_ROW_H + 2, statusY - GAP_TIGHT);
        int rowsTop = y1 + 1;
        int availableRows = Math.max(1, (maxBottom - rowsTop - 1) / ZONE_ROW_H);
        int visibleRows = MathUtil.clampLowWins(availableRows, 1, rowCount);
        int y2 = rowsTop + visibleRows * ZONE_ROW_H + 1;
        return new ZoneDropdownGeometry(x1, y1, x2, y2, rowsTop, y2 - 1);
    }

    private void renderZoneDropdown(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (zoneDropdownIds.isEmpty()) return;
        ZoneDropdownGeometry geo = zoneDropdownGeometry(zoneDropdownIds.size());
        Tooltips.drawPanel(g, geo.x1(), geo.y1(), geo.x2(), geo.y2());
        int viewport = geo.rowsBottom() - geo.rowsTop();
        zoneDropdownScroll.setBounds(viewport, zoneDropdownIds.size() * ZONE_ROW_H);
        String selected = selectedZoneFilter();
        g.enableScissor(geo.x1(), geo.rowsTop(), geo.x2(), geo.rowsBottom());
        for (int i = 0; i < zoneDropdownIds.size(); i++) {
            int rowY = geo.rowsTop() - zoneDropdownScroll.offset() + i * ZONE_ROW_H;
            if (rowY + ZONE_ROW_H <= geo.rowsTop()) continue;
            if (rowY >= geo.rowsBottom()) break;
            String id = zoneDropdownIds.get(i);
            boolean isSelected = id.equals(selected);
            boolean hovered = mouseX >= geo.x1() && mouseX < geo.x2()
                    && mouseY >= Math.max(rowY, geo.rowsTop())
                    && mouseY < Math.min(rowY + ZONE_ROW_H, geo.rowsBottom());
            int background = isSelected ? SELECTED : hovered ? Theme.HOVER : 0;
            if (background != 0) {
                g.fill(geo.x1() + 1, rowY, geo.x2() - 1, rowY + ZONE_ROW_H, background);
            }
            if (isSelected) {
                g.fill(geo.x1() + 1, rowY, geo.x1() + 3, rowY + ZONE_ROW_H, ACCENT);
            }
            int labelMaxW = Math.max(12, geo.x2() - geo.x1() - GAP * 2);
            g.text(font, TextFit.ellipsize(font, zoneOptionLabel(id), labelMaxW),
                    geo.x1() + GAP, rowY + 7,
                    isSelected || hovered ? TEXT : TEXT_DIM, false);
            g.fill(geo.x1() + 1, rowY + ZONE_ROW_H - 1,
                    geo.x2() - 1, rowY + ZONE_ROW_H, BORDER);
        }
        g.disableScissor();
        zoneDropdownScroll.drawBar(g, geo.x2() - 1, geo.rowsTop(), viewport, false);
    }

    private boolean handleZoneDropdownClick(double mx, double my) {
        ZoneDropdownGeometry geo = zoneDropdownGeometry(zoneDropdownIds.size());
        boolean inside = mx >= geo.x1() && mx < geo.x2()
                && my >= geo.y1() && my < geo.y2();
        if (!inside) {
            closeZoneDropdown();
            return true;
        }
        int index = WaypointerScreen.dropdownRowIndexAt(
                my, geo.rowsTop(), geo.rowsBottom(),
                zoneDropdownScroll.offset(), zoneDropdownIds.size());
        if (index >= 0) chooseZoneFilter(zoneDropdownIds.get(index));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (sortMenu.isOpen()) {
            if (sortMenu.mouseClicked(event.x(), event.y())) return true;
            sortMenu.close();
            if (sortButton.isMouseOver(event.x(), event.y())) return true;
        }
        boolean left = event.button() == InputCompat.MOUSE_BUTTON_LEFT;
        if (zoneDropdownOpen) {
            if (left && zoneDropdownScroll.pressBar(event.x(), event.y())) return true;
            if (handleZoneDropdownClick(event.x(), event.y())) return true;
        }
        if (left && detailH > 0 && descriptionScroll.pressBar(event.x(), event.y())) return true;
        if (left && listH > 0 && listBar.pressBar(event.x(), event.y())) {
            followListBar();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (zoneDropdownScroll.dragBar(event.y()) || descriptionScroll.dragBar(event.y())) return true;
        if (listBar.dragBar(event.y())) {
            followListBar();
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean dropdownReleased = zoneDropdownScroll.releaseBar();
        boolean descriptionReleased = descriptionScroll.releaseBar();
        boolean listReleased = listBar.releaseBar();
        if (dropdownReleased || descriptionReleased || listReleased) return true;
        return super.mouseReleased(event);
    }

    /** The list's offset lives in the browser model; the bar only mirrors it, so a drag is copied back. */
    private void followListBar() {
        int rows = listBar.offset() - browser.scrollOffset();
        if (rows != 0 && browser.scrollBy(rows, visibleRowCount())) refreshContent();
    }

    private void requestManualRefresh() {
        if (listLoading) return;
        long now = System.nanoTime();
        int remaining = refreshCooldownSeconds(now);
        if (remaining > 0) {
            statusText = Component.translatable(
                    "waypointer.screen.route_catalog.refresh.cooldown", formatCount(remaining));
            statusColor = TEXT_DIM;
            refreshPrimaryButtons();
            return;
        }
        manualRefreshCooldownArmed = true;
        manualRefreshAllowedAtNanos = now + MANUAL_REFRESH_COOLDOWN_NANOS;
        displayedRefreshCooldownSeconds = -1;
        session.clearPages();
        previewFailures.clear();
        refreshCatalog();
    }

    private void loadMore() {
        if (browser.nextCursor() == null || listLoading || appending) return;
        requestPage(browser.nextCursor(), true);
    }

    /**
     * Opens on the list this session last showed, then refreshes it quietly when it is older
     * than {@link CatalogSessionCache#FRESH_NANOS}. Returns false when nothing is cached yet.
     */
    private boolean showSessionPage() {
        browser.submitPendingSearch();
        CatalogPage cached = cachedSearchPage(searchCache, browser.zoneFilter(),
                browser.normalizedQuery(), browser.tagFilter(), browser.sort());
        if (cached == null) return false;
        showCachedPage(cached);
        if (!session.pagesFresh(System.nanoTime())) revalidatePage();
        return true;
    }

    private CompletableFuture<CatalogPage> listingPage(String query, String zone, String tag,
            CatalogBrowserModel.Sort sort, String cursor) {
        if (query.isEmpty() && zone == null && tag == null && sort == CatalogBrowserModel.Sort.RECOMMENDED) {
            if (cursor == null) return session.firstPage(
                    next -> catalogClient.listRoutes(null, null, next), RouteCatalogScreen::runOnClient);
            var pending = session.prefetched(cursor);
            if (pending != null) return pending;
        }
        return catalogClient.listRoutes(query, zone, tag, sort.id, cursor);
    }

    private void cacheFilteredPage(String query, String zone, String tag, CatalogBrowserModel.Sort sort,
                                   CatalogPage page) {
        String key = searchCacheKey(zone, query, tag, sort);
        CatalogPage all = searchCache.get(searchCacheKey(null, ""));
        if (!key.equals(searchCacheKey(null, "")) && (all == null || all.hasMore())) searchCache.put(key, page);
    }

    /** Refreshes the shown list without clearing it, a loading line, or an error if it fails. */
    private void revalidatePage() {
        long ticket = requests.beginList(false);
        listRequested = true;
        String query = browser.normalizedQuery();
        String zone = browser.zoneFilter();
        String tag = browser.tagFilter();
        CatalogBrowserModel.Sort sort = browser.sort();
        listingPage(query, zone, tag, sort, null)
                .whenComplete((page, failure) -> runOnClient(() -> {
            if (failure != null || !requests.acceptsList(ticket) || listLoading || appending) return;
            cacheFilteredPage(query, zone, tag, sort, page);
            applyPage(page, false);
            refreshContent();
        }));
    }

    private void requestPage(String cursor, boolean append) {
        long ticket = requests.beginList(!append);
        listRequested = true;
        listLoading = true;
        appending = append;
        statusText = Component.translatable(append
                ? "waypointer.screen.route_catalog.status.loading_more"
                : "waypointer.screen.route_catalog.status.loading");
        statusColor = TEXT_DIM;
        if (!append) {
            browser.beginRefresh();
        }
        refreshContent();

        String query = browser.normalizedQuery();
        String zone = browser.zoneFilter();
        String tag = browser.tagFilter();
        CatalogBrowserModel.Sort sort = browser.sort();
        listingPage(query, zone, tag, sort, cursor)
                .whenComplete((page, failure) -> runOnClient(() -> {
            if (failure != null) CatalogFailures.record("browse", append ? "next page" : "first page", failure);
            if (!requests.acceptsList(ticket)) return;
            listLoading = false;
            appending = false;
            if (failure != null) {
                lastLoadFailed = true;
                statusText = friendlyFailure(failure);
                statusColor = STATUS_ERROR;
                browser.markLoadFailed(append);
            } else {
                lastLoadFailed = false;
                if (!append) {
                    cacheFilteredPage(query, zone, tag, sort, page);
                }
                applyPage(page, append);
            }
            refreshContent();
        }));
    }

    private void applyPage(CatalogPage page, boolean append) {
        browser.applyPage(page, append);
        browser.filterInstalled(catalogClient.apiRoot(), manager, onlyNotInstalled);
        if (browser.selectedRoute() == null && !browser.routes().isEmpty()) {
            browser.select(browser.routes().getFirst());
            descriptionScroll.reset();
        }
        updateListStatus();
    }

    private void updateListStatus() {
        if (!lastLoadFailed && !detailLoading) {
            statusText = Component.empty();
            statusColor = TEXT_DIM;
        }
    }

    private void selectRoute(CatalogRouteSummary route) {
        if (!browser.select(route)) return;
        descriptionScroll.reset();
        requests.selectionChanged();
        statusText = Component.empty();
        statusColor = TEXT_DIM;
        syncRowSelection();
        refreshPrimaryButtons();
    }

    private void tickPreview() {
        if (listLoading || detailLoading) return;
        long now = System.nanoTime();
        CatalogRouteSummary selected = selectedRoute();
        if (selected != null && (wideLayout || showingDetail)) {
            if (previewLoading.size() < 4 && needsPreview(selected)) loadPreview(selected);
            session.prefetch(selected, now, catalogClient::getSmallRoute, RouteCatalogScreen::runOnClient);
        }
        // Follow the viewport instead of keeping a queue of routes the player scrolled past.
        if (!wideLayout && showingDetail) return;
        List<CatalogRouteSummary> routes = browser.routes();
        int start = browser.scrollOffset();
        int end = Math.min(routes.size(), start + Math.min(16, visibleRowCount() + 4));
        for (int i = start; i < end; i++) {
            CatalogRouteSummary route = routes.get(i);
            if (!CatalogSessionCache.smallPublicRoute(route)) continue;
            if (previewLoading.size() < 3 && needsPreview(route)) loadPreview(route);
            session.prefetch(route, now, catalogClient::getSmallRoute, RouteCatalogScreen::runOnClient);
        }
    }

    private boolean needsPreview(CatalogRouteSummary route) {
        String key = CatalogSessionCache.previewKey(route);
        return !previews.containsKey(key) && !previewFailures.contains(key) && !previewLoading.contains(key);
    }

    private void loadPreview(CatalogRouteSummary route) {
        String id = route.id();
        long ticket = requests.previewTicket();
        String key = CatalogSessionCache.previewKey(route);
        previewLoading.add(key);
        // A failed preview must never bypass the speculative download limit.
        catalogClient.getRoutePreview(id, route.version())
                .thenApply(data -> data.version() == route.version() ? CatalogRoutePreview.of(data) : null)
                .whenComplete((preview, failure) -> runOnClient(() -> {
                    if (failure != null) CatalogFailures.record("preview", id, failure);
                    // The session cache outlives this screen, so a finished map is kept either way.
                    if (failure == null && preview != null) {
                        previews.put(key, preview);
                    }
                    if (!requests.acceptsPreview(ticket)) return;
                    previewLoading.remove(key);
                    if (failure != null || preview == null) previewFailures.add(key);
                }));
    }

    /**
     * Asks the catalog, once per screen, whether this publisher may manage other people's routes.
     * Only an existing identity is read; nothing is created for players who never published.
     */
    private void checkAdminOnce() {
        if (adminChecked) return;
        adminChecked = true;
        PublisherIdentityStore store = PublisherIdentityStore.defaultLocation();
        CompletableFuture.supplyAsync(() -> Files.isRegularFile(store.file(), LinkOption.NOFOLLOW_LINKS)
                        ? store.load() : null, CatalogWorker.executor())
                .thenCompose(identity -> identity == null ? CompletableFuture.completedFuture(null)
                        : catalogClient.checkAdmin(identity).thenApply(admin -> admin ? identity : null))
                .whenComplete((identity, failure) -> Minecraft.getInstance().execute(() -> {
                    if (failure != null || identity == null) return;
                    adminIdentity = identity;
                    adminLinker = MinecraftAccountLinker.production(catalogClient, store,
                            CatalogPublicationRegistry.defaultLocation());
                    if (requests.active()) rebuildWidgets();
                }));
    }

    private void manageSelectedRoute() {
        CatalogRouteSummary selected = selectedRoute();
        if (selected == null || adminIdentity == null) return;
        MinecraftCompat.setScreen(minecraft, PublishedRouteSettingsScreen.forAdmin(this, catalogClient,
                adminIdentity, adminLinker, selected));
    }

    private void copySelectedCode() {
        CatalogRouteSummary selected = selectedRoute();
        if (selected == null) return;
        boolean copied = SafeClipboard.set(UniversalShareCodec.encodeCatalogReference(selected.id()));
        statusText = Component.translatable(copied
                ? "waypointer.screen.published_routes.status.copied_code"
                : "waypointer.common.copy_failed");
        statusColor = copied ? STATUS_OK : STATUS_ERROR;
    }

    private void installSelectedRoute() {
        CatalogRouteSummary route = selectedRoute();
        if (route == null || detailLoading) return;
        CatalogInstallState installState = installState(route);
        if (installState.action() == CatalogInstallState.Action.INSTALLED) {
            WaypointGroup focus = focusForGroups(manager, installState.matchingGroupIds());
            if (focus != null) WaypointerScreen.openFocused(services, focus);
            return;
        }
        if (!installState.canInstall()) {
            statusText = installState.action() == CatalogInstallState.Action.UNSUPPORTED_CODEC
                    ? requiresLine(route.requiredModVersion())
                    : Component.translatable("waypointer.screen.route_catalog.status.already_installed");
            statusColor = TEXT_DIM;
            refreshPrimaryButtons();
            return;
        }

        CatalogScreenRequestTracker.InstallTicket ticket = requests.beginInstall();
        String requestedRouteId = route.id();
        detailLoading = true;
        statusText = Component.translatable(
                "waypointer.screen.route_catalog.status.preparing_install");
        statusColor = TEXT_DIM;
        refreshPrimaryButtons();
        session.forInstall(route, System.nanoTime(), catalogClient::getRoute)
                .thenApply(details -> validateDetails(route, details))
                .thenApplyAsync(CatalogRouteInstaller::prepare)
                .whenComplete((prepared, failure) -> runOnClient(() ->
                        finishInstall(ticket, route,
                                prepared, failure)));
    }

    private static void recordInstallFailure(String routeId, Throwable failure) {
        CatalogFailures.record("install", routeId, failure);
        Waypointer.LOGGER.warn("Could not install community route {}", routeId, failure);
    }

    private void finishInstall(
            CatalogScreenRequestTracker.InstallTicket ticket,
            CatalogRouteSummary requestedRoute,
            CatalogRouteInstaller.PreparedRoute prepared,
            Throwable preparationFailure) {
        String requestedRouteId = requestedRoute.id();
        // Recorded even when the player has moved on and the screen no longer shows it.
        if (preparationFailure != null) recordInstallFailure(requestedRouteId, preparationFailure);
        if (!requests.latestInstallAttempt(ticket)) return;
        detailLoading = false;

        boolean currentRequest = requests.acceptsInstall(
                ticket, sameInstallTarget(requestedRoute, selectedRoute()));
        if (!currentRequest) {
            if (requests.active()) refreshPrimaryButtons();
            return;
        }

        ImportSummary summary = null;
        Throwable failure = preparationFailure;
        if (failure == null) {
            try {
                summary = CatalogRouteInstaller.install(
                        manager, catalogClient.apiRoot(), prepared);
            } catch (RuntimeException installFailure) {
                failure = installFailure;
                recordInstallFailure(requestedRouteId, failure);
            }
        }

        if (failure != null) {
            statusText = friendlyFailure(failure);
            statusColor = STATUS_ERROR;
        } else {
            installStates.clear();
            showInstalled(summary);
            catalogClient.recordInstall(requestedRouteId,
                    InstallTokenStore.shared().tokenFor(requestedRouteId));
            WaypointGroup focus = installedFocus(manager, summary);
            if (focus != null) {
                WaypointerScreen.openFocused(services, focus);
                return;
            }
        }
        browser.filterInstalled(catalogClient.apiRoot(), manager, onlyNotInstalled);
        refreshContent();
    }

    private static boolean sameInstallTarget(
            CatalogRouteSummary requested, CatalogRouteSummary selected) {
        return CatalogBrowserModel.sameRouteContract(requested, selected);
    }

    private void showInstalled(ImportSummary summary) {
        Component groups = groupCount(summary.groupCount());
        Component waypoints = waypointCount(summary.waypointCount());
        statusText = Component.translatable(
                "waypointer.screen.route_catalog.status.installed", groups, waypoints);
        statusColor = STATUS_OK;
    }

    static WaypointGroup installedFocus(
            ActiveGroupManager manager, ImportSummary summary) {
        if (manager == null || summary == null) return null;
        return focusForGroups(manager, summary.groupIds());
    }

    static WaypointGroup focusForGroups(ActiveGroupManager manager, List<String> ids) {
        WaypointGroup first = null;
        for (String groupId : ids) {
            WaypointGroup group = manager.get(groupId);
            if (group == null) continue;
            if (manager.currentZone() != null && group.zoneId().equals(manager.currentZone().id())) return group;
            if (first == null) first = group;
        }
        return first;
    }

    static CatalogRouteDetails validateDetails(
            CatalogRouteSummary requested, CatalogRouteDetails details) {
        try {
            return CatalogProtocol.validateDetails(requested, details);
        } catch (IllegalArgumentException changed) {
            throw new RouteChangedException(changed);
        }
    }

    static final class RouteChangedException extends IllegalArgumentException {
        RouteChangedException(IllegalArgumentException cause) {
            super(cause.getMessage(), cause);
        }
    }

    private CatalogRouteSummary selectedRoute() {
        return browser.selectedRoute();
    }

    private void refreshPrimaryButtons() {
        CatalogRouteSummary selected = selectedRoute();
        long now = System.nanoTime();
        int seconds = refreshCooldownSeconds(now);
        RouteCatalogUiState.Controls controls = RouteCatalogUiState.controls(
                selected != null,
                selected != null && (installState(selected).canInstall()
                        || installState(selected).action() == CatalogInstallState.Action.INSTALLED),
                detailLoading,
                listLoading,
                appending,
                browser.nextCursor() != null,
                seconds);
        copyCodeButton.active = selected != null;
        if (manageButton != null) manageButton.active = selected != null;
        installButton.active = controls.installEnabled();
        installButton.setMessage(installButtonLabel());
        refreshButton.active = controls.refreshEnabled();
        refreshButton.setMessage(refreshButtonLabel(now));
        if (loadMoreButton != null) {
            loadMoreButton.active = controls.loadMoreEnabled();
        }
    }

    private int visibleRowCount() {
        return Math.max(1, routeRowsHeight() / ROW_PITCH);
    }

    private int routeRowsHeight() {
        return Math.max(ROW_H, listH - (browser.nextCursor() != null || appending
                ? BTN_H + GAP : 0));
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        boolean overlay = zoneDropdownOpen || sortMenu.isOpen();
        int backgroundMouseX = overlay ? -1 : mouseX;
        int backgroundMouseY = overlay ? -1 : mouseY;
        Surfaces.dialog(graphics, width, height, panelX, panelY, panelX + panelW, panelY + panelH);

        int panelPad = panelPad();
        int contentX = panelX + panelPad;
        int titleY = panelY + panelPad;
        graphics.text(font, TextFit.ellipsize(font, getTitle().getString(), headerTextWidth),
                contentX, GuiTokens.opticalTextY(titleY, BTN_H), TEXT, false);

        Component count = countLabel();
        if (count != null) {
            String text = count.getString();
            int chipsRight = (miningCultChip != null ? miningCultChip.getX() + miningCultChip.getWidth()
                    : hideInstalledChip == null ? contentX : hideInstalledChip.getX() + hideInstalledChip.getWidth());
            String clipped = TextFit.ellipsize(font, text, Math.max(0, contentRight - chipsRight - GAP));
            graphics.text(font, clipped, contentRight - font.width(clipped), chipsY + 3, TEXT_MUTED, false);
        }

        if (listH > 0) {
            graphics.fill(listX, listY, listX + listW, listY + listH, SURFACE_SUBTLE);
            renderListState(graphics);
            renderListScrollbar(graphics);
        }

        CatalogRoutePreview.Point hovered = null;
        if (detailH > 0) {
            CatalogRouteSummary selected = selectedRoute();
            graphics.fill(detailX, detailY, detailX + detailW, detailY + detailH, SURFACE_SUBTLE);
            hovered = renderDetails(graphics, selected, backgroundMouseX, backgroundMouseY);
        }

        if (!statusText.getString().isBlank() && statusMaxW > 0) {
            String clipped = TextFit.ellipsize(font, statusText.getString(), statusMaxW);
            graphics.text(font, clipped, statusX, statusY, statusColor, false);
        }
        super.extractRenderState(graphics, backgroundMouseX, backgroundMouseY, partial);
        if (zoneDropdownOpen) renderZoneDropdown(graphics, mouseX, mouseY);
        if (sortMenu.isOpen()) sortMenu.render(graphics, font, mouseX, mouseY);
        if (hovered != null) {
            graphics.setTooltipForNextFrame(font, CatalogRoutePreview.tooltip(hovered).stream()
                    .map(Component::getVisualOrderText).toList(), mouseX, mouseY);
        }
    }

    private Component countLabel() {
        if (listLoading && !appending) return null;
        if (browser.routes().isEmpty()) return null;
        return browser.nextCursor() != null
                ? Component.translatable("waypointer.screen.route_catalog.count_more",
                        formatCount(browser.routes().size()))
                : routeCount(browser.routes().size());
    }

    private void renderListState(GuiGraphicsExtractor graphics) {
        // An edited search has cleared the list but not asked yet: that is loading, not "no results".
        if ((listLoading && !appending) || browser.searchPending()) {
            GuiTokens.drawPlaceholder(graphics, font, listX, listY, listX + listW, listY + routeRowsHeight(),
                    Icons.Icon.CLOCK, Component.translatable("waypointer.screen.route_catalog.status.loading"),
                    TEXT_DIM);
            return;
        }
        if (!browser.routes().isEmpty()) return;

        if (lastLoadFailed) {
            GuiTokens.drawPlaceholder(graphics, font, listX, listY, listX + listW, listY + listH,
                    Icons.Icon.WARNING, Component.translatable("waypointer.screen.route_catalog.empty.error"),
                    Theme.DANGER);
            return;
        }
        GuiTokens.drawPlaceholder(graphics, font, listX, listY, listX + listW, listY + listH,
                Icons.Icon.SEARCH, Component.translatable(emptyListKey()), TEXT_DIM);
    }

    private void renderListScrollbar(GuiGraphicsExtractor graphics) {
        int total = browser.routes().size();
        int visible = visibleRowCount();
        // Bounds first: a list that now fits must also stop taking presses where its bar was.
        listBar.setBounds(visible, total);
        if (total <= visible) return;
        int trackX = listX + listW - SCROLLBAR_W - SCROLLBAR_INSET;
        int trackY = listY + SCROLLBAR_INSET;
        int trackH = Math.max(1, routeRowsHeight() - SCROLLBAR_INSET * 2);
        listBar.setOffset(browser.scrollOffset());
        listBar.drawBar(graphics, trackX + SCROLLBAR_W, trackY, trackH, false);
    }

    private CatalogRoutePreview.Point renderDetails(GuiGraphicsExtractor graphics, CatalogRouteSummary route,
                                                    int mouseX, int mouseY) {
        if (detailH <= 0) return null;
        int pad = GAP + 2;
        int x = detailX + pad;
        int right = detailX + detailW - pad;
        int available = Math.max(20, right - x);
        int bottom = detailY + detailH - pad;
        if (route == null) {
            // With nothing in the list there is nothing to select; the list explains why.
            if (!listLoading && browser.routes().isEmpty()) return null;
            GuiTokens.drawPlaceholder(graphics, font, detailX, detailY, detailX + detailW, detailY + detailH,
                    listLoading ? Icons.Icon.CLOCK : Icons.Icon.ROUTE,
                    Component.translatable(listLoading
                            ? "waypointer.screen.route_catalog.details.loading"
                            : "waypointer.screen.route_catalog.details.select"), TEXT_DIM);
            return null;
        }
        int wrapWidth = Math.max(1, available - GAP);
        detailText = CatalogDetailText.of(detailText, font, route,
                Math.max(20, right - x - DETAIL_ICON - GAP), wrapWidth);

        int y = detailY + pad;
        int iconTop = y - 1;
        RouteIcons.slotted(graphics, route.displayIcon(), x, iconTop, DETAIL_ICON, 32);
        int iconBottom = iconTop + DETAIL_ICON;
        x += DETAIL_ICON + GAP;
        available = Math.max(20, right - x);
        boolean miningCult = route.hasTag(CatalogRouteSummary.TAG_MINING_CULT);
        int badgeW = miningCult ? CatalogRouteRowButton.miningCultWidth(font) + GAP : 0;
        Component title = TextFit.boldEllipsized(font, route.title(), available - badgeW);
        graphics.text(font, title, x, y, TEXT, false);
        if (miningCult) {
            int pillX = right - badgeW + GAP;
            CatalogRouteRowButton.drawMiningCult(graphics, font, pillX, y);
            CatalogRouteRowButton.miningCultTooltip(graphics, font, pillX, y, mouseX, mouseY);
        }
        y += DETAIL_LINE_H + 3;
        detailText.drawMeta(graphics, font, x, y, mouseX, mouseY);
        y += DETAIL_LINE_H + 1;
        detailText.drawFacts(graphics, font, x, y, mouseX, mouseY);
        y = Math.max(y + DETAIL_LINE_H, iconBottom) + GAP_TIGHT + 2;
        x = detailX + pad;
        available = Math.max(20, right - x);

        CatalogInstallState state = installState(route);
        Component stateLine = installStateLine(state, route);
        int stateH = stateLine == null ? 0 : Icons.SIZE + GAP_TIGHT * 2 + GAP;

        // The map takes whatever the description does not need, so short descriptions no longer
        // leave the lower half of the panel empty and long ones keep at least three lines.
        int descriptionLines = detailText.description().size();
        int descriptionNeed = DETAIL_LINE_H * MathUtil.clamp(descriptionLines, 3, 8);
        int mapH = MathUtil.clamp(bottom - y - stateH - GAP - descriptionNeed, 0, 300);
        CatalogRoutePreview.Point hovered = null;
        if (mapH >= 48) {
            hovered = renderPreview(graphics, route, x, y, right, y + mapH, mouseX, mouseY);
            y += mapH + GAP;
        }
        if (stateLine != null) {
            boolean attention = needsAttention(state.action());
            GuiTokens.drawNotice(graphics, font, x, y, right - x,
                    attention ? Icons.Icon.WARNING : Icons.Icon.CHECK, stateLine,
                    attention ? Theme.WARNING : Theme.SUCCESS, 1);
            y += stateH;
        }

        int bodyMaxH = Math.max(0, bottom - y);
        if (bodyMaxH >= DETAIL_LINE_H) {
            drawWrapped(graphics, detailText.description(), x, y, available, bodyMaxH,
                    detailText.descriptionEmpty() ? TEXT_MUTED : TEXT_DIM);
        }
        return hovered;
    }

    private CatalogRoutePreview.Point renderPreview(GuiGraphicsExtractor graphics, CatalogRouteSummary route,
                                                    int x1, int y1, int x2, int y2, int mouseX, int mouseY) {
        CatalogRoutePreview preview = previews.get(CatalogSessionCache.previewKey(route));
        if (preview != null) return preview.render(graphics, font, x1, y1, x2, y2, mouseX, mouseY);
        CatalogRoutePreview.drawPlaceholder(graphics, font, x1, y1, x2, y2, previewFailures.contains(CatalogSessionCache.previewKey(route)));
        return null;
    }

    static String exactTime(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) return null;
        try {
            Instant instant = Instant.parse(timestamp);
            Locale locale = LocalizedNumberFormatter.active().locale();
            return DateTimeFormatter.ofLocalizedDateTime(
                            FormatStyle.LONG, FormatStyle.SHORT)
                    .withLocale(locale).withZone(ZoneId.systemDefault()).format(instant);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static Component installStateLine(CatalogInstallState state, CatalogRouteSummary route) {
        return switch (state.action()) {
            case INSTALLED -> Component.translatable("waypointer.screen.route_catalog.state.installed_line");
            case LOCAL_NEWER -> Component.translatable("waypointer.screen.route_catalog.state.local_newer_line");
            case UPDATE -> Component.translatable("waypointer.screen.route_catalog.state.update_line",
                    state.localVersion(), route.version());
            case REPAIR -> Component.translatable("waypointer.screen.route_catalog.state.repair_line");
            case UNSUPPORTED_CODEC -> requiresLine(route.requiredModVersion());
            default -> null;
        };
    }

    static Component requiresLine(String requiredModVersion) {
        return requiredModVersion.isEmpty()
                ? Component.translatable("waypointer.screen.route_catalog.state.unsupported_line")
                : Component.translatable("waypointer.screen.route_catalog.state.requires_line",
                        requiredModVersion);
    }

    static boolean needsAttention(CatalogInstallState.Action action) {
        return action == CatalogInstallState.Action.UPDATE
                || action == CatalogInstallState.Action.REPAIR
                || action == CatalogInstallState.Action.UNSUPPORTED_CODEC;
    }

    static Component ageLabel(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) return null;
        Instant then;
        try {
            then = OffsetDateTime.parse(timestamp).toInstant();
        } catch (DateTimeParseException e) {
            try {
                then = Instant.parse(timestamp);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
        long days = Math.max(0, Duration.between(then, Instant.now()).toDays());
        String base = "waypointer.screen.route_catalog.age.";
        if (days == 0) return Component.translatable(base + "today");
        if (days == 1) return Component.translatable(base + "yesterday");
        if (days < 30) return Component.translatable(base + "days", days);
        if (days < 365) {
            long months = Math.max(1, days / 30);
            return months == 1 ? Component.translatable(base + "month")
                    : Component.translatable(base + "months", months);
        }
        long years = days / 365;
        return years == 1 ? Component.translatable(base + "year")
                : Component.translatable(base + "years", years);
    }

    private void drawWrapped(GuiGraphicsExtractor graphics, List<FormattedCharSequence> split,
                             int x, int y, int width, int maxHeight, int color) {
        maxHeight = Math.max(DETAIL_LINE_H, maxHeight / DETAIL_LINE_H * DETAIL_LINE_H);
        int contentHeight = split.size() * DETAIL_LINE_H;
        descriptionScroll.setBounds(maxHeight, contentHeight);
        int offset = descriptionScroll.offset();
        graphics.enableScissor(x, y, x + width, y + maxHeight);
        for (int i = offset / DETAIL_LINE_H; i < split.size(); i++) {
            int lineY = y + i * DETAIL_LINE_H - offset;
            if (lineY >= y + maxHeight) break;
            graphics.text(font, split.get(i), x, lineY, color, false);
        }
        graphics.disableScissor();
        descriptionScroll.drawBar(graphics, x + width, y, maxHeight, false);
    }

    @Override
    public boolean mouseScrolled(
            double mouseX, double mouseY, double horizontal, double vertical) {
        if (sortMenu.isOpen()) return true;
        if (zoneDropdownOpen) {
            ZoneDropdownGeometry geo = zoneDropdownGeometry(zoneDropdownIds.size());
            if (mouseX >= geo.x1() && mouseX < geo.x2()
                    && mouseY >= geo.y1() && mouseY < geo.y2()) {
                zoneDropdownScroll.scroll(vertical, ZONE_ROW_H);
                return true;
            }
            return true;
        }
        if (detailH > 0 && mouseX >= detailX && mouseX < detailX + detailW
                && mouseY >= detailY && mouseY < detailY + detailH) {
            descriptionScroll.scroll(vertical, DETAIL_LINE_H * 2);
            return true;
        }
        if (mouseX < listX || mouseX > listX + listW
                || mouseY < listY || mouseY > listY + listH) {
            return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        }
        int rows = listWheel.steps(vertical, 1);
        if (rows == 0) return true;
        if (!browser.scrollBy(-rows, visibleRowCount())) return false;
        refreshContent();
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (sortMenu.isOpen()) {
            if (event.key() == KEY_ESCAPE) sortMenu.close();
            else sortMenu.keyPressed(event.key());
            return true;
        }
        if (zoneDropdownOpen && event.key() == KEY_ESCAPE) {
            closeZoneDropdown();
            return true;
        }
        if (showingDetail && event.key() == KEY_ESCAPE) {
            onBack();
            return true;
        }
        if (event.key() == KEY_F && (event.modifiers() & InputCompat.MOD_CONTROL) != 0) {
            focusSearchBox();
            return true;
        }
        if (event.key() == KEY_F5) {
            requestManualRefresh();
            return true;
        }
        if (zoneDropdownOpen) return super.keyPressed(event);
        if (event.key() == KEY_DOWN) return moveSelection(1);
        if (event.key() == KEY_UP) return moveSelection(-1);
        if (event.key() == KEY_PAGE_DOWN) return moveSelection(visibleRowCount());
        if (event.key() == KEY_PAGE_UP) return moveSelection(-visibleRowCount());
        if (!searchBox.isFocused()) {
            if (event.key() == KEY_HOME) return moveSelection(-browser.routes().size());
            if (event.key() == KEY_END) return moveSelection(browser.routes().size());
        }
        boolean enter = event.key() == KEY_ENTER || event.key() == KEY_KP_ENTER;
        if (enter && searchBox.isFocused()) {
            if (browser.searchPending()) runPendingSearch();
            return true;
        }
        if (enter && selectedRoute() != null && !detailLoading
                && (getFocused() == null || getFocused() instanceof CatalogRouteRowButton row
                        && row.route.id().equals(browser.selectedRouteId()))) {
            if (!wideLayout && !showingDetail) {
                openRoute(selectedRoute());
            } else {
                installSelectedRoute();
            }
            return true;
        }
        return super.keyPressed(event);
    }

    private boolean moveSelection(int delta) {
        if (browser.routes().isEmpty()) return false;
        int current = -1;
        for (int index = 0; index < browser.routes().size(); index++) {
            if (browser.routes().get(index).id().equals(browser.selectedRouteId())) {
                current = index;
                break;
            }
        }
        int next = selectionIndex(current, delta, browser.routes().size());
        int priorScroll = browser.scrollOffset();
        browser.scrollIntoView(next, visibleRowCount());
        if (browser.scrollOffset() != priorScroll) refreshContent();
        if (next != current) selectRoute(browser.routes().get(next));
        for (var child : listWidgets) {
            if (child instanceof CatalogRouteRowButton row
                    && row.route.id().equals(browser.selectedRouteId())) {
                setFocused(row);
                break;
            }
        }
        return true;
    }

    static int selectionIndex(int current, int delta, int count) {
        if (count <= 0) return -1;
        return current < 0 ? (delta > 0 ? 0 : count - 1)
                : MathUtil.clampLowWins(current + delta, 0, count - 1);
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        requests.deactivate();
        returning = true;
        previewLoading.clear();
        if (listLoading || appending) {
            restartAppendOnReentry = appending && browser.nextCursor() != null;
            listRequested = false;
            listLoading = false;
            appending = false;
        }
        if (detailLoading) {
            detailLoading = false;
            statusText = Component.empty();
            statusColor = TEXT_DIM;
        }
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void runOnClient(Runnable action) {
        Minecraft.getInstance().execute(action);
    }

    @Override
    public void tick() {
        super.tick();
        if (searchViewDirty) {
            searchViewDirty = false;
            if (cachedSearchPage(searchCache, browser.zoneFilter(), browser.normalizedQuery(),
                    browser.tagFilter(), browser.sort()) != null) {
                runPendingSearch();
            } else {
                refreshContent();
            }
        }
        tickPreview();
        int before = searchDebounceTicks;
        searchDebounceTicks = advanceSearchDebounce(before);
        if (searchDebounceFired(before, searchDebounceTicks)) runPendingSearch();
        int seconds = refreshCooldownSeconds(System.nanoTime());
        if (seconds != displayedRefreshCooldownSeconds) {
            displayedRefreshCooldownSeconds = seconds;
            if (seconds == 0) manualRefreshCooldownArmed = false;
            refreshPrimaryButtons();
        }
    }

    @Override
    public Component getNarrationMessage() {
        Component context;
        CatalogRouteSummary selected = selectedRoute();
        if (selected == null) {
            context = statusText.getString().isBlank()
                    ? Component.translatable("waypointer.screen.route_catalog.narration.browse")
                    : statusText;
        } else {
            context = Component.translatable(
                    "waypointer.screen.route_catalog.narration.selected",
                    selected.title(), waypointCount(selected.waypointCount()));
        }
        return Component.translatable(
                "waypointer.screen.route_catalog.narration", getTitle(), context);
    }

    private Component installButtonLabel() {
        if (detailLoading) {
            return Component.translatable("waypointer.screen.catalog_install.action.installing");
        }
        CatalogRouteSummary selected = selectedRoute();
        CatalogInstallState.Action action = selected == null ? CatalogInstallState.Action.INSTALL
                : installState(selected).action();
        return Component.translatable(switch (action) {
            case INSTALLED -> "waypointer.screen.published_routes.action.open_routes";
            case LOCAL_NEWER -> "waypointer.screen.route_catalog.installed";
            case UPDATE -> "waypointer.screen.route_catalog.update";
            case REPAIR -> "waypointer.screen.route_catalog.repair";
            default -> "waypointer.screen.route_catalog.install";
        });
    }

    /** Scans every local route, so it is cached per route version until the library may have changed. */
    private CatalogInstallState installState(CatalogRouteSummary route) {
        if (route == null) {
            return new CatalogInstallState(
                    CatalogInstallState.Action.INSTALL, 0, List.of());
        }
        return installStates.computeIfAbsent(CatalogSessionCache.previewKey(route),
                key -> browser.installState(catalogClient.apiRoot(), manager, route));
    }

    private Component refreshButtonLabel(long nowNanos) {
        int seconds = refreshCooldownSeconds(nowNanos);
        return seconds == 0
                ? Component.translatable("waypointer.screen.route_catalog.refresh")
                : Component.translatable("waypointer.screen.route_catalog.refresh.cooldown",
                        formatCount(seconds));
    }

    private int refreshCooldownSeconds(long nowNanos) {
        return refreshCooldownSeconds(
                manualRefreshCooldownArmed, nowNanos, manualRefreshAllowedAtNanos);
    }

    static int advanceSearchDebounce(int ticksRemaining) {
        return Math.max(0, ticksRemaining - 1);
    }

    static boolean searchDebounceFired(int before, int after) {
        return before > 0 && after == 0;
    }

    static int refreshCooldownSeconds(
            boolean armed, long nowNanos, long allowedAtNanos) {
        if (!armed || nowNanos - allowedAtNanos >= 0) return 0;
        long remaining = allowedAtNanos - nowNanos;
        return (int) Math.min(10,
                (remaining + 999_999_999L) / 1_000_000_000L);
    }

    static Component friendlyFailure(Throwable failure) {
        Throwable cause = CatalogErrors.unwrap(failure);
        if (cause instanceof CatalogRouteTooNewException tooNew) {
            return requiresLine(tooNew.requiredModVersion());
        }
        if (cause instanceof CatalogApiException api) {
            if ("invalid_cursor".equals(api.code())) {
                return Component.translatable("waypointer.screen.route_catalog.error.invalid_cursor");
            }
            if ("route_id_mismatch".equals(api.code())) {
                return Component.translatable("waypointer.screen.route_catalog.error.route_changed");
            }
            return Component.translatable(switch (api.kind()) {
                case NOT_FOUND -> "waypointer.screen.route_catalog.error.not_found";
                case RATE_LIMITED -> "waypointer.screen.route_catalog.error.rate_limited";
                case TOO_LARGE -> "waypointer.screen.route_catalog.error.too_large";
                case UNAVAILABLE -> "waypointer.screen.route_catalog.error.unavailable";
                case ACCOUNT_LINK, INVALID_RESPONSE, OTHER -> "waypointer.screen.route_catalog.error.request_failed";
            });
        }
        if (cause instanceof RouteChangedException) {
            return Component.translatable("waypointer.screen.route_catalog.error.route_changed");
        }
        if (cause instanceof IllegalArgumentException || cause instanceof IllegalStateException) {
            return Component.translatable("waypointer.screen.route_catalog.error.unreadable");
        }
        return Component.translatable("waypointer.screen.route_catalog.error.request_failed");
    }

    private static String formatCount(long value) {
        return LocalizedNumberFormatter.active().integer(value);
    }

    static Component waypointCount(long value) {
        return pluralCount(
                "waypointer.screen.route_catalog.waypoint_count.one",
                "waypointer.screen.route_catalog.waypoint_count.many", value);
    }

    static Component installCount(long value) {
        return pluralCount(
                "waypointer.screen.route_catalog.install_count.one",
                "waypointer.screen.route_catalog.install_count.many", value);
    }

    private static Component routeCount(long value) {
        return pluralCount(
                "waypointer.screen.route_catalog.count.one",
                "waypointer.screen.route_catalog.count.many", value);
    }

    static Component groupCount(long value) {
        return pluralCount(
                "waypointer.screen.route_catalog.group_count.one",
                "waypointer.screen.route_catalog.group_count.many", value);
    }

    private static Component pluralCount(String oneKey, String manyKey, long value) {
        return Component.translatable(value == 1 ? oneKey : manyKey, formatCount(value));
    }
}
