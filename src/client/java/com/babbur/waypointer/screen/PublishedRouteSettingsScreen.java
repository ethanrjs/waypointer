package com.babbur.waypointer.screen;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublicationManager;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogRouteInstaller;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.MinecraftAccountLinker;
import com.babbur.waypointer.catalog.CatalogRouteUpdate;
import com.babbur.waypointer.catalog.CatalogWorker;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Theme;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/**
 * Changes the routes inside a published pack without the original local copies: downloads what
 * is published, lets the publisher switch each route between Sequence and Static, and publishes
 * the result as a new version. Everything else in the pack is published again as it was.
 * Administrators open it on anyone's route from the community browser.
 */
final class PublishedRouteSettingsScreen extends Screen {

    /** Sends the edited routes as a new version. */
    interface Publisher {
        void publish(PublishedRouteSettingsScreen screen, List<WaypointGroup> edited);
    }
    private static final int CONTENT_W = 392;
    private static final int MARGIN = 16;
    private static final int LINE_H = Theme.LINE_H;
    private static final int ROW_H = 22;
    private static final int PILL_W = 64;
    private static final int TEXT_INSET_Y = 7;

    private final Screen back;
    private final RouteCatalogClient catalogClient;
    private final String routeId;
    private final String routeTitle;
    private int version;
    private final boolean canPublish;
    private final Publisher publisher;
    /** A message from the last publish (admin edits report here); null shows the usual hint. */
    private Component publishStatus;
    private int publishStatusColor = TEXT_MUTED;
    private boolean publishing;
    private final RequestGate gate = new RequestGate();
    private final ScrollState scroll = new ScrollState();

    /** The published routes, edited in place; null while downloading. */
    private List<WaypointGroup> routes;
    private List<WaypointGroup.LoadMode> published = List.of();
    private boolean failed;
    private GuiTokens.StyledButton publishButton;
    private int panelX, panelY, panelW, panelH, contentX, contentW, titleY, listTop, listBottom, statusY, footerY;

    private PublishedRouteSettingsScreen(Screen back, RouteCatalogClient catalogClient, String routeId,
                                         String routeTitle, int version, boolean canPublish, Publisher publisher) {
        super(Component.translatable("waypointer.screen.route_settings.title"));
        this.back = back;
        this.catalogClient = catalogClient;
        this.routeId = routeId;
        this.routeTitle = routeTitle;
        this.version = version;
        this.canPublish = canPublish;
        this.publisher = publisher;
    }

    /** The publisher's own route: published through the usual update progress screen. */
    static PublishedRouteSettingsScreen forOwner(PublishedRouteEditScreen back, PublishedRoutesScreen home,
                                                 RouteCatalogClient catalogClient, PublisherIdentity identity,
                                                 CatalogPublicationRegistry registry, CatalogPublication publication) {
        return new PublishedRouteSettingsScreen(back, catalogClient, publication.routeId(), publication.title(),
                publication.version(), identity != null, (screen, edited) -> {
                    String zoneId = RouteReuploadScreen.zoneIdFor(edited);
                    MinecraftCompat.setScreen(screen.minecraft, new CatalogUpdateProgressScreen(screen, home,
                            publication, "route settings",
                            (progress, bodySent) -> CompletableFuture.supplyAsync(
                                            () -> CatalogProtocol.prepareCatalogPayload(edited), CatalogWorker.executor())
                                    .thenCompose(prepared -> CatalogPublicationManager.update(catalogClient,
                                            home.linker(), identity, registry, publication,
                                            CatalogRouteUpdate.replacePayload(prepared.payload(), zoneId),
                                            prepared.payloadSha256(), progress, bodySent)),
                            updated -> home.forgetPublished(publication.routeId())));
                });
    }

