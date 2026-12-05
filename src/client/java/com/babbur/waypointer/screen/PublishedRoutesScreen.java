package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublicationManager;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.CatalogRouteUpdate;
import com.babbur.waypointer.catalog.MinecraftAccountLinker;
import com.babbur.waypointer.catalog.MinecraftAccountAutoLink;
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
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.RouteIcon;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static com.babbur.waypointer.screen.GuiTokens.*;

public final class PublishedRoutesScreen extends Screen {
    private static final int PANEL_MARGIN = 12;
    private static final int ROW_H = CatalogRouteRowButton.HEIGHT;
    private static final int WIDE_BREAKPOINT = 420;
    private static final int LINE_H = 11;
    private static final int ICON_SLOT = CatalogRouteRowButton.ICON_SLOT;
    private static final int DETAIL_ICON = 36;
    private static final int TIGHT_FOOTER_ICON_W = BTN_H + 4;

    enum LinkState { UNKNOWN, NOT_LINKED, MISSING, SAME, CHANGED }

    private final Screen parent;
    private final RouteCatalogClient catalogClient;
    private final PublisherIdentityStore identityStore;
    private final CatalogPublicationRegistry publicationRegistry;

    private final PublishedRoutesModel model = new PublishedRoutesModel();
    private final Map<String, CatalogRouteSummary> summaries = new HashMap<>();
    private final Map<String, CatalogRoutePreview> previews = new HashMap<>();
    private final Set<String> previewFailures = new HashSet<>();
    private final Set<String> requested = new HashSet<>();
    private final Map<String, LinkState> links = new HashMap<>();
    private PublisherIdentity identity;
    private MinecraftAccountLinker linker;
    private boolean syncing;
    private boolean syncedWhileHidden;
    private boolean loading = true;
    private boolean recordsPending = true;
    private boolean loadFailed;
    private boolean showingDetail;
    private boolean wide;
    private boolean busy;
    private boolean screenActive;
    private Component status = Component.empty();
    private int statusColor = TEXT_DIM;
    private int scroll;

    private EditBox searchBox;
    private Button copyButton;
    private Button editButton;
    private Button publishButton;
    private Button deleteButton;
    private Button openRoutesButton;
    private int panelX, panelY, panelW, panelH, contentX, contentW;
    private int listX, listY, listW, listH, detailX, detailY, detailW, detailH;
    private int statusY;

    PublishedRoutesScreen(Screen parent, RouteCatalogClient catalogClient,
                          PublisherIdentityStore identityStore, CatalogPublicationRegistry publicationRegistry) {
        super(Component.translatable("waypointer.screen.published_routes.title"));
        this.parent = parent;
        this.catalogClient = catalogClient;
        this.identityStore = identityStore;
        this.publicationRegistry = publicationRegistry;
        model.setRowsPerPage(1000);
    }

    static void open(Screen parent, RouteCatalogClient catalogClient,
                     PublisherIdentityStore identityStore, CatalogPublicationRegistry publicationRegistry) {
        MinecraftAccountAutoLink.onPublishingScreenOpened();
        MinecraftCompat.setScreen(Minecraft.getInstance(), new PublishedRoutesScreen(
                parent, catalogClient, identityStore, publicationRegistry));
    }

