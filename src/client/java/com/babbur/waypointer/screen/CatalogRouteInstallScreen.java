package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.api.ImportSummary;
import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.catalog.CatalogInstallState;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRouteInstaller;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.CatalogRouteTooNewException;
import com.babbur.waypointer.catalog.InstallTokenStore;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.codec.CatalogShareLink;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.catalog.CatalogErrors;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

public final class CatalogRouteInstallScreen extends Screen {

    private static final int PANEL_W = 600;
    private static final int PANEL_H = 340;
    private static final int PANEL_MARGIN = 12;
    private static final int LINE_H = Theme.LINE_H_LOOSE;
    private static final int SIDE_BY_SIDE_W = 420;
    private static final int HEADER_ICON = 36;
    private static final int STATUS_OK = Theme.SUCCESS;
    private static final int STATUS_ERROR = Theme.DANGER;
    private static final int MAX_REFERENCE_PROBE_CHARS = 256;

    private enum Phase { LOADING, READY, INSTALLING, INSTALLED, FAILED }

    private final Screen parent;
    private final RouteCatalogClient catalogClient;
    private final ClientServices services;
    private final ActiveGroupManager manager;
    private final String routeId;

    private Phase phase = Phase.LOADING;
    private boolean requested;
    private final RequestGate requests = new RequestGate();
    private CatalogDetailText detailText;
    private CatalogRouteInstaller.PreparedRoute prepared;
    private CatalogRoutePreview preview;
    private CatalogInstallState installState;
    private CatalogRouteSummary tooNew;
    private Component status = Component.empty();
    private int statusColor = TEXT_DIM;

    private Button installButton;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int contentX;
    private int contentW;
    private int statusY;
    private int footerY;
    private final ScrollState descriptionScroll = new ScrollState();
    private int descriptionX1, descriptionY1, descriptionX2, descriptionY2;

    CatalogRouteInstallScreen(Screen parent, RouteCatalogClient catalogClient,
                              ClientServices services, String routeId) {
        super(Component.translatable("waypointer.screen.catalog_install.title"));
        this.parent = parent;
        this.catalogClient = Objects.requireNonNull(catalogClient, "catalogClient");
        this.services = services;
        this.manager = Objects.requireNonNull(services.manager(), "manager");
        this.routeId = Objects.requireNonNull(routeId, "routeId");
    }

    public static void open(Screen parent, ClientServices services, String routeId) {
        MinecraftCompat.setScreen(Minecraft.getInstance(),
                new CatalogRouteInstallScreen(parent, RouteCatalogClient.production(), services, routeId));
    }

    public static String referenceRouteId(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return null;
        String candidate = stripMarkdownCodeFence(trimmed);
        if (candidate.length() > MAX_REFERENCE_PROBE_CHARS) return null;

        Optional<String> linkedRoute = CatalogShareLink.routeIdFromLink(candidate);
        if (linkedRoute.isPresent()) {
            String routeId = linkedRoute.get();
            return RouteCatalogClient.isValidRouteId(routeId) ? routeId : null;
        }

        if (!WaypointCodec.isCodecString(candidate)) return null;
        try {
            UniversalShareCodec.Decoded decoded = UniversalShareCodec.decode(candidate);
            if (!(decoded instanceof UniversalShareCodec.CatalogReference reference)) return null;
            return RouteCatalogClient.isValidRouteId(reference.routeId())
                    ? reference.routeId() : null;
        } catch (RuntimeException notAShare) {
            return null;
        }
    }

    private static String stripMarkdownCodeFence(String text) {
        if (!text.startsWith("```") || !text.endsWith("```") || text.length() < 6) {
            return text;
        }
        int bodyStart = 3;
        int newline = text.indexOf('\n', bodyStart);
        if (newline >= 0) bodyStart = newline + 1;
        String body = text.substring(bodyStart, text.length() - 3).strip();
        return body.isEmpty() ? text : body;
    }

