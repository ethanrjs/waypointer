package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublicationManager;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRoutePreviewData;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.CatalogRouteUpdate;
import com.babbur.waypointer.catalog.MinecraftAccountAutoLink;
import com.babbur.waypointer.catalog.MinecraftAccountLinker;
import com.babbur.waypointer.catalog.MinecraftClientSession;
import com.babbur.waypointer.catalog.MinecraftLink;
import com.babbur.waypointer.catalog.MinecraftLinkException;
import com.babbur.waypointer.catalog.MinecraftSession;
import com.babbur.waypointer.catalog.PublishedRouteComparison;
import com.babbur.waypointer.catalog.PublishedSources;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.core.RouteIcon;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.catalog.CatalogErrors;
import com.babbur.waypointer.catalog.CatalogWorker;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.SUCCESS;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.ui.Theme.WARNING;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

public final class PublishedRoutesScreen extends Screen {
    private static final int PANEL_MARGIN = 12;
    private static final int ROW_H = CatalogRouteRowButton.HEIGHT;
    private static final int WIDE_BREAKPOINT = 420;
    private static final int LINE_H = Theme.LINE_H_LOOSE;
    private static final int ICON_SLOT = CatalogRouteRowButton.ICON_SLOT;
    private static final int DETAIL_ICON = 36;
    private static final int TIGHT_FOOTER_ICON_W = BTN_H + 4;
    /** Route detail requests in flight at once; the rest wait their turn. */
    private static final int MAX_DETAIL_REQUESTS = 3;
    private static final int TAB_LIST = 1;
    private static final int TAB_FOOTER = 2;
    private static final String FACT_SEPARATOR = "  ·  ";

    enum LinkState { UNKNOWN, NOT_LINKED, MISSING, SAME, CHANGED }

    private final Screen parent;
    private final ClientServices services;
    private final RouteCatalogClient catalogClient;
    private final PublisherIdentityStore identityStore;
    private final CatalogPublicationRegistry publicationRegistry;
    private final RequestGate gate = new RequestGate();

    private final PublishedRoutesModel model = new PublishedRoutesModel();
    private final Map<String, CatalogRouteSummary> summaries = new HashMap<>();
    /** Previews and failures are keyed by route id and version, so a new version is fetched again. */
    private final Map<String, CatalogRoutePreview> previews = new HashMap<>();
    private final Set<String> previewFailures = new HashSet<>();
    private final Set<String> previewsRequested = new HashSet<>();
    private final Set<String> detailsRequested = new HashSet<>();
    private final ArrayDeque<CatalogPublication> detailQueue = new ArrayDeque<>();
    private final Map<String, LinkState> links = new HashMap<>();
    /** The newest details request per route id; an answer to an older one is dropped. */
    private final Map<String, Long> detailTickets = new HashMap<>();
    private long detailTicket;
    /** The newest records reload; an older one that finishes late does not replace its result. */
    private long recordsTicket;
    private final List<AbstractWidget> listWidgets = new ArrayList<>();
    private PublisherIdentity identity;
    private MinecraftAccountLinker linker;
    private int detailsInFlight;
    private boolean started;
    private boolean syncing;
    private boolean recordsPending = true;
    private boolean loadFailed;
    private boolean showingDetail;
    private boolean wide;
    private boolean detailOnly;
    private boolean busy;
    private Component status = Component.empty();
    private int statusColor = TEXT_DIM;
    /** The list's offset, in rows. */
    private final ScrollState scroll = new ScrollState();
    private RowLabels rowLabels;
    private String header = "";
    private DetailText detailText;

    private EditBox searchBox;
    private GuiTokens.StyledButton copyButton;
    private GuiTokens.StyledButton editButton;
    private GuiTokens.StyledButton publishButton;
    private GuiTokens.StyledButton deleteButton;
    private Button openRoutesButton;
    private String publishLabelKey;
    private int panelX, panelY, panelW, panelH, contentX, contentW;
    private int listX, listY, listW, listH, detailX, detailY, detailW, detailH;
    private int statusY;

    PublishedRoutesScreen(Screen parent, ClientServices services, RouteCatalogClient catalogClient,
                          PublisherIdentityStore identityStore, CatalogPublicationRegistry publicationRegistry) {
        super(Component.translatable("waypointer.screen.published_routes.title"));
        this.parent = parent;
        this.services = services;
        this.catalogClient = catalogClient;
        this.identityStore = identityStore;
        this.publicationRegistry = publicationRegistry;
    }

    static void open(Screen parent, ClientServices services, RouteCatalogClient catalogClient,
                     PublisherIdentityStore identityStore, CatalogPublicationRegistry publicationRegistry) {
        MinecraftAccountAutoLink.onPublishingScreenOpened();
        MinecraftCompat.setScreen(Minecraft.getInstance(), new PublishedRoutesScreen(
                parent, services, catalogClient, identityStore, publicationRegistry));
    }

    @Override
    protected void init() {
        gate.activate();
        rowLabels = RowLabels.create();
        detailText = null;
        boolean compact = height < 300;
        int margin = compact ? GAP_TIGHT : PANEL_MARGIN;
        panelX = width > margin * 2 ? margin : 0;
        panelY = height > margin * 2 ? margin : 0;
        panelW = Math.max(1, width - panelX * 2);
        panelH = Math.max(1, height - panelY * 2);
        int pad = compact || panelW < 320 ? GAP : PAD_OUTER;
        contentX = panelX + pad;
        contentW = Math.max(40, panelW - pad * 2);
        int titleY = panelY + pad;

        int toolbarY = titleY + BTN_H + GAP;
        searchBox = new EditBox(font, contentX, toolbarY, contentW, BTN_H,
                Component.translatable("waypointer.screen.published_routes.search"));
        searchBox.setMaxLength(80);
        searchBox.setHint(Component.translatable("waypointer.screen.published_routes.search"));
        searchBox.setValue(model.query());
        // Typing only swaps the rows; the box keeps its caret, selection and focus.
        searchBox.setResponder(query -> {
            if (!model.setQuery(query)) return;
            scroll.reset();
            listChanged();
        });
        addRenderableWidget(searchBox);

        int footerY = panelY + panelH - pad - BTN_H;
        statusY = footerY - 12;
        int bodyY = toolbarY + BTN_H + GAP;
        int bodyH = Math.max(40, statusY - GAP_TIGHT - bodyY);
        wide = contentW >= WIDE_BREAKPOINT;
        if (wide) showingDetail = false;
        detailOnly = wantsDetailOnly();
        listX = contentX;
        listY = bodyY;
        listW = wide ? RouteCatalogScreen.catalogListWidth(contentW) : contentW;
        listH = detailOnly ? 0 : bodyH;
        detailX = wide ? listX + listW + GAP : contentX;
        detailY = detailOnly ? toolbarY : bodyY;
        detailW = wide || detailOnly ? contentX + contentW - detailX : 0;
        detailH = wide || detailOnly ? bodyY + bodyH - detailY : 0;
        searchBox.visible = !detailOnly;

        buildFooter(footerY);
        listWidgets.clear();
        openRoutesButton = null;
        addListWidgets();
        refreshHeader();
        refreshButtons();
        if (!started) {
            started = true;
            loadRecords();
        }
        pumpDetails();
        requestPreview(model.selected());
    }