    @Override
    protected void init() {
        screenActive = true;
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
        searchBox.setResponder(query -> {
            model.setQuery(query);
            scroll = 0;
            int caret = searchBox.getCursorPosition();
            rebuildWidgets();
            setFocused(searchBox);
            searchBox.setCursorPosition(caret);
            searchBox.setHighlightPos(caret);
        });
        addRenderableWidget(searchBox);

        int footerY = panelY + panelH - pad - BTN_H;
        statusY = footerY - 12;
        int bodyY = toolbarY + BTN_H + GAP;
        int bodyH = Math.max(40, statusY - GAP_TIGHT - bodyY);
        wide = contentW >= WIDE_BREAKPOINT;
        if (wide) showingDetail = false;
        boolean detailOnly = !wide && showingDetail && model.selected() != null;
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
        openRoutesButton = null;
        if (listH > 0 && !recordsPending && !loadFailed && model.publications().isEmpty()
                && model.query().isBlank()) {
            Component label = Component.translatable("waypointer.screen.published_routes.action.open_routes");
            int w = GuiTokens.iconButtonWidth(font, label, Icons.Icon.ROUTE);
            openRoutesButton = styledButton(listX + (listW - w) / 2, emptyStateLayout()[2], w, BTN_H,
                    label, button -> openRoutes(), null, Icons.Icon.ROUTE);
            addRenderableWidget(openRoutesButton);
        }

        if (listH > 0) addRows();
        refreshButtons();
        if (loading) loadRecords();
        if (syncedWhileHidden) {
            syncedWhileHidden = false;
            reloadModel();
        }
    }

    /**
     * Back and the destructive Delete sit on the left, apart from the everyday actions on the
     * right; buttons drop their icons, then their labels, before anything is clipped.
     */
    private void buildFooter(int footerY) {
        boolean detailOnly = !wide && showingDetail;
        addRenderableWidget(styledButton(contentX, footerY, GuiTokens.iconButtonWidth(font,
                        Component.translatable("gui.back"), Icons.Icon.ARROW_LEFT), BTN_H,
                Component.translatable("gui.back"), button -> onBack(), null, Icons.Icon.ARROW_LEFT));
        Component delete = Component.translatable("waypointer.screen.published_routes.action.delete");
        Component copy = Component.translatable("waypointer.screen.published_routes.action.copy_code");
        Component edit = Component.translatable("waypointer.screen.published_routes.action.edit");
        Component publish = publishLabel();
        int backW = GuiTokens.iconButtonWidth(font, Component.translatable("gui.back"), Icons.Icon.ARROW_LEFT);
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
        for (Button button : new Button[]{deleteButton, copyButton, editButton}) {
            if (iconOnly) {
                ((GuiTokens.StyledButton) button).setIconOnly(true);
                button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(button.getMessage()));
            }
            addRenderableWidget(button);
        }
        addRenderableWidget(publishButton);
        boolean actions = wide || detailOnly;
        deleteButton.visible = actions;
        copyButton.visible = actions;
        editButton.visible = actions;
        publishButton.visible = actions;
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
        var manager = WaypointerClient.manager();
        if (manager == null) return;
        MinecraftCompat.setScreen(minecraft, new WaypointerScreen(manager, WaypointerClient.config()));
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
     * is active again.
     */
    private List<CatalogPublication> ownRecords(PublisherIdentity loaded) {
        MinecraftSession.Account account = MinecraftClientSession.INSTANCE.current();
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
        loading = false;
        CompletableFuture.supplyAsync(() -> {
            if (!Files.isRegularFile(identityStore.file(), LinkOption.NOFOLLOW_LINKS)) {
                return new Loaded(null, List.<CatalogPublication>of());
            }
            PublisherIdentity loadedIdentity = identityStore.load();
            return new Loaded(loadedIdentity, ownRecords(loadedIdentity));
        }).whenComplete((loaded, failure) -> runOnClient(() -> {
            if (!screenActive) return;
            recordsPending = false;
            if (failure != null) {
                loadFailed = true;
                status = Component.translatable("waypointer.screen.published_routes.status.load_failed");
                statusColor = DANGER;
            } else {
                identity = loaded.identity();
                model.replace(loaded.publications());
                if (model.selected() == null && !model.publications().isEmpty()) {
                    model.select(model.publications().getFirst().routeId());
                }
                for (CatalogPublication publication : model.publications()) fetch(publication);
                syncFromCatalog();
            }
            rebuildWidgets();
        }));
    }