    @Override
    protected void init() {
        requests.activate();
        panelW = Math.min(PANEL_W, Math.max(240, width - PANEL_MARGIN * 2));
        panelH = Math.min(PANEL_H, Math.max(160, height - PANEL_MARGIN * 2));
        panelX = Math.max(0, (width - panelW) / 2);
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + PAD_OUTER;
        contentW = Math.max(1, panelW - PAD_OUTER * 2);
        footerY = panelY + panelH - PAD_OUTER - BTN_H;
        statusY = footerY - LINE_H - GAP_TIGHT;

        Component back = Component.translatable("gui.back");
        Component copyCode = Component.translatable("waypointer.screen.catalog_install.action.copy_code");
        Component copyLink = Component.translatable("waypointer.screen.catalog_install.action.copy_link");
        int backW = GuiTokens.iconButtonWidth(font, back, Icons.Icon.ARROW_LEFT);
        int codeW = GuiTokens.iconButtonWidth(font, copyCode, Icons.Icon.SHARE);
        int linkW = GuiTokens.iconButtonWidth(font, copyLink, Icons.Icon.EXPORT);
        int installW = Math.max(72, GuiTokens.iconButtonWidth(font, Component.translatable(
                "waypointer.screen.catalog_install.action.installing"), Icons.Icon.DOWNLOAD));
        installW = Math.max(installW, GuiTokens.iconButtonWidth(font, Component.translatable(
                "waypointer.screen.published_routes.action.open_routes"), Icons.Icon.DOWNLOAD));
        boolean iconOnly = backW + codeW + linkW + installW + GAP * 3 + GAP_SECTION > contentW;
        if (iconOnly) {
            codeW = BTN_H + 4;
            linkW = BTN_H + 4;
        }
        addRenderableWidget(styledButton(contentX, footerY, backW, BTN_H, back, button -> onClose(), null,
                Icons.Icon.ARROW_LEFT));
        int right = contentX + contentW;
        installButton = styledButton(right - installW, footerY, installW, BTN_H,
                installLabel(), button -> install(), null, Icons.Icon.DOWNLOAD);
        addRenderableWidget(installButton);
        var linkButton = styledButton(right - installW - GAP - linkW, footerY, linkW, BTN_H,
                copyLink, button -> copy(CatalogShareLink.forRouteId(routeId),
                        "waypointer.screen.catalog_install.status.copied_link"), null, Icons.Icon.EXPORT);
        var codeButton = styledButton(linkButton.getX() - GAP - codeW, footerY, codeW,
                BTN_H, copyCode, button -> copy(UniversalShareCodec.encodeCatalogReference(routeId),
                        "waypointer.screen.catalog_install.status.copied_code"), null, Icons.Icon.SHARE);
        if (iconOnly) {
            for (var button : new GuiTokens.StyledButton[]{linkButton, codeButton}) {
                button.setIconOnly(true);
                button.setTooltip(Tooltip.create(button.getMessage()));
            }
        }
        addRenderableWidget(codeButton);
        addRenderableWidget(linkButton);
        refreshInstallButton();
        if (!requested) fetch();
    }

    private void fetch() {
        requested = true;
        long generation = requests.next();
        try {
            CompletableFuture<CatalogRouteDetails> route = catalogClient.getRoute(routeId);
            route.thenApplyAsync(details -> {
                        CatalogRouteInstaller.PreparedRoute ready = CatalogRouteInstaller.prepare(details);
                        return new Loaded(ready, CatalogRoutePreview.of(ready.previewGroups()));
                    })
                    .whenComplete((result, failure) -> runOnClient(() -> onLoaded(
                            generation, result, failure)));
        } catch (RuntimeException failure) {
            onLoaded(generation, null, failure);
        }
    }

    private record Loaded(CatalogRouteInstaller.PreparedRoute route, CatalogRoutePreview preview) {}