    private boolean wantsDetailOnly() {
        return !wide && showingDetail && model.selected() != null;
    }

    /**
     * Back and the destructive Delete sit on the left, apart from the everyday actions on the
     * right; buttons drop their icons, then their labels, before anything is clipped.
     */
    private void buildFooter(int footerY) {
        Component back = Component.translatable("gui.back");
        Component delete = Component.translatable("waypointer.screen.published_routes.action.delete");
        Component copy = Component.translatable("waypointer.screen.published_routes.action.copy_code");
        Component edit = Component.translatable("waypointer.screen.published_routes.action.edit");
        Component publish = publishLabel();
        int backW = GuiTokens.iconButtonWidth(font, back, Icons.Icon.ARROW_LEFT);
        GuiTokens.StyledButton backButton = styledButton(contentX, footerY, backW, BTN_H, back, button -> onBack(), null,
                Icons.Icon.ARROW_LEFT);
        int[] widths = {
                GuiTokens.iconButtonWidth(font, delete, Icons.Icon.TRASH),
                GuiTokens.iconButtonWidth(font, copy, Icons.Icon.SHARE),
                GuiTokens.iconButtonWidth(font, edit, Icons.Icon.PENCIL),
                Math.max(GuiTokens.iconButtonWidth(font, publish, Icons.Icon.UPLOAD),
                        GuiTokens.iconButtonWidth(font, Component.translatable(
                                "waypointer.screen.published_routes.action.publish_changes"), Icons.Icon.UPLOAD))};
        int room = contentW - backW - GAP_SECTION - GAP * 3;
        boolean iconOnly = widths[0] + widths[1] + widths[2] + widths[3] > room;
        if (iconOnly) {
            widths[0] = widths[1] = widths[2] = TIGHT_FOOTER_ICON_W;
            widths[3] = Math.min(widths[3], Math.max(40, room - TIGHT_FOOTER_ICON_W * 3));
        }
        deleteButton = GuiTokens.dangerButton(contentX + backW + GAP, footerY, widths[0], BTN_H,
                delete, button -> confirmDelete());
        int right = contentX + contentW;
        publishButton = styledButton(right - widths[3], footerY, widths[3], BTN_H,
                GuiTokens.colored(publish, ACCENT), button -> publishOrChoose(), null, Icons.Icon.UPLOAD);
        right = publishButton.getX() - GAP;
        editButton = styledButton(right - widths[2], footerY, widths[2], BTN_H, edit,
                button -> editSelected(), null, Icons.Icon.PENCIL);
        right = editButton.getX() - GAP;
        copyButton = styledButton(right - widths[1], footerY, widths[1], BTN_H, copy,
                button -> copyCode(), null, Icons.Icon.SHARE);
        publishLabelKey = null;
        boolean actions = wide || detailOnly;
        for (GuiTokens.StyledButton button : new GuiTokens.StyledButton[]{
                backButton, deleteButton, copyButton, editButton, publishButton}) {
            if (iconOnly && button != backButton && button != publishButton) {
                button.setIconOnly(true);
                button.setTooltip(Tooltip.create(button.getMessage()));
            }
            if (button != backButton) button.visible = actions;
            button.setTabOrderGroup(TAB_FOOTER);
            addRenderableWidget(button);
        }
    }

    private void onBack() {
        if (!wide && showingDetail) {
            showingDetail = false;
            rebuildWidgets();
            return;
        }
        onClose();
    }

    private void openRoutes() {
        MinecraftCompat.setScreen(minecraft, new WaypointerScreen(services));
    }

    /** Proves the Minecraft account before this screen's signed writes (and those it opens). */
    MinecraftAccountLinker linker() {
        if (linker == null) {
            linker = MinecraftAccountLinker.production(catalogClient, identityStore, publicationRegistry);
        }
        return linker;
    }

    /**
     * The records of the Minecraft account that is signed in now. Records from before the link
     * move to the account first; another account's records stay hidden (and untouched) until it
     * is active again. Reads and may write the registry file: never call it on the client thread.
     */
    private List<CatalogPublication> ownRecords(PublisherIdentity loaded, MinecraftSession.Account account) {
        String owner = loaded.ownerIdFor(account == null ? null : account.profileId());
        if (owner == null) return List.of();
        MinecraftLink link = loaded.minecraftLink();
        if (link != null) {
            try {
                publicationRegistry.adoptAccount(loaded.publisherId(), link.deviceRoutesOwner(),
                        link.accountPublisherId(), link.publisherName());
            } catch (RuntimeException ignored) {
                // The records still list; they move on the next successful link.
            }
        }
        return PublishedRoutesUiState.forApiRoot(
                publicationRegistry.listForPublisher(owner), catalogClient.apiRoot());
    }