    /**
     * Asks the catalog for every route of the linked account, so routes published from another
     * computer show here too. Only for a link that belongs to the account signed in now; a failure
     * keeps the local list and says so on the status line.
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
            if (!screenActive) {
                // A child screen is on top; the list is re-read when this one is shown again.
                if (failure == null && changed != null && changed > 0) syncedWhileHidden = true;
                return;
            }
            if (failure != null) {
                if (status.getString().isBlank()) {
                    status = Component.translatable("waypointer.screen.published_routes.status.sync_failed");
                    statusColor = WARNING;
                }
                return;
            }
            if (changed != null && changed > 0) reloadModel();
        }));
    }

    /** Re-reads the records after the catalog sync, keeping the selection and status line. */
    private void reloadModel() {
        identity = linker().latest(identity);
        String selected = model.selectedRouteId();
        try {
            model.replace(ownRecords(identity));
        } catch (RuntimeException failure) {
            return;
        }
        if (selected != null) model.select(selected);
        if (model.selected() == null && !model.publications().isEmpty()) {
            model.select(model.publications().getFirst().routeId());
        }
        for (CatalogPublication publication : model.publications()) fetch(publication);
        rebuildWidgets();
    }

    private void fetch(CatalogPublication publication) {
        String id = publication.routeId();
        if (!requested.add(id)) return;
        previewFailures.remove(id);
        CompletableFuture<CatalogRouteDetails> details = catalogClient.getRoute(id);
        details.whenComplete((loaded, failure) -> runOnClient(() -> {
            if (failure == null && loaded != null) summaries.put(id, loaded.summary());
        }));
        catalogClient.getRoutePreview(id).whenComplete((data, failure) -> runOnClient(() -> {
            if (failure == null && data != null) {
                previews.put(id, CatalogRoutePreview.of(data));
            } else {
                previewFailures.add(id);
            }
        }));
        checkLink(publication, details);
    }

