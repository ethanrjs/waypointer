package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.PublishedSources;
import com.babbur.waypointer.i18n.Counts;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublicationManager;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogRouteUpdate;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.WaypointGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.babbur.waypointer.screen.GuiTokens.ACCENT;
import static com.babbur.waypointer.screen.GuiTokens.BORDER;
import static com.babbur.waypointer.screen.GuiTokens.BTN_H;
import static com.babbur.waypointer.screen.GuiTokens.GAP;
import static com.babbur.waypointer.screen.GuiTokens.GAP_SECTION;
import static com.babbur.waypointer.screen.GuiTokens.GAP_TIGHT;
import static com.babbur.waypointer.screen.GuiTokens.PAD_OUTER;
import static com.babbur.waypointer.screen.GuiTokens.SURFACE;
import static com.babbur.waypointer.screen.GuiTokens.TEXT;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_MUTED;

/** Replaces a published route's waypoints with routes picked from the player's own list. */
final class RouteReuploadScreen extends Screen implements RoutePickerHost {
    private static final int CONTENT_W = 392;
    private static final int MARGIN = 16;
    private static final int LINE_H = 10;
    private static final int MAX_ROWS = 6;
    private static final int MIN_LIST_H = 40;
    private static final int TIGHT_HEIGHT = 300;

    private final PublishedRouteEditScreen parent;
    private final WaypointerConfig config;
    private final RouteCatalogClient catalogClient;
    private final PublisherIdentity identity;
    private final CatalogPublicationRegistry registry;
    private final CatalogPublication publication;
    private final List<WaypointGroup> routes = new ArrayList<>();

    private Button clearButton;
    private Button uploadButton;
    private int panelX, panelY, panelW, panelH, contentX, contentW;
    private int titleY, routesY, listY, listRows, listBottom, statusY, footerY;

    RouteReuploadScreen(
            PublishedRouteEditScreen parent, WaypointerConfig config, RouteCatalogClient catalogClient,
            PublisherIdentity identity, CatalogPublicationRegistry registry,
            CatalogPublication publication) {
        super(Component.translatable("waypointer.screen.route_reupload.title"));
        this.parent = parent;
        this.config = config;
        this.catalogClient = catalogClient;
        this.identity = identity;
        this.registry = registry;
        this.publication = publication;
    }

    @Override
    protected void init() {
        boolean tight = height < TIGHT_HEIGHT;
        int margin = tight ? GAP : MARGIN;
        int pad = tight ? GAP : PAD_OUTER;
        contentW = Math.min(CONTENT_W, Math.max(176, width - (margin + pad) * 2));
        int headerGap = tight ? GAP : GAP_SECTION;
        int chrome = pad * 2 + LINE_H * 2 + headerGap + BTN_H + GAP_TIGHT + GAP + LINE_H + GAP + BTN_H;
        panelW = contentW + pad * 2;
        panelH = Math.min(Math.max(0, height - margin * 2),
                chrome + PublishRouteList.height(Math.max(3, Math.min(MAX_ROWS, routes.size()))));
        panelX = Math.max(0, (width - panelW) / 2);
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + pad;
        titleY = panelY + pad;
        routesY = titleY + LINE_H * 2 + headerGap;
        listY = routesY + BTN_H + GAP_TIGHT;
        footerY = panelY + panelH - pad - BTN_H;
        statusY = footerY - GAP - LINE_H;
        listBottom = Math.max(listY + MIN_LIST_H, statusY - GAP);
        listRows = Math.max(1, Math.min(MAX_ROWS,
                (listBottom - listY - PublishRouteList.PAD * 2) / PublishRouteList.ROW_H));

        Component clearLabel = Component.translatable("waypointer.screen.route_reupload.action.clear");
        int clearW = GuiTokens.iconButtonWidth(font, clearLabel, Icons.Icon.CLOSE);
        Component addLabel = Component.translatable("waypointer.screen.route_reupload.action.add_routes");
        int addW = Math.min(contentW / 2, GuiTokens.iconButtonWidth(font, addLabel, Icons.Icon.PLUS));
        clearButton = GuiTokens.styledButton(contentX + contentW - clearW, routesY, clearW, BTN_H,
                clearLabel, button -> { routes.clear(); refreshButtons(); }, null, Icons.Icon.CLOSE);
        addRenderableWidget(clearButton);
        addRenderableWidget(GuiTokens.styledButton(contentX + contentW - clearW - GAP_TIGHT - addW, routesY,
                addW, BTN_H, addLabel, button -> openPicker(minecraft), null, Icons.Icon.PLUS));

        int columnW = Math.max(1, (contentW - GAP * 2) / 3);
        addRenderableWidget(GuiTokens.styledButton(contentX, footerY, columnW, BTN_H,
                Component.translatable("gui.back"), button -> onClose(), null, Icons.Icon.ARROW_LEFT));
        int uploadW = columnW * 2 + GAP;
        uploadButton = GuiTokens.styledButton(contentX + contentW - uploadW, footerY, uploadW, BTN_H,
                GuiTokens.colored(Component.translatable("waypointer.screen.route_reupload.action.upload"), ACCENT),
                button -> upload(),
                Tooltip.create(Component.translatable("waypointer.screen.route_reupload.action.upload.tooltip")),
                Icons.Icon.UPLOAD);
        addRenderableWidget(uploadButton);
        refreshButtons();
    }