    /** Someone else's route, edited by an administrator: the route keeps its publisher. */
    static PublishedRouteSettingsScreen forAdmin(Screen back, RouteCatalogClient catalogClient,
                                                 PublisherIdentity identity, MinecraftAccountLinker linker,
                                                 CatalogRouteSummary route) {
        return new PublishedRouteSettingsScreen(back, catalogClient, route.id(), route.title(), route.version(),
                identity != null, (screen, edited) -> {
                    String zoneId = RouteReuploadScreen.zoneIdFor(edited);
                    long ticket = screen.gate.current();
                    screen.publishing = true;
                    screen.showPublishStatus(Component.translatable("waypointer.screen.route_settings.publishing"),
                            TEXT_MUTED);
                    CompletableFuture.supplyAsync(() -> CatalogProtocol.prepareCatalogPayload(edited),
                                    CatalogWorker.executor())
                            .thenCompose(prepared -> CatalogPublicationManager.adminUpdate(catalogClient, linker,
                                    identity, route.id(), CatalogRouteUpdate.replacePayload(prepared.payload(), zoneId),
                                    MinecraftAccountLinker.Progress.NONE))
                            .whenComplete((updated, failure) -> Minecraft.getInstance().execute(() -> {
                                screen.publishing = false;
                                if (!screen.gate.accepts(ticket)) return;
                                if (failure != null || updated == null) {
                                    Waypointer.LOGGER.warn("Admin edit of route {} failed", route.id(), failure);
                                    screen.showPublishStatus(Component.translatable(
                                            "waypointer.screen.route_settings.publish_failed"), DANGER);
                                    return;
                                }
                                screen.markPublished(updated.version());
                                screen.showPublishStatus(Component.translatable(
                                        "waypointer.screen.route_settings.published", updated.version()), ACCENT);
                            }));
                });
    }

    private void showPublishStatus(Component message, int color) {
        publishStatus = message;
        publishStatusColor = color;
        refreshButtons();
    }

    /** What is shown is now what is published. */
    private void markPublished(int newVersion) {
        version = newVersion;
        if (routes != null) published = routes.stream().map(WaypointGroup::loadMode).toList();
        refreshButtons();
    }

    @Override
    protected void init() {
        gate.activate();
        layout();
        int columnW = Math.max(1, (contentW - GAP) / 2);
        addRenderableWidget(GuiTokens.styledButton(contentX, footerY, columnW, BTN_H,
                Component.translatable("gui.back"), button -> onClose(), null, Icons.Icon.ARROW_LEFT));
        publishButton = new GuiTokens.StyledButton(contentX + columnW + GAP, footerY, columnW, BTN_H,
                GuiTokens.colored(Component.translatable(
                        "waypointer.screen.published_routes.action.publish_changes"), ACCENT),
                button -> confirmPublish());
        publishButton.icon(Icons.Icon.UPLOAD).fitLabel(font);
        addRenderableWidget(publishButton);
        refreshButtons();
        if (routes == null && !failed) download();
    }

    @Override
    public void removed() {
        gate.deactivate();
        super.removed();
    }

    private void layout() {
        contentW = Math.min(CONTENT_W, Math.max(176, width - (MARGIN + PAD_OUTER) * 2));
        panelW = contentW + PAD_OUTER * 2;
        panelH = Math.max(0, height - MARGIN * 2);
        panelX = Math.max(0, (width - panelW) / 2);
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + PAD_OUTER;
        titleY = panelY + PAD_OUTER;
        listTop = titleY + LINE_H * 3 + GAP_SECTION;
        footerY = panelY + panelH - PAD_OUTER - BTN_H;
        statusY = footerY - GAP - LINE_H;
        listBottom = Math.max(listTop + ROW_H, statusY - GAP);
        scroll.setBounds(listBottom - listTop, routes == null ? 0 : routes.size() * ROW_H);
    }

    private void download() {
        long ticket = gate.next();
        CompletableFuture<List<WaypointGroup>> loaded = catalogClient.getRoute(routeId)
                .thenApplyAsync(CatalogRouteInstaller::decodeForPreview, CatalogWorker.executor());
        loaded.whenComplete((groups, failure) -> Minecraft.getInstance().execute(() -> {
            if (!gate.accepts(ticket)) return;
            if (failure != null || groups == null) {
                Waypointer.LOGGER.warn("Could not load published route {}", routeId, failure);
                failed = true;
                return;
            }
            routes = new ArrayList<>(groups);
            published = routes.stream().map(WaypointGroup::loadMode).toList();
            layout();
            refreshButtons();
        }));
    }

    boolean changed() {
        if (routes == null) return false;
        for (int i = 0; i < routes.size(); i++) {
            if (routes.get(i).loadMode() != published.get(i)) return true;
        }
        return false;
    }

    private void refreshButtons() {
        if (publishButton != null) publishButton.active = canPublish && !publishing && changed();
    }

    private void toggle(int index) {
        if (publishing) return;
        publishStatus = null;
        WaypointGroup route = routes.get(index);
        route.setLoadMode(route.loadMode() == WaypointGroup.LoadMode.SEQUENCE
                ? WaypointGroup.LoadMode.STATIC : WaypointGroup.LoadMode.SEQUENCE);
        refreshButtons();
    }