    private void loadRecords() {
        MinecraftSession.Account account = MinecraftClientSession.INSTANCE.current();
        CompletableFuture.supplyAsync(() -> {
            if (!Files.isRegularFile(identityStore.file(), LinkOption.NOFOLLOW_LINKS)) {
                return new Loaded(null, List.<CatalogPublication>of());
            }
            PublisherIdentity loadedIdentity = identityStore.load();
            return new Loaded(loadedIdentity, ownRecords(loadedIdentity, account));
        }, CatalogWorker.executor()).whenComplete((loaded, failure) -> runOnClient(() -> {
            recordsPending = false;
            if (failure != null) {
                loadFailed = true;
                status = Component.translatable("waypointer.screen.published_routes.status.load_failed");
                statusColor = DANGER;
                listChanged();
                return;
            }
            identity = loaded.identity();
            applyRecords(loaded.publications());
            syncFromCatalog();
        }));
    }

    /**
     * Re-reads the records off the client thread. A null {@code message} keeps the status line;
     * otherwise it replaces it.
     */
    private void reloadRecords(Component message, int color, boolean clearStatus, boolean syncAfter) {
        if (identity == null) return;
        PublisherIdentity current = linker().latest(identity);
        identity = current;
        MinecraftSession.Account account = MinecraftClientSession.INSTANCE.current();
        long ticket = ++recordsTicket;
        CompletableFuture.supplyAsync(() -> ownRecords(current, account), CatalogWorker.executor())
                .whenComplete((records, failure) -> runOnClient(() -> {
                    // A newer reload started after this one: its records and status line win.
                    if (ticket == recordsTicket) {
                        applyReload(records, failure, message, color, clearStatus);
                    }
                    if (syncAfter) syncFromCatalog();
                }));
    }

    private void applyReload(List<CatalogPublication> records, Throwable failure,
                             Component message, int color, boolean clearStatus) {
        if (failure != null) {
            status = Component.translatable("waypointer.screen.published_routes.status.load_failed");
            statusColor = DANGER;
            return;
        }
        loadFailed = false;
        if (message != null || clearStatus) {
            status = message == null ? Component.empty() : message;
            statusColor = color;
        }
        applyRecords(records);
    }

    /** Takes new records: keeps the selection, queues what is missing, and updates the rows if shown. */
    private void applyRecords(List<CatalogPublication> publications) {
        model.replace(publications);
        for (CatalogPublication publication : model.allPublications()) queueDetails(publication);
        requestPreview(model.selected());
        listChanged();
    }

    /**
     * Asks the catalog for every route of the linked account, so routes published from another
     * computer show here too. Only for a link that belongs to the account signed in now; a failure
     * keeps the local list and says so on the status line. A result that arrives while another
     * screen is on top still updates the list, which shows when this screen returns.
     */
    private void syncFromCatalog() {
        PublisherIdentity current = identity;
        if (current == null || !current.linked() || syncing) return;
        MinecraftSession.Account account = MinecraftClientSession.INSTANCE.current();
        if (current.ownerIdFor(account == null ? null : account.profileId()) == null) return;
        syncing = true;
        CompletableFuture<Integer> sync;
        try {
            sync = linker().syncAccountRoutes(current, null);
        } catch (RuntimeException failure) {
            sync = CompletableFuture.failedFuture(failure);
        }
        sync.whenComplete((changed, failure) -> runOnClient(() -> {
            syncing = false;
            if (failure != null) {
                if (status.getString().isBlank()) {
                    status = Component.translatable("waypointer.screen.published_routes.status.sync_failed");
                    statusColor = WARNING;
                }
                return;
            }
            if (changed != null && changed > 0) reloadRecords(null, statusColor, false, false);
        }));
    }

    private static String versionKey(CatalogPublication publication) {
        return publication.routeId() + "@" + publication.version();
    }

    /** One details request per route version, a few at a time, and only while this screen is shown. */
    private void queueDetails(CatalogPublication publication) {
        if (!detailsRequested.add(versionKey(publication))) return;
        detailQueue.add(publication);
        pumpDetails();
    }

    private void pumpDetails() {
        while (gate.active() && detailsInFlight < MAX_DETAIL_REQUESTS && !detailQueue.isEmpty()) {
            CatalogPublication publication = detailQueue.poll();
            String id = publication.routeId();
            long ticket = ++detailTicket;
            detailTickets.put(id, ticket);
            detailsInFlight++;
            CompletableFuture<CatalogRouteDetails> details;
            try {
                details = catalogClient.getRoute(id);
            } catch (RuntimeException failure) {
                details = CompletableFuture.failedFuture(failure);
            }
            details.whenComplete((loaded, failure) -> runOnClient(() -> {
                detailsInFlight--;
                if (failure == null && loaded != null && currentDetails(id, ticket)) {
                    summaries.put(id, loaded.summary());
                    detailText = null;
                }
                pumpDetails();
            }));
            checkLink(publication, details, ticket);
        }
    }

    /** Whether {@code ticket} is still the newest details request for the route. */
    private boolean currentDetails(String routeId, long ticket) {
        Long newest = detailTickets.get(routeId);
        return newest != null && newest == ticket;
    }

    /** The map preview is only fetched for the route on show; a failure is tried again when it is shown again. */
    private void requestPreview(CatalogPublication publication) {
        if (publication == null || !gate.active()) return;
        String key = versionKey(publication);
        if (previews.containsKey(key) || !previewsRequested.add(key)) return;
        previewFailures.remove(key);
        CompletableFuture<CatalogRoutePreviewData> preview;
        try {
            preview = catalogClient.getRoutePreview(publication.routeId());
        } catch (RuntimeException failure) {
            preview = CompletableFuture.failedFuture(failure);
        }
        preview.whenComplete((data, failure) -> runOnClient(() -> {
            if (failure == null && data != null) {
                previews.put(key, CatalogRoutePreview.of(data));
            } else {
                previewFailures.add(key);
                previewsRequested.remove(key);
            }
        }));
    }

    /** Forgets what was fetched for a route, so its next version or edit is fetched again. */
    /** A new version was published from another screen: fetch its details again. */
    void forgetPublished(String routeId) {
        forgetFetched(routeId);
    }