    void openPicker(Minecraft client) {
        WaypointerScreen picker = new WaypointerScreen(WaypointerClient.manager(), config);
        picker.publishDraft = this;
        picker.selectedZoneId = routeKind() == WaypointGroup.RouteKind.DUNGEON
                ? WaypointerZoneCatalog.DUNGEON_ROOMS_ZONE_ID
                : routes.isEmpty() ? publication.zoneId() : routes.getFirst().zoneId();
        MinecraftCompat.setScreen(client, picker);
    }

    @Override
    public Screen screen() {
        return this;
    }

    @Override
    public boolean accepts(WaypointGroup group) {
        return CatalogPublishFormModel.eligible(group)
                && (routes.isEmpty() || group.routeKind() == routes.getFirst().routeKind());
    }

    @Override
    public boolean contains(WaypointGroup group) {
        return group != null && routes.stream().anyMatch(existing -> existing.id().equals(group.id()));
    }

    @Override
    public WaypointGroup.RouteKind routeKind() {
        return routes.isEmpty() ? null : routes.getFirst().routeKind();
    }

    @Override
    public int routeCount() {
        return routes.size();
    }

    @Override
    public void addRoutes(List<WaypointGroup> additions) {
        if (additions == null) return;
        for (WaypointGroup group : additions) {
            if (accepts(group) && !contains(group)) routes.add(group);
        }
        refreshButtons();
    }

    @Override
    public void removeRoutes(List<WaypointGroup> removals) {
        if (removals == null) return;
        List<String> ids = removals.stream().map(WaypointGroup::id).toList();
        routes.removeIf(group -> ids.contains(group.id()));
        refreshButtons();
    }

    static String zoneIdFor(List<WaypointGroup> routes) {
        if (routes.isEmpty()) return null;
        if (routes.getFirst().routeKind() == WaypointGroup.RouteKind.DUNGEON) return "dungeon";
        return routes.stream().map(WaypointGroup::zoneId).distinct().count() == 1
                ? routes.getFirst().zoneId() : "multiple";
    }

    private void refreshButtons() {
        if (clearButton != null) clearButton.active = !routes.isEmpty();
        if (uploadButton != null) uploadButton.active = !routes.isEmpty() && identity != null;
    }

    static CatalogRouteUpdate replacementUpdate(CatalogRouteUpdate metadata, String payload, String zoneId) {
        return new CatalogRouteUpdate(metadata.title(), metadata.description(), metadata.visibility(),
                payload, zoneId);
    }

    private void upload() {
        if (routes.isEmpty() || identity == null) return;
        List<WaypointGroup> chosen = List.copyOf(routes);
        String zoneId = zoneIdFor(chosen);
        CatalogRouteUpdate metadata = parent.metadataUpdate();
        MinecraftCompat.setScreen(minecraft, new CatalogUpdateProgressScreen(this, parent.home(), publication,
                "re-upload",
                (progress, bodySent) -> CompletableFuture.supplyAsync(
                                () -> CatalogProtocol.prepareCatalogPayload(chosen))
                        .thenCompose(prepared -> CatalogPublicationManager.update(
                                catalogClient, parent.home().linker(), identity, registry, publication,
                                replacementUpdate(metadata, prepared.payload(), zoneId),
                                prepared.payloadSha256(), progress, bodySent)),
                updated -> {
                    var sources = PublishedSources.active();
                    if (sources != null) {
                        sources.remember(publication.routeId(), chosen.stream().map(WaypointGroup::id).toList());
                    }
                }));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0x80000000);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, SURFACE);
        graphics.text(font, GuiTokens.ellipsize(font, getTitle().getString(), contentW), contentX, titleY, TEXT, false);
        graphics.text(font, GuiTokens.ellipsize(font, Component.translatable(
                        "waypointer.screen.route_reupload.subtitle", publication.title()).getString(), contentW),
                contentX, titleY + LINE_H + 1, TEXT_MUTED, false);
        int dividerY = routesY - (height < TIGHT_HEIGHT ? GAP : GAP_SECTION) / 2;
        graphics.fill(contentX, dividerY, contentX + contentW, dividerY + 1, BORDER);

        String heading = Component.translatable("waypointer.screen.route_publish.field.routes",
                LocalizedNumberFormatter.active().integer(routes.size())).getString();
        graphics.text(font, heading, contentX, GuiTokens.opticalTextY(routesY, BTN_H), TEXT_DIM, false);
        if (routes.isEmpty()) {
            GuiTokens.drawPlaceholder(graphics, font, contentX, listY, contentX + contentW, listBottom,
                    Icons.Icon.ROUTE, Component.translatable("waypointer.screen.route_reupload.status.empty"),
                    TEXT_MUTED);
        } else {
            PublishRouteList.draw(graphics, font, routes, contentX, listY, contentW, listRows);
            long waypoints = routes.stream().mapToLong(WaypointGroup::size).sum();
            Component ready = Component.translatable("waypointer.screen.route_reupload.status.ready",
                    Counts.of("route", routes.size()), Counts.of("waypoint", waypoints));
            graphics.text(font, GuiTokens.ellipsize(font, ready.getString(), contentW), contentX, statusY,
                    TEXT_DIM, false);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