    private void onLoaded(long generation, Loaded result, Throwable failure) {
        if (failure != null) CatalogFailures.record("open", routeId, failure);
        if (!requests.accepts(generation)) return;
        if (failure != null || result == null) {
            phase = Phase.FAILED;
            statusColor = STATUS_ERROR;
            if (!RouteCatalogClient.isValidRouteId(routeId)) {
                status = Component.translatable(
                        "waypointer.screen.catalog_install.error.unsupported_reference");
            } else if (CatalogErrors.unwrap(failure) instanceof CatalogRouteTooNewException newer) {
                tooNew = newer.route();
                status = tooNew == null ? RouteCatalogScreen.friendlyFailure(failure) : Component.empty();
                statusColor = Theme.WARNING;
            } else {
                if (failure != null) {
                    Waypointer.LOGGER.warn(
                            "Could not open catalog route {}", routeId, failure);
                }
                status = failure == null
                        ? Component.translatable("waypointer.screen.route_catalog.error.request_failed")
                        : RouteCatalogScreen.friendlyFailure(failure);
            }
        } else {
            prepared = result.route();
            preview = result.preview();
            phase = Phase.READY;
            refreshInstallState();
            status = Component.empty();
        }
        refreshInstallButton();
    }

    private void refreshInstallState() {
        installState = prepared == null ? null : CatalogInstallState.inspect(
                catalogClient.apiRoot(), prepared.summary(), manager.allGroups());
    }

    private boolean canInstall() {
        return phase == Phase.READY && installState != null && installState.canInstall();
    }

    private void install() {
        if (phase == Phase.READY && installState != null
                && installState.action() == CatalogInstallState.Action.INSTALLED) {
            WaypointGroup focus = RouteCatalogScreen.focusForGroups(manager, installState.matchingGroupIds());
            if (focus != null) WaypointerScreen.openFocused(services, focus);
            return;
        }
        if (!canInstall()) return;
        phase = Phase.INSTALLING;
        refreshInstallButton();
        ImportSummary summary;
        try {
            summary = CatalogRouteInstaller.install(manager, catalogClient.apiRoot(), prepared);
        } catch (RuntimeException failure) {
            CatalogFailures.record("install", routeId, failure);
            Waypointer.LOGGER.warn("Could not install catalog route {}", routeId, failure);
            phase = Phase.READY;
            refreshInstallState();
            status = RouteCatalogScreen.friendlyFailure(failure);
            statusColor = STATUS_ERROR;
            refreshInstallButton();
            return;
        }
        phase = Phase.INSTALLED;
        refreshInstallState();
        status = Component.translatable("waypointer.screen.catalog_install.status.installed",
                prepared.summary().title());
        statusColor = STATUS_OK;
        refreshInstallButton();
        catalogClient.recordInstall(routeId, InstallTokenStore.shared().tokenFor(routeId));
        WaypointGroup focus = RouteCatalogScreen.installedFocus(manager, summary);
        if (focus != null) {
            WaypointerScreen.openFocused(services, focus);
        }
    }

    private void copy(String text, String statusKey) {
        boolean copied = SafeClipboard.set(text);
        status = Component.translatable(copied ? statusKey : "waypointer.common.copy_failed");
        statusColor = copied ? STATUS_OK : STATUS_ERROR;
    }

    private Component installLabel() {
        if (phase == Phase.INSTALLING) {
            return Component.translatable("waypointer.screen.catalog_install.action.installing");
        }
        CatalogInstallState.Action action = installState == null
                ? CatalogInstallState.Action.INSTALL : installState.action();
        return Component.translatable(switch (action) {
            case INSTALLED -> "waypointer.screen.published_routes.action.open_routes";
            case LOCAL_NEWER -> "waypointer.screen.route_catalog.installed";
            case UPDATE -> "waypointer.screen.route_catalog.update";
            case REPAIR -> "waypointer.screen.route_catalog.repair";
            default -> "waypointer.screen.catalog_install.action.install";
        });
    }