    private void forgetFetched(String routeId) {
        String prefix = routeId + "@";
        detailsRequested.removeIf(key -> key.startsWith(prefix));
        previewsRequested.removeIf(key -> key.startsWith(prefix));
        previews.keySet().removeIf(key -> key.startsWith(prefix));
        previewFailures.removeIf(key -> key.startsWith(prefix));
        detailTickets.remove(routeId);
        detailText = null;
    }

    /**
     * SAME when the local routes would publish what the catalog serves. Equal payload hashes settle
     * it at once; otherwise the served payload is decoded and compared with the local routes, since
     * the same routes can encode to different bytes (style key order changes per launch).
     */
    private void checkLink(CatalogPublication publication, CompletableFuture<CatalogRouteDetails> details,
                           long ticket) {
        List<WaypointGroup> sources = sources(publication);
        if (sources == null) {
            links.put(publication.routeId(), linkedIds(publication).isEmpty() ? LinkState.NOT_LINKED : LinkState.MISSING);
            return;
        }
        links.put(publication.routeId(), LinkState.UNKNOWN);
        // Routes are live client-thread objects: the worker compares copies taken here.
        List<WaypointGroup> snapshots = sources.stream().map(WaypointGroup::exportSnapshot).toList();
        CompletableFuture<String> served = details.handle((loaded, failure) ->
                failure == null && loaded != null ? loaded.payload() : null);
        CompletableFuture.supplyAsync(() -> CatalogProtocol.prepareCatalogPayload(snapshots),
                        CatalogWorker.executor())
                .thenCompose(prepared -> PublishedRouteComparison.sameBytes(
                        prepared.payloadSha256(), publication.payloadSha256())
                        ? CompletableFuture.completedFuture(LinkState.SAME)
                        : served.thenApplyAsync(payload -> linkState(
                                PublishedRouteComparison.compare(prepared.payload(), payload)),
                                CatalogWorker.executor())
                        .exceptionally(unverified -> LinkState.CHANGED))
                .whenComplete((state, failure) -> runOnClient(() -> {
                    if (!currentDetails(publication.routeId(), ticket)) return;
                    links.put(publication.routeId(), failure != null ? LinkState.NOT_LINKED : state);
                    detailText = null;
                    if (gate.active()) refreshButtons();
                }));
    }

    /** An unverifiable comparison keeps the state a hash mismatch always showed: changed. */
    static LinkState linkState(PublishedRouteComparison.Result result) {
        return result == PublishedRouteComparison.Result.SAME ? LinkState.SAME : LinkState.CHANGED;
    }

    private static List<String> linkedIds(CatalogPublication publication) {
        PublishedSources store = PublishedSources.active();
        return store == null ? List.of() : store.groups(publication.routeId());
    }

    private List<WaypointGroup> sources(CatalogPublication publication) {
        List<String> ids = linkedIds(publication);
        var manager = services.manager();
        if (ids.isEmpty()) return null;
        List<WaypointGroup> groups = new ArrayList<>(ids.size());
        for (String id : ids) {
            WaypointGroup group = manager.get(id);
            if (group == null) return null;
            groups.add(group);
        }
        return groups;
    }

    private LinkState link(CatalogPublication publication) {
        return publication == null ? LinkState.UNKNOWN : links.getOrDefault(publication.routeId(), LinkState.UNKNOWN);
    }

    private int visibleRows() {
        return Math.max(1, listH / ROW_H);
    }

    /**
     * The records or the search changed. Only the rows are swapped, so the search box keeps its
     * caret and focus; the whole screen is rebuilt only when the layout itself changes.
     */
    private void listChanged() {
        detailText = null;
        if (!gate.active()) return;
        if (wantsDetailOnly() != detailOnly) {
            rebuildWidgets();
            return;
        }
        String focusedRoute = getFocused() instanceof Row row ? row.publication.routeId() : null;
        boolean openRoutesFocused = openRoutesButton != null && getFocused() == openRoutesButton;
        for (AbstractWidget widget : listWidgets) removeWidget(widget);
        listWidgets.clear();
        openRoutesButton = null;
        addListWidgets();
        refreshHeader();
        refreshButtons();
        if (focusedRoute != null) {
            for (AbstractWidget widget : listWidgets) {
                if (widget instanceof Row row && row.publication.routeId().equals(focusedRoute)) {
                    setFocused(row);
                    break;
                }
            }
        } else if (openRoutesFocused && openRoutesButton != null) {
            setFocused(openRoutesButton);
        }
    }

    private void addListWidgets() {
        if (listH <= 0) return;
        if (!recordsPending && !loadFailed && model.publications().isEmpty() && model.query().isBlank()) {
            Component label = Component.translatable("waypointer.screen.published_routes.action.open_routes");
            int w = GuiTokens.iconButtonWidth(font, label, Icons.Icon.ROUTE);
            openRoutesButton = styledButton(listX + (listW - w) / 2, emptyStateLayout()[2], w, BTN_H,
                    label, button -> openRoutes(), null, Icons.Icon.ROUTE);
            addListWidget(openRoutesButton);
        }
        List<CatalogPublication> rows = model.publications();
        scroll.setBounds(visibleRows(), rows.size());
        for (int row = 0; row < visibleRows(); row++) {
            int index = scroll.offset() + row;
            if (index >= rows.size()) break;
            CatalogPublication publication = rows.get(index);
            boolean selected = publication.routeId().equals(model.selectedRouteId());
            boolean nextSelected = index + 1 < rows.size()
                    && rows.get(index + 1).routeId().equals(model.selectedRouteId());
            addListWidget(new Row(listX, listY + row * ROW_H, listW, ROW_H, publication,
                    selected, !selected && !nextSelected));
        }
    }

    private void addListWidget(AbstractWidget widget) {
        widget.setTabOrderGroup(TAB_LIST);
        listWidgets.add(widget);
        addRenderableWidget(widget);
    }

    /** Translated row text, built once per layout rather than once per row per frame. */
    private record RowLabels(String otherDevice, String changed, String publicLabel, String unlistedLabel) {
        static RowLabels create() {
            return new RowLabels(
                    Component.translatable("waypointer.screen.published_routes.other_device_short").getString(),
                    Component.translatable("waypointer.screen.published_routes.link.changed_short").getString(),
                    Component.translatable("waypointer.screen.route_publish.visibility.public").getString(),
                    Component.translatable("waypointer.screen.route_publish.visibility.unlisted").getString());
        }