    private void confirmPublish() {
        if (!canPublish || publishing || !changed()) return;
        ConfirmDialogScreen.ask(this,
                Component.translatable("waypointer.screen.published_routes.confirm_update.title"),
                Component.translatable("waypointer.screen.published_routes.confirm_update.message",
                        routeTitle, version + 1),
                Component.translatable("waypointer.screen.published_routes.action.publish_changes"),
                Icons.Icon.UPLOAD, false, () -> publisher.publish(this, List.copyOf(routes)));
    }

    private int rowAt(double mouseX, double mouseY) {
        if (routes == null || !Rect.containsEdges(contentX, listTop, contentX + contentW, listBottom, mouseX, mouseY)) {
            return -1;
        }
        int index = (int) Math.floor((mouseY - listTop + scroll.offset()) / ROW_H);
        return index >= 0 && index < routes.size() ? index : -1;
    }

    private boolean overPill(double mouseX) {
        return mouseX >= contentX + contentW - PILL_W - GAP && mouseX < contentX + contentW - GAP;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (scroll.pressBar(event.x(), event.y())) return true;
        int row = rowAt(event.x(), event.y());
        if (row >= 0 && overPill(event.x())) {
            toggle(row);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return scroll.dragBar(event.y()) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return scroll.releaseBar() || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return scroll.scroll(vertical, ROW_H) || super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        g.text(font, TextFit.ellipsize(font, getTitle().getString(), contentW), contentX, titleY, TEXT, false);
        g.text(font, TextFit.ellipsize(font, routeTitle, contentW), contentX, titleY + LINE_H + 1,
                TEXT_MUTED, false);
        g.text(font, TextFit.ellipsize(font, Component.translatable("waypointer.screen.route_settings.hint")
                .getString(), contentW), contentX, titleY + LINE_H * 2 + 2, TEXT_DIM, false);
        g.fill(contentX, listTop - GAP / 2 - 1, contentX + contentW, listTop - GAP / 2, BORDER);

        Component status = null;
        int statusColor = TEXT_MUTED;
        if (publishStatus != null) {
            status = publishStatus;
            statusColor = publishStatusColor;
        } else if (failed) {
            status = Component.translatable("waypointer.screen.route_settings.failed");
            statusColor = DANGER;
        } else if (routes == null) {
            status = Component.translatable("waypointer.screen.route_settings.loading");
        } else if (!changed()) {
            status = Component.translatable("waypointer.screen.route_edit.status.unchanged");
        }
        if (routes != null) drawRows(g, mouseX, mouseY);
        if (status != null) {
            g.text(font, TextFit.ellipsize(font, status.getString(), contentW), contentX, statusY, statusColor, false);
        }
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void drawRows(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        scroll.setBounds(listBottom - listTop, routes.size() * ROW_H);
        int hovered = rowAt(mouseX, mouseY);
        g.enableScissor(contentX, listTop, contentX + contentW, listBottom);
        for (int i = 0; i < routes.size(); i++) {
            int y = listTop - scroll.offset() + i * ROW_H;
            if (y + ROW_H <= listTop) continue;
            if (y >= listBottom) break;
            WaypointGroup route = routes.get(i);
            boolean hover = i == hovered;
            if (hover) g.fill(contentX, y, contentX + contentW, y + ROW_H, HOVER);
            int pillX = contentX + contentW - PILL_W - GAP;
            String text = Component.translatable("waypointer.screen.route_settings.row", route.name(),
                    WaypointerZoneCatalog.displayZoneLabel(route.zoneId()), route.size()).getString();
            g.text(font, TextFit.ellipsize(font, text, pillX - GAP - contentX - GAP), contentX + GAP,
                    y + TEXT_INSET_Y, TEXT_DIM, false);
            boolean sequence = route.loadMode() == WaypointGroup.LoadMode.SEQUENCE;
            boolean edited = route.loadMode() != published.get(i);
            boolean pillHover = hover && overPill(mouseX);
            if (pillHover) g.requestCursor(CursorTypes.POINTING_HAND);
            Surfaces.outline(g, pillX, y + 3, pillX + PILL_W, y + ROW_H - 3, edited ? ACCENT : BORDER);
            String mode = Component.translatable(sequence
                    ? "waypointer.screen.route_settings.mode.sequence"
                    : "waypointer.screen.route_settings.mode.static").getString();
            g.text(font, mode, pillX + (PILL_W - font.width(mode)) / 2, y + TEXT_INSET_Y,
                    pillHover ? TEXT : sequence ? ACCENT : TEXT_MUTED, false);
            if (i < routes.size() - 1) g.fill(contentX, y + ROW_H - 1, contentX + contentW, y + ROW_H, BORDER);
        }
        g.disableScissor();
        scroll.drawBar(g, contentX + contentW, listTop, listBottom - listTop, false);
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