    private void refreshInstallButton() {
        installButton.setMessage(GuiTokens.colored(installLabel(), Theme.ACCENT));
        installButton.active = canInstall() || phase == Phase.READY && installState != null
                && installState.action() == CatalogInstallState.Action.INSTALLED;
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        Surfaces.dialog(graphics, width, height, panelX, panelY, panelX + panelW, panelY + panelH);

        CatalogRoutePreview.Point hovered = null;
        CatalogRouteSummary summary = prepared != null ? prepared.summary() : tooNew;
        int top = panelY + PAD_OUTER;
        boolean statusShown = !status.getString().isBlank();
        int bottom = statusShown && summary != null ? statusY - GAP : footerY - GAP;
        if (summary == null) {
            if (phase == Phase.LOADING) {
                GuiTokens.drawPlaceholder(graphics, font, contentX, top, contentX + contentW, bottom,
                        Icons.Icon.CLOCK, Component.translatable("waypointer.screen.catalog_install.loading"),
                        TEXT_DIM);
            } else if (statusShown) {
                GuiTokens.drawPlaceholder(graphics, font, contentX, top, contentX + contentW, bottom,
                        Icons.Icon.WARNING, status, statusColor);
            }
        } else {
            int y = renderHeader(graphics, summary, top, mouseX, mouseY);
            hovered = renderBody(graphics, y, bottom, mouseX, mouseY);
            if (statusShown) {
                graphics.text(font, TextFit.ellipsize(font, status.getString(), contentW),
                        contentX, statusY, statusColor, false);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        if (hovered != null) {
            graphics.setTooltipForNextFrame(font, CatalogRoutePreview.tooltip(hovered).stream()
                    .map(Component::getVisualOrderText).toList(), mouseX, mouseY);
        }
    }

    private int renderHeader(GuiGraphicsExtractor graphics, CatalogRouteSummary summary, int y,
                             int mouseX, int mouseY) {
        int right = contentX + contentW;
        int iconTop = y - 1;
        RouteIcons.slotted(graphics, summary.displayIcon(), contentX, iconTop, HEADER_ICON, 32);
        int x = contentX + HEADER_ICON + GAP;
        int available = Math.max(20, right - x);
        int chipsW = 0;
        if (summary.hasTag(CatalogRouteSummary.TAG_MINING_CULT)) {
            chipsW = CatalogRouteRowButton.miningCultWidth(font) + GAP;
            int pillX = right - chipsW + GAP;
            CatalogRouteRowButton.drawMiningCult(graphics, font, pillX, y);
            CatalogRouteRowButton.miningCultTooltip(graphics, font, pillX, y, mouseX, mouseY);
        }
        if (summary.visibility() == CatalogPublishRequest.Visibility.UNLISTED) {
            String unlisted = Component.translatable("waypointer.screen.route_publish.visibility.unlisted").getString();
            int w = GuiTokens.chipWidth(font, unlisted);
            int chipX = right - chipsW - w;
            GuiTokens.drawChip(graphics, font, unlisted, chipX, y - 2, TEXT_DIM);
            if (mouseX >= chipX && mouseX < chipX + w && mouseY >= y - 2 && mouseY < y - 2 + GuiTokens.CHIP_H) {
                graphics.setTooltipForNextFrame(font, font.split(Component.translatable(
                        "waypointer.screen.catalog_install.unlisted"), 200), mouseX, mouseY);
            }
            chipsW += w + GAP;
        }
        Component title = TextFit.boldEllipsized(font, summary.title(), available - chipsW);
        graphics.text(font, title, x, y, TEXT, false);
        y += LINE_H + 3;
        detailText = CatalogDetailText.of(detailText, font, summary, available, descriptionWidth());
        detailText.drawMeta(graphics, font, x, y, mouseX, mouseY);
        y += LINE_H + 1;
        detailText.drawFacts(graphics, font, x, y, mouseX, mouseY);
        y = Math.max(y + LINE_H, iconTop + HEADER_ICON) + GAP;
        Component stateLine = tooNew != null && prepared == null
                ? RouteCatalogScreen.requiresLine(tooNew.requiredModVersion())
                : installState == null ? null : RouteCatalogScreen.installStateLine(installState, summary);
        if (stateLine != null) {
            boolean attention = prepared == null || RouteCatalogScreen.needsAttention(installState.action());
            y += GuiTokens.drawNotice(graphics, font, contentX, y, contentW,
                    attention ? Icons.Icon.WARNING : Icons.Icon.CHECK, stateLine,
                    attention ? Theme.WARNING : Theme.SUCCESS, 2) + GAP;
        }
        return y;
    }

    private CatalogRoutePreview.Point renderBody(GuiGraphicsExtractor graphics,
                                                 int top, int bottom, int mouseX, int mouseY) {
        int right = contentX + contentW;
        CatalogRoutePreview.Point hovered = null;
        if (bottom - top < LINE_H) return null;
        if (contentW >= SIDE_BY_SIDE_W) {
            // An even split: the description column is as wide as the map, not squeezed beside it.
            int mapRight = mapRight();
            if (bottom - top >= 40) hovered = drawMap(graphics, contentX, top, mapRight, bottom, mouseX, mouseY);
            drawDescription(graphics, mapRight + GAP_SECTION, top, right, bottom);
        } else {
            int mapH = Math.min(160, (bottom - top) * 55 / 100);
            if (mapH >= 40) {
                hovered = drawMap(graphics, contentX, top, right, top + mapH, mouseX, mouseY);
                top += mapH + GAP;
            }
            drawDescription(graphics, contentX, top, right, bottom);
        }
        return hovered;
    }

    private CatalogRoutePreview.Point drawMap(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2,
                                              int mouseX, int mouseY) {
        if (preview != null) return preview.render(graphics, font, x1, y1, x2, y2, mouseX, mouseY);
        CatalogRoutePreview.drawPlaceholder(graphics, font, x1, y1, x2, y2, prepared == null);
        return null;
    }

    /** An even split: the description column is as wide as the map, not squeezed beside it. */
    private int mapRight() {
        return contentX + (contentW - GAP_SECTION) / 2;
    }

    private int descriptionWidth() {
        int left = contentW >= SIDE_BY_SIDE_W ? mapRight() + GAP_SECTION : contentX;
        return Math.max(1, contentX + contentW - left - GAP);
    }

    private void drawDescription(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2) {
        graphics.text(font, Component.translatable("waypointer.screen.route_publish.field.description"),
                x1, y1, TEXT_MUTED, false);
        y1 += LINE_H + 2;
        int height = (y2 - y1) / LINE_H * LINE_H;
        descriptionX1 = x1;
        descriptionY1 = y1;
        descriptionX2 = x2;
        descriptionY2 = y1 + height;
        if (height < LINE_H) return;
        List<FormattedCharSequence> lines = detailText.description();
        int contentHeight = lines.size() * LINE_H;
        descriptionScroll.setBounds(height, contentHeight);
        int offset = descriptionScroll.offset();
        graphics.enableScissor(x1, y1, x2, y1 + height);
        for (int i = offset / LINE_H; i < lines.size(); i++) {
            int lineY = y1 + i * LINE_H - offset;
            if (lineY >= y1 + height) break;
            graphics.text(font, lines.get(i), x1, lineY, detailText.descriptionEmpty() ? TEXT_MUTED : TEXT_DIM, false);
        }
        graphics.disableScissor();
        descriptionScroll.drawBar(graphics, x2, y1, height, false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputCompat.MOUSE_BUTTON_LEFT
                && descriptionScroll.pressBar(event.x(), event.y())) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (descriptionScroll.dragBar(event.y())) return true;
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (descriptionScroll.releaseBar()) return true;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (descriptionScroll.canScroll() && mouseX >= descriptionX1 && mouseX < descriptionX2
                && mouseY >= descriptionY1 && mouseY < descriptionY2) {
            descriptionScroll.scroll(scrollY, LINE_H * 2);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private static void runOnClient(Runnable action) {
        Minecraft.getInstance().execute(action);
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public void removed() {
        requests.deactivate();
        if (phase == Phase.LOADING) requested = false;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