        String visibility(CatalogPublication publication) {
            return publication.visibility() == CatalogPublishRequest.Visibility.PUBLIC ? publicLabel : unlistedLabel;
        }
    }

    private final class Row extends AbstractButton {
        private final CatalogPublication publication;
        private final boolean selected;
        private final boolean divider;
        private final String zone;
        private final String version;

        Row(int x, int y, int w, int h, CatalogPublication publication, boolean selected, boolean divider) {
            super(x, y, w, h, Component.literal(publication.title()));
            this.publication = publication;
            this.selected = selected;
            this.divider = divider;
            this.zone = Zone.fromId(publication.zoneId()).displayName();
            this.version = Component.translatable("waypointer.screen.published_routes.version",
                    publication.version()).getString();
        }

        @Override
        public void onPress(InputWithModifiers input) {
            select(publication.routeId());
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int x1 = getX(), y1 = getY(), x2 = x1 + getWidth(), y2 = y1 + getHeight();
            int background = selected ? SELECTED : isHoveredOrFocused() ? HOVER : 0;
            if (background != 0) g.fill(x1, y1, x2, y2, background);
            if (divider) g.fill(x1 + GAP, y2 - 1, x2 - GAP, y2, BORDER);
            if (selected) g.fill(x1, y1, x1 + 2, y2, ACCENT);
            Font font = Minecraft.getInstance().font;
            RouteIcons.slotted(g, iconFor(publication), x1 + GAP, y1 + (getHeight() - ICON_SLOT) / 2, ICON_SLOT, 16);
            int textX = x1 + GAP + ICON_SLOT + GAP, right = x2 - GAP;

            int chipsW = 0;
            LinkState link = link(publication);
            if (link == LinkState.CHANGED) {
                chipsW = GuiTokens.chipWidth(font, rowLabels.changed()) + GAP;
                GuiTokens.drawChip(g, font, rowLabels.changed(), right - chipsW + GAP, y1 + 4, WARNING);
            } else if (publication.fromAnotherDevice()) {
                chipsW = GuiTokens.chipWidth(font, rowLabels.otherDevice()) + GAP;
                GuiTokens.drawChip(g, font, rowLabels.otherDevice(), right - chipsW + GAP, y1 + 4, TEXT_DIM);
            }
            g.text(font, TextFit.ellipsize(font, publication.title(), Math.max(20, right - chipsW - textX)),
                    textX, y1 + 6, TEXT, false);

            CatalogRouteSummary live = summaries.get(publication.routeId());
            String facts = live == null ? version
                    : version + FACT_SEPARATOR + RouteCatalogScreen.installCount(live.downloads()).getString();
            int factsW = font.width(facts);
            g.text(font, facts, right - factsW, y1 + 18, TEXT_MUTED, false);
            String visibility = rowLabels.visibility(publication);
            int chipW = GuiTokens.chipWidth(font, visibility);
            int zoneRoom = right - factsW - GAP - textX - chipW - GAP_TIGHT;
            String shownZone = TextFit.ellipsize(font, zone, Math.max(20, zoneRoom));
            g.text(font, shownZone, textX, y1 + 18, ACCENT, false);
            if (zoneRoom >= font.width(shownZone)) {
                GuiTokens.drawChip(g, font, visibility, textX + font.width(shownZone) + GAP_TIGHT, y1 + 16,
                        visibilityColor(publication));
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private void select(String routeId) {
        boolean changed = model.select(routeId);
        if (!wide) {
            showingDetail = true;
            if (changed) status = Component.empty();
            rebuildWidgets();
            return;
        }
        if (!changed) return;
        status = Component.empty();
        requestPreview(model.selected());
        listChanged();
    }

    private static String iconFor(CatalogPublication publication, CatalogRouteSummary live) {
        return live != null ? live.displayIcon() : RouteIcon.display("", publication.zoneId());
    }

    private String iconFor(CatalogPublication publication) {
        return iconFor(publication, summaries.get(publication.routeId()));
    }

    private static int visibilityColor(CatalogPublication publication) {
        return publication.visibility() == CatalogPublishRequest.Visibility.PUBLIC ? ACCENT : TEXT_DIM;
    }

    private String publishLabelKey() {
        LinkState state = link(model.selected());
        return state == LinkState.NOT_LINKED || state == LinkState.MISSING
                ? "waypointer.screen.published_routes.action.choose_routes"
                : "waypointer.screen.published_routes.action.publish_changes";
    }

    private Component publishLabel() {
        return Component.translatable(publishLabelKey());
    }

    private void refreshButtons() {
        CatalogPublication selected = model.selected();
        PublishedRoutesUiState.Actions actions = PublishedRoutesUiState.actions(
                selected != null, identity != null, busy, link(selected));
        if (copyButton == null) return;
        copyButton.active = actions.copy();
        editButton.active = actions.edit();
        deleteButton.active = actions.delete();
        String labelKey = publishLabelKey();
        if (!labelKey.equals(publishLabelKey)) {
            publishLabelKey = labelKey;
            publishButton.setMessage(GuiTokens.colored(Component.translatable(labelKey), ACCENT));
        }
        publishButton.active = actions.publish();
        searchBox.active = !busy;
    }

    /** Who these routes belong to, with the count when there is room for both. */
    private void refreshHeader() {
        int count = model.allPublications().size();
        String countText = Component.translatable(count == 1
                ? "waypointer.screen.published_routes.count.one"
                : "waypointer.screen.published_routes.count.many", count).getString();
        String account = RoutePublishScreen.accountLine(identity, MinecraftClientSession.INSTANCE.current())
                .getString();
        String text = count == 0 ? account : countText + FACT_SEPARATOR + account;
        int headerRoom = Math.max(0, contentW - font.width(getTitle()) - GAP_SECTION);
        if (font.width(text) > headerRoom) text = count == 0 ? account : countText;
        header = TextFit.ellipsize(font, text, headerRoom);
    }

    private void copyCode() {
        CatalogPublication selected = model.selected();
        if (selected == null) return;
        boolean copied = SafeClipboard.set(UniversalShareCodec.encodeCatalogReference(selected.routeId()));
        status = Component.translatable(copied
                ? "waypointer.screen.published_routes.status.copied_code"
                : "waypointer.common.copy_failed");
        statusColor = copied ? SUCCESS : DANGER;
    }

    private void editSelected() {
        CatalogPublication selected = model.selected();
        if (selected == null || identity == null || busy) return;
        MinecraftCompat.setScreen(minecraft, new PublishedRouteEditScreen(
                this, services, catalogClient, identity, publicationRegistry, selected));
    }

    private void publishOrChoose() {
        CatalogPublication selected = model.selected();
        if (selected == null || identity == null || busy) return;
        LinkState state = link(selected);
        if (state == LinkState.NOT_LINKED || state == LinkState.MISSING) {
            PublishedRouteEditScreen edit = new PublishedRouteEditScreen(
                    this, services, catalogClient, identity, publicationRegistry, selected);
            new RouteReuploadScreen(edit, services, catalogClient, identity,
                    publicationRegistry, selected).openPicker(minecraft);
            return;
        }
        if (state != LinkState.CHANGED) return;
        List<WaypointGroup> sources = sources(selected);
        if (sources == null) return;
        ConfirmDialogScreen.ask(this,
                Component.translatable("waypointer.screen.published_routes.confirm_update.title"),
                Component.translatable("waypointer.screen.published_routes.confirm_update.message",
                        selected.title(), selected.version() + 1),
                Component.translatable("waypointer.screen.published_routes.action.publish_changes"),
                Icons.Icon.UPLOAD, false, () -> publishChanges(selected, sources));
    }

    private void publishChanges(CatalogPublication publication, List<WaypointGroup> sources) {
        if (identity == null) return;
        List<WaypointGroup> snapshots = sources.stream().map(WaypointGroup::exportSnapshot).toList();
        String zoneId = RouteReuploadScreen.zoneIdFor(snapshots);
        PublisherIdentity signer = identity;
        MinecraftAccountLinker accountLinker = linker();
        MinecraftCompat.setScreen(minecraft, new CatalogUpdateProgressScreen(this, this, publication,
                "publish changes",
                (progress, bodySent) -> CompletableFuture.supplyAsync(
                                () -> CatalogProtocol.prepareCatalogPayload(snapshots), CatalogWorker.executor())
                        .thenCompose(prepared -> CatalogPublicationManager.update(catalogClient,
                                accountLinker, signer, publicationRegistry, publication,
                                CatalogRouteUpdate.replacePayload(prepared.payload(), zoneId),
                                prepared.payloadSha256(), progress, bodySent)),
                updated -> forgetFetched(publication.routeId())));
    }

    private void confirmDelete() {
        CatalogPublication selected = model.selected();
        if (selected == null || identity == null || busy) return;
        ConfirmDialogScreen.ask(this,
                Component.translatable("waypointer.screen.published_routes.confirm.title"),
                Component.translatable("waypointer.screen.published_routes.confirm.message", selected.title()),
                Component.translatable("waypointer.screen.published_routes.action.delete"),
                Icons.Icon.TRASH, true, () -> delete(selected));
    }

    private void delete(CatalogPublication selected) {
        busy = true;
        status = Component.translatable("waypointer.screen.published_routes.status.deleting");
        statusColor = TEXT_DIM;
        refreshButtons();
        CatalogPublicationManager.delete(catalogClient, linker(), identity, publicationRegistry, selected,
                        active -> runOnClient(() -> {
                            if (!busy) return;
                            status = Component.translatable(active
                                    ? "waypointer.screen.route_publish.status.verifying"
                                    : "waypointer.screen.published_routes.status.deleting");
                        }))
                .whenComplete((ignored, failure) -> runOnClient(() -> {
                    busy = false;
                    if (failure != null) {
                        status = friendlyDeleteFailure(failure);
                        statusColor = DANGER;
                        if (gate.active()) refreshButtons();
                        return;
                    }
                    PublishedSources store = PublishedSources.active();
                    if (store != null) store.forget(selected.routeId());
                    links.remove(selected.routeId());
                    forgetFetched(selected.routeId());
                    if (gate.active()) refreshButtons();
                    refreshFromRegistry(Component.translatable(
                            "waypointer.screen.published_routes.status.deleted"), SUCCESS);
                }));
    }

    /**
     * Re-reads the records after a change made from this screen or one it opened, then asks the
     * catalog for routes from other devices. A null message clears the status line.
     */
    void refreshFromRegistry(Component message, int color) {
        reloadRecords(message, color, true, true);
    }

    private static Component friendlyDeleteFailure(Throwable failure) {
        Throwable cause = CatalogErrors.unwrap(failure);
        if (cause instanceof MinecraftLinkException) return RoutePublishScreen.friendlyFailure(cause);
        if (cause instanceof CatalogApiException api && api.kind() == CatalogApiException.Kind.RATE_LIMITED) {
            return Component.translatable("waypointer.screen.published_routes.status.rate_limited");
        }
        return Component.translatable("waypointer.screen.published_routes.status.delete_failed");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        int titleY = searchBox.getY() - BTN_H - GAP;
        g.text(font, getTitle(), contentX, GuiTokens.opticalTextY(titleY, BTN_H), TEXT, false);
        g.text(font, header, contentX + contentW - font.width(header), GuiTokens.opticalTextY(titleY, BTN_H),
                TEXT_MUTED, false);

        if (listH > 0) {
            g.fill(listX, listY, listX + listW, listY + listH, SURFACE_SUBTLE);
            renderListState(g);
        }
        CatalogRoutePreview.Point hovered = null;
        if (detailW > 0) {
            g.fill(detailX, detailY, detailX + detailW, detailY + detailH, SURFACE_SUBTLE);
            hovered = renderDetails(g, model.selected(), mouseX, mouseY);
        }
        if (!status.getString().isBlank()) {
            g.text(font, TextFit.ellipsize(font, status.getString(), contentW), contentX, statusY, statusColor, false);
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
        // Over the rows: they are widgets, and their text stops short of the bar.
        if (listH > 0) {
            scroll.drawBar(g, listX + listW - 1, listY + 2, listH - 4, scroll.overBar(mouseX, mouseY));
        }
        if (hovered != null) {
            g.setTooltipForNextFrame(font, CatalogRoutePreview.tooltip(hovered).stream()
                    .map(Component::getVisualOrderText).toList(), mouseX, mouseY);
        }
    }

    private void renderListState(GuiGraphicsExtractor g) {
        if (!model.publications().isEmpty()) return;
        int x2 = listX + listW, y2 = listY + listH;
        if (recordsPending) {
            GuiTokens.drawPlaceholder(g, font, listX, listY, x2, y2, Icons.Icon.CLOCK,
                    Component.translatable("waypointer.screen.published_routes.status.loading"), TEXT_MUTED);
        } else if (loadFailed) {
            GuiTokens.drawPlaceholder(g, font, listX, listY, x2, y2, Icons.Icon.WARNING,
                    Component.translatable("waypointer.screen.published_routes.status.load_failed"), DANGER);
        } else if (!model.query().isBlank()) {
            GuiTokens.drawPlaceholder(g, font, listX, listY, x2, y2, Icons.Icon.SEARCH,
                    Component.translatable("waypointer.screen.published_routes.status.no_matches"), TEXT_DIM);
        } else {
            int[] block = emptyStateLayout();
            GuiTokens.drawPlaceholder(g, font, listX, listY, x2, y2, null, null, TEXT_DIM);
            int scale = block[3];
            if (block[0] >= 0) {
                Icons.drawScaled(g, Icons.Icon.UPLOAD, listX + (listW - Icons.SIZE * scale) / 2, block[0], scale,
                        Theme.withAlpha(TEXT_DIM, 0xC0));
            }
            drawCenteredLine(g, Component.translatable("waypointer.screen.published_routes.status.none_yet"),
                    block[1], TEXT_DIM);
            drawCenteredLine(g, Component.translatable("waypointer.screen.published_routes.status.none_yet_hint"),
                    block[1] + LINE_H, TEXT_MUTED);
        }
    }

    /** Icon top, first text line, button top and icon scale for the "nothing published yet" state. */
    private int[] emptyStateLayout() {
        int scale = listH >= 120 ? 2 : 1;
        boolean icon = listH >= Icons.SIZE * scale + LINE_H * 2 + BTN_H + GAP * 3;
        int iconH = icon ? Icons.SIZE * scale + GAP : 0;
        int blockH = iconH + LINE_H * 2 + GAP + BTN_H;
        int top = listY + Math.max(GAP_TIGHT, (listH - blockH) / 2);
        return new int[]{icon ? top : -1000, top + iconH, top + iconH + LINE_H * 2 + GAP, scale};
    }

    private void drawCenteredLine(GuiGraphicsExtractor g, Component text, int y, int color) {
        String shown = TextFit.ellipsize(font, text.getString(), listW - GAP * 2);
        g.text(font, shown, listX + (listW - font.width(shown)) / 2, y, color, false);
    }

    /** The detail pane's text for one route at one width, rebuilt only when its inputs change. */
    private record DetailText(String routeId, int version, int width, CatalogRouteSummary live, LinkState link,
                              String zone, String visibility, String versionLabel, String factLine,
                              int ageStart, String exactTime, Notice notice,
                              List<FormattedCharSequence> descriptionLines, boolean descriptionEmpty) {
        boolean matches(CatalogPublication publication, int width, CatalogRouteSummary live, LinkState link) {
            return routeId.equals(publication.routeId()) && version == publication.version()
                    && this.width == width && this.live == live && this.link == link;
        }
    }

    private DetailText detailText(CatalogPublication publication, int width, int available) {
        CatalogRouteSummary live = summaries.get(publication.routeId());
        LinkState state = link(publication);
        if (detailText != null && detailText.matches(publication, width, live, state)) return detailText;

        String zone = TextFit.ellipsize(font, Zone.fromId(publication.zoneId()).displayName(), available / 2);
        String versionLabel = Component.translatable("waypointer.screen.published_routes.version",
                publication.version()).getString();
        List<String> facts = new ArrayList<>();
        if (live != null) {
            facts.add(RouteCatalogScreen.waypointCount(live.waypointCount()).getString());
            facts.add(RouteCatalogScreen.installCount(live.downloads()).getString());
        }
        String when = live != null && !live.updatedAt().isBlank() ? live.updatedAt() : publication.serverCreatedAt();
        Component age = RouteCatalogScreen.ageLabel(when);
        if (age != null) facts.add(age.getString());
        String factLine = String.join(FACT_SEPARATOR, facts);
        int ageStart = age == null || font.width(factLine) > available ? -1
                : font.width(factLine) - font.width(age.getString());
        String description = publication.description().strip();
        List<FormattedCharSequence> lines = font.split(Component.literal(description.isEmpty()
                ? Component.translatable("waypointer.screen.route_catalog.description.empty").getString()
                : description), width);
        detailText = new DetailText(publication.routeId(), publication.version(), width, live, state, zone,
                rowLabels.visibility(publication), versionLabel, factLine, ageStart,
                ageStart < 0 ? null : RouteCatalogScreen.exactTime(when), notice(publication, state),
                lines, description.isEmpty());
        return detailText;
    }

    private CatalogRoutePreview.Point renderDetails(GuiGraphicsExtractor g, CatalogPublication publication,
                                                    int mouseX, int mouseY) {
        int pad = GAP + 2;
        int left = detailX + pad, right = detailX + detailW - pad;
        int bottom = detailY + detailH - pad;
        if (publication == null) {
            if (!recordsPending && model.publications().isEmpty()) return null;
            GuiTokens.drawPlaceholder(g, font, detailX, detailY, detailX + detailW, detailY + detailH,
                    Icons.Icon.ROUTE, Component.translatable(recordsPending
                            ? "waypointer.screen.published_routes.status.loading"
                            : "waypointer.screen.route_catalog.details.select"), TEXT_DIM);
            return null;
        }
        int y = detailY + pad;
        int x = left + DETAIL_ICON + GAP;
        int available = Math.max(20, right - x);
        int width = right - left;
        DetailText text = detailText(publication, width, available);
        RouteIcons.slotted(g, iconFor(publication, text.live()), left, y - 1, DETAIL_ICON, 32);
        g.text(font, TextFit.boldEllipsized(font, publication.title(), available), x, y, TEXT, false);
        y += LINE_H + 2;

        g.text(font, text.zone(), x, y + 2, ACCENT, false);
        int chipX = x + font.width(text.zone()) + GAP;
        chipX += GuiTokens.drawChip(g, font, text.visibility(), chipX, y, visibilityColor(publication)) + GAP_TIGHT;
        if (chipX + GuiTokens.chipWidth(font, text.versionLabel()) <= right) {
            GuiTokens.drawChip(g, font, text.versionLabel(), chipX, y, TEXT_MUTED);
        }
        y += LINE_H + 2;

        g.text(font, TextFit.ellipsize(font, text.factLine(), available), x, y + 1, TEXT_MUTED, false);
        if (text.exactTime() != null && mouseY >= y && mouseY < y + Theme.LINE_H
                && mouseX >= x + text.ageStart() && mouseX < x + font.width(text.factLine())) {
            g.setTooltipForNextFrame(font, Component.translatable(
                    "waypointer.screen.route_catalog.updated_at", text.exactTime()), mouseX, mouseY);
        }
        y = Math.max(y + LINE_H, detailY + pad + DETAIL_ICON) + GAP;

        Notice notice = text.notice();
        int noticeH = notice.height() + GAP;
        int descriptionH = LINE_H + 2 + Math.min(text.descriptionLines().size(), 6) * LINE_H;
        int mapH = MathUtil.clamp(bottom - y - noticeH - descriptionH - GAP, 0, 260);
        CatalogRoutePreview.Point hovered = null;
        if (mapH >= 48) {
            String key = versionKey(publication);
            CatalogRoutePreview preview = previews.get(key);
            if (preview != null) {
                hovered = preview.render(g, font, left, y, right, y + mapH, mouseX, mouseY);
            } else {
                CatalogRoutePreview.drawPlaceholder(g, font, left, y, right, y + mapH, previewFailures.contains(key));
            }
            y += mapH + GAP;
        }
        if (y + noticeH - GAP <= bottom) {
            notice.draw(g, font, left, y, width);
            y += noticeH;
        }
        if (y + LINE_H * 2 <= bottom) {
            g.text(font, Component.translatable("waypointer.screen.route_publish.field.description"),
                    left, y, TEXT_MUTED, false);
            y += LINE_H + 2;
            int color = text.descriptionEmpty() ? TEXT_MUTED : TEXT_DIM;
            for (FormattedCharSequence line : text.descriptionLines()) {
                if (y + LINE_H > bottom) break;
                g.text(font, line, left, y, color, false);
                y += LINE_H;
            }
        }
        return hovered;
    }

    /** The link between the published route and the player's copy, with what it means for Publish changes. */
    private record Notice(Icons.Icon icon, Component text, int color, int height) {
        static Notice of(Font font, int width, Icons.Icon icon, Component text, int color) {
            int lines = Math.min(3, font.split(text, Math.max(10, width - GAP * 2 - Icons.SIZE - GAP_TIGHT)).size());
            return new Notice(icon, text, color,
                    Math.max(Icons.SIZE + GAP_TIGHT * 2, lines * Theme.LINE_H + GAP_TIGHT * 2 + 1));
        }

        void draw(GuiGraphicsExtractor g, Font font, int x, int y, int width) {
            GuiTokens.drawNotice(g, font, x, y, width, icon, text, color, 3);
        }
    }

    private Notice notice(CatalogPublication publication, LinkState state) {
        int width = detailW - (GAP + 2) * 2;
        List<WaypointGroup> sources = sources(publication);
        String names = sources == null ? "" : String.join(", ", sources.stream().map(WaypointGroup::name).toList());
        return switch (PublishedRoutesUiState.notice(state)) {
            case CHECKING -> Notice.of(font, width, Icons.Icon.CLOCK, Component.translatable(
                    "waypointer.screen.published_routes.link.checking"), TEXT_MUTED);
            case SAME -> Notice.of(font, width, Icons.Icon.CHECK,
                    Component.translatable("waypointer.screen.published_routes.link.same", names), SUCCESS);
            case CHANGED -> Notice.of(font, width, Icons.Icon.WARNING, names.isEmpty()
                    ? Component.translatable("waypointer.screen.published_routes.link.changed_notice")
                    : Component.translatable("waypointer.screen.published_routes.link.changed_notice_from", names),
                    WARNING);
            case MISSING -> Notice.of(font, width, Icons.Icon.INFO,
                    Component.translatable("waypointer.screen.published_routes.link.missing"), TEXT_DIM);
            case NOT_LINKED -> Notice.of(font, width, Icons.Icon.INFO, Component.translatable(
                    publication.fromAnotherDevice()
                            ? "waypointer.screen.published_routes.link.other_device"
                            : "waypointer.screen.published_routes.link.none"), TEXT_DIM);
        };
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (listH > 0 && event.button() == InputCompat.MOUSE_BUTTON_LEFT) {
            int before = scroll.offset();
            if (scroll.pressBar(event.x(), event.y())) {
                if (scroll.offset() != before) listChanged();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        int before = scroll.offset();
        if (scroll.dragBar(event.y())) {
            // The rows are widgets for the rows in view, so a new offset swaps them, as the wheel does.
            if (scroll.offset() != before) listChanged();
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (scroll.releaseBar()) return true;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            if (scroll.scroll(vertical, 1)) listChanged();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void onClose() {
        if (busy) return;
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        gate.deactivate();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void runOnClient(Runnable action) {
        Minecraft.getInstance().execute(action);
    }

    private record Loaded(PublisherIdentity identity, List<CatalogPublication> publications) {}
}