    /**
     * SAME when the local routes would publish what the catalog serves. Equal payload hashes settle
     * it at once; otherwise the served payload is decoded and compared with the local routes, since
     * the same routes can encode to different bytes (style key order changes per launch).
     */
    private void checkLink(CatalogPublication publication, CompletableFuture<CatalogRouteDetails> details) {
        List<WaypointGroup> sources = sources(publication);
        if (sources == null) {
            links.put(publication.routeId(), linkedIds(publication).isEmpty() ? LinkState.NOT_LINKED : LinkState.MISSING);
            return;
        }
        links.put(publication.routeId(), LinkState.UNKNOWN);
        List<WaypointGroup> snapshots = sources.stream().map(WaypointGroup::exportSnapshot).toList();
        CompletableFuture<String> served = details.handle((loaded, failure) ->
                failure == null && loaded != null ? loaded.payload() : null);
        CompletableFuture.supplyAsync(() -> CatalogProtocol.prepareCatalogPayload(snapshots))
                .thenCompose(prepared -> PublishedRouteComparison.sameBytes(
                        prepared.payloadSha256(), publication.payloadSha256())
                        ? CompletableFuture.completedFuture(LinkState.SAME)
                        : served.thenApplyAsync(payload -> linkState(
                                PublishedRouteComparison.compare(prepared.payload(), payload)))
                        .exceptionally(unverified -> LinkState.CHANGED))
                .whenComplete((state, failure) -> runOnClient(() -> {
                    links.put(publication.routeId(), failure != null ? LinkState.NOT_LINKED : state);
                    refreshButtons();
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

    private static List<WaypointGroup> sources(CatalogPublication publication) {
        List<String> ids = linkedIds(publication);
        var manager = WaypointerClient.manager();
        if (ids.isEmpty() || manager == null) return null;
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

    private void addRows() {
        List<CatalogPublication> rows = model.publications();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows())));
        for (int row = 0; row < visibleRows(); row++) {
            int index = scroll + row;
            if (index >= rows.size()) break;
            CatalogPublication publication = rows.get(index);
            boolean selected = publication.routeId().equals(model.selectedRouteId());
            boolean nextSelected = index + 1 < rows.size()
                    && rows.get(index + 1).routeId().equals(model.selectedRouteId());
            addRenderableWidget(new Row(listX, listY + row * ROW_H, listW, ROW_H, publication,
                    selected, !selected && !nextSelected));
        }
    }

    private final class Row extends AbstractButton {
        private final CatalogPublication publication;
        private final boolean selected;
        private final boolean divider;

        Row(int x, int y, int w, int h, CatalogPublication publication, boolean selected, boolean divider) {
            super(x, y, w, h, Component.literal(publication.title()));
            this.publication = publication;
            this.selected = selected;
            this.divider = divider;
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
            if (publication.fromAnotherDevice() && link(publication) != LinkState.CHANGED) {
                String other = Component.translatable(
                        "waypointer.screen.published_routes.other_device_short").getString();
                chipsW = GuiTokens.chipWidth(font, other) + GAP;
                GuiTokens.drawChip(g, font, other, right - chipsW + GAP, y1 + 4, TEXT_DIM);
            }
            if (link(publication) == LinkState.CHANGED) {
                String changed = Component.translatable(
                        "waypointer.screen.published_routes.link.changed_short").getString();
                chipsW = GuiTokens.chipWidth(font, changed) + GAP;
                GuiTokens.drawChip(g, font, changed, right - chipsW + GAP, y1 + 4, WARNING);
            }
            g.text(font, GuiTokens.ellipsize(font, publication.title(), Math.max(20, right - chipsW - textX)),
                    textX, y1 + 6, TEXT, false);

            CatalogRouteSummary live = summaries.get(publication.routeId());
            String facts = Component.translatable("waypointer.screen.published_routes.version", publication.version())
                    .getString() + (live == null ? "" : "  \u00b7  "
                    + RouteCatalogScreen.installCount(live.downloads()).getString());
            int factsW = font.width(facts);
            g.text(font, facts, right - factsW, y1 + 18, TEXT_MUTED, false);
            String visibility = visibilityLabel(publication);
            int chipW = GuiTokens.chipWidth(font, visibility);
            int zoneRoom = right - factsW - GAP - textX - chipW - GAP_TIGHT;
            String zone = GuiTokens.ellipsize(font, Zone.fromId(publication.zoneId()).displayName(),
                    Math.max(20, zoneRoom));
            g.text(font, zone, textX, y1 + 18, ACCENT, false);
            if (zoneRoom >= font.width(zone)) {
                GuiTokens.drawChip(g, font, visibility, textX + font.width(zone) + GAP_TIGHT, y1 + 16,
                        visibilityColor(publication));
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private void select(String routeId) {
        boolean changed = !routeId.equals(model.selectedRouteId());
        model.select(routeId);
        if (!wide) showingDetail = true;
        if (!changed && wide) return;
        status = Component.empty();
        rebuildWidgets();
    }

    private static String iconFor(CatalogPublication publication, CatalogRouteSummary live) {
        return live != null ? live.displayIcon() : RouteIcon.display("", publication.zoneId());
    }

    private String iconFor(CatalogPublication publication) {
        return iconFor(publication, summaries.get(publication.routeId()));
    }

    private static String visibilityLabel(CatalogPublication publication) {
        return Component.translatable(publication.visibility() == CatalogPublishRequest.Visibility.PUBLIC
                ? "waypointer.screen.route_publish.visibility.public"
                : "waypointer.screen.route_publish.visibility.unlisted").getString();
    }

    private static int visibilityColor(CatalogPublication publication) {
        return publication.visibility() == CatalogPublishRequest.Visibility.PUBLIC ? ACCENT : TEXT_DIM;
    }


    private Component publishLabel() {
        LinkState state = link(model.selected());
        return Component.translatable(state == LinkState.NOT_LINKED || state == LinkState.MISSING
                ? "waypointer.screen.published_routes.action.choose_routes"
                : "waypointer.screen.published_routes.action.publish_changes");
    }

    private void refreshButtons() {
        CatalogPublication selected = model.selected();
        PublishedRoutesUiState.Actions actions = PublishedRoutesUiState.actions(
                selected != null, identity != null, busy, link(selected));
        if (copyButton != null) copyButton.active = actions.copy();
        if (editButton != null) editButton.active = actions.edit();
        if (deleteButton != null) deleteButton.active = actions.delete();
        if (publishButton != null) {
            publishButton.setMessage(GuiTokens.colored(publishLabel(), ACCENT));
            publishButton.active = actions.publish();
        }
        if (searchBox != null) searchBox.active = !busy;
    }

    private void copyCode() {
        CatalogPublication selected = model.selected();
        if (selected == null || minecraft == null) return;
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
                this, catalogClient, identity, publicationRegistry, selected));
    }

    private void publishOrChoose() {
        CatalogPublication selected = model.selected();
        if (selected == null || identity == null || busy) return;
        LinkState state = link(selected);
        if (state == LinkState.NOT_LINKED || state == LinkState.MISSING) {
            PublishedRouteEditScreen edit = new PublishedRouteEditScreen(
                    this, catalogClient, identity, publicationRegistry, selected);
            new RouteReuploadScreen(edit, WaypointerClient.config(), catalogClient, identity,
                    publicationRegistry, selected).openPicker(minecraft);
            return;
        }
        if (state != LinkState.CHANGED) return;
        List<WaypointGroup> sources = sources(selected);
        if (sources == null) return;
        CatalogConfirmScreen.ask(this,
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
                                () -> CatalogProtocol.prepareCatalogPayload(snapshots))
                        .thenCompose(prepared -> CatalogPublicationManager.update(catalogClient,
                                accountLinker, signer, publicationRegistry, publication,
                                CatalogRouteUpdate.replacePayload(prepared.payload(), zoneId),
                                prepared.payloadSha256(), progress, bodySent)),
                updated -> requested.remove(publication.routeId())));
    }

    private void confirmDelete() {
        CatalogPublication selected = model.selected();
        if (selected == null || identity == null || busy) return;
        CatalogConfirmScreen.ask(this,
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
                    } else {
                        PublishedSources store = PublishedSources.active();
                        if (store != null) store.forget(selected.routeId());
                        refreshFromRegistry(Component.translatable(
                                "waypointer.screen.published_routes.status.deleted"), SUCCESS);
                        return;
                    }
                    rebuildWidgets();
                }));
    }

    void refreshFromRegistry(Component message, int color) {
        if (identity == null) return;
        identity = linker().latest(identity);
        String selected = model.selectedRouteId();
        try {
            model.replace(ownRecords(identity));
        } catch (RuntimeException failure) {
            loadFailed = true;
            model.replace(List.of());
        }
        if (selected != null) model.select(selected);
        if (model.selected() == null && !model.publications().isEmpty()) {
            model.select(model.publications().getFirst().routeId());
        }
        for (CatalogPublication publication : model.publications()) {
            requested.remove(publication.routeId());
            fetch(publication);
        }
        status = message == null ? Component.empty() : message;
        statusColor = color;
        if (screenActive) rebuildWidgets();
        syncFromCatalog();
    }

    private static Component friendlyDeleteFailure(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
        if (cause instanceof MinecraftLinkException) return RoutePublishScreen.friendlyFailure(cause);
        if (cause instanceof CatalogApiException api && api.status() == 429) {
            return Component.translatable("waypointer.screen.published_routes.status.rate_limited");
        }
        return Component.translatable("waypointer.screen.published_routes.status.delete_failed");
    }


    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0x80000000);
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, GuiTokens.panel(SURFACE));
        int titleY = searchBox == null ? panelY + PAD_OUTER : searchBox.getY() - BTN_H - GAP;
        g.text(font, getTitle(), contentX, GuiTokens.opticalTextY(titleY, BTN_H), TEXT, false);
        String count = Component.translatable(model.publications().size() == 1
                ? "waypointer.screen.published_routes.count.one" : "waypointer.screen.published_routes.count.many",
                model.publications().size()).getString();
        // Who these routes belong to, with the count when there is room for both.
        String account = RoutePublishScreen.accountLine(identity, MinecraftClientSession.INSTANCE.current())
                .getString();
        String header = model.publications().isEmpty() ? account : count + "  \u00b7  " + account;
        int headerRoom = Math.max(0, contentW - font.width(getTitle()) - GAP_SECTION);
        if (font.width(header) > headerRoom) header = model.publications().isEmpty() ? account : count;
        header = GuiTokens.ellipsize(font, header, headerRoom);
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
            int statusX = deleteButton != null && deleteButton.visible
                    ? contentX : contentX;
            g.text(font, GuiTokens.ellipsize(font, status.getString(), contentW), statusX, statusY, statusColor, false);
        }
        super.extractRenderState(g, mouseX, mouseY, partial);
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
                        GuiTokens.withAlpha(TEXT_DIM, 0xC0));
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
        String shown = GuiTokens.ellipsize(font, text.getString(), listW - GAP * 2);
        g.text(font, shown, listX + (listW - font.width(shown)) / 2, y, color, false);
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
        CatalogRouteSummary live = summaries.get(publication.routeId());
        RouteIcons.slotted(g, iconFor(publication, live), left, y - 1, DETAIL_ICON, 32);
        int x = left + DETAIL_ICON + GAP;
        int available = Math.max(20, right - x);
        g.text(font, GuiTokens.boldEllipsized(font, publication.title(), available), x, y, TEXT, false);
        y += LINE_H + 2;

        String zone = GuiTokens.ellipsize(font, Zone.fromId(publication.zoneId()).displayName(), available / 2);
        g.text(font, zone, x, y + 2, ACCENT, false);
        int chipX = x + font.width(zone) + GAP;
        chipX += GuiTokens.drawChip(g, font, visibilityLabel(publication), chipX, y, visibilityColor(publication)) + GAP_TIGHT;
        String version = Component.translatable("waypointer.screen.published_routes.version",
                publication.version()).getString();
        if (chipX + GuiTokens.chipWidth(font, version) <= right) {
            GuiTokens.drawChip(g, font, version, chipX, y, TEXT_MUTED);
        }
        y += LINE_H + 2;

        List<String> facts = new ArrayList<>();
        if (live != null) {
            facts.add(RouteCatalogScreen.waypointCount(live.waypointCount()).getString());
            facts.add(RouteCatalogScreen.installCount(live.downloads()).getString());
        }
        String when = live != null && !live.updatedAt().isBlank() ? live.updatedAt() : publication.serverCreatedAt();
        Component age = RouteCatalogScreen.ageLabel(when);
        if (age != null) facts.add(age.getString());
        String factLine = String.join("  \u00b7  ", facts);
        g.text(font, GuiTokens.ellipsize(font, factLine, available), x, y + 1, TEXT_MUTED, false);
        if (age != null && font.width(factLine) <= available && mouseY >= y && mouseY < y + 10
                && mouseX >= x + font.width(factLine) - font.width(age) && mouseX < x + font.width(factLine)) {
            String exact = RouteCatalogScreen.exactTime(when);
            if (exact != null) g.setTooltipForNextFrame(font, Component.translatable(
                    "waypointer.screen.route_catalog.updated_at", exact), mouseX, mouseY);
        }
        y = Math.max(y + LINE_H, detailY + pad + DETAIL_ICON) + GAP;

        int width = right - left;
        Notice notice = notice(publication);
        int noticeH = notice == null ? 0 : notice.height(font, width) + GAP;
        String description = publication.description().strip();
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(Component.literal(
                description.isEmpty() ? Component.translatable(
                        "waypointer.screen.route_catalog.description.empty").getString() : description), width);
        int descriptionH = LINE_H + 2 + Math.min(lines.size(), 6) * LINE_H;
        int mapH = Math.max(0, Math.min(260, bottom - y - noticeH - descriptionH - GAP));
        CatalogRoutePreview.Point hovered = null;
        if (mapH >= 48) {
            CatalogRoutePreview preview = previews.get(publication.routeId());
            if (preview != null) {
                hovered = preview.render(g, font, left, y, right, y + mapH, mouseX, mouseY);
            } else {
                CatalogRoutePreview.drawPlaceholder(g, font, left, y, right, y + mapH,
                        previewFailures.contains(publication.routeId()));
            }
            y += mapH + GAP;
        }
        if (notice != null && y + noticeH - GAP <= bottom) {
            notice.draw(g, font, left, y, width);
            y += noticeH;
        }
        if (y + LINE_H * 2 <= bottom) {
            g.text(font, Component.translatable("waypointer.screen.route_publish.field.description"),
                    left, y, TEXT_MUTED, false);
            y += LINE_H + 2;
            for (var line : lines) {
                if (y + LINE_H > bottom) break;
                g.text(font, line, left, y, description.isEmpty() ? TEXT_MUTED : TEXT_DIM, false);
                y += LINE_H;
            }
        }
        return hovered;
    }

    /** The link between the published route and the player's copy, with what it means for Publish changes. */
    private record Notice(Icons.Icon icon, Component text, int color) {
        int height(Font font, int width) {
            return Math.max(Icons.SIZE + GAP_TIGHT * 2,
                    Math.min(3, font.split(text, Math.max(10, width - GAP * 2 - Icons.SIZE - GAP_TIGHT)).size())
                            * 10 + GAP_TIGHT * 2 + 1);
        }

        void draw(GuiGraphicsExtractor g, Font font, int x, int y, int width) {
            GuiTokens.drawNotice(g, font, x, y, width, icon, text, color, 3);
        }
    }

    private Notice notice(CatalogPublication publication) {
        List<WaypointGroup> sources = sources(publication);
        String names = sources == null ? "" : String.join(", ", sources.stream().map(WaypointGroup::name).toList());
        return switch (PublishedRoutesUiState.notice(link(publication))) {
            case CHECKING -> new Notice(Icons.Icon.CLOCK, Component.translatable(
                    "waypointer.screen.published_routes.link.checking"), TEXT_MUTED);
            case SAME -> new Notice(Icons.Icon.CHECK,
                    Component.translatable("waypointer.screen.published_routes.link.same", names), SUCCESS);
            case CHANGED -> new Notice(Icons.Icon.WARNING, names.isEmpty()
                    ? Component.translatable("waypointer.screen.published_routes.link.changed_notice")
                    : Component.translatable("waypointer.screen.published_routes.link.changed_notice_from", names),
                    WARNING);
            case MISSING -> new Notice(Icons.Icon.INFO,
                    Component.translatable("waypointer.screen.published_routes.link.missing"), TEXT_DIM);
            case NOT_LINKED -> new Notice(Icons.Icon.INFO, Component.translatable(publication.fromAnotherDevice()
                    ? "waypointer.screen.published_routes.link.other_device"
                    : "waypointer.screen.published_routes.link.none"), TEXT_DIM);
        };
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            int max = Math.max(0, model.publications().size() - visibleRows());
            int next = Math.max(0, Math.min(max, scroll - (int) Math.signum(vertical)));
            if (next != scroll) {
                scroll = next;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void tick() {
        super.tick();
        refreshButtons();
    }

    @Override
    public void onClose() {
        if (busy) return;
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        screenActive = false;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void runOnClient(Runnable action) {
        Minecraft client = minecraft == null ? Minecraft.getInstance() : minecraft;
        client.execute(action);
    }

    private record Loaded(PublisherIdentity identity, List<CatalogPublication> publications) {}
}
