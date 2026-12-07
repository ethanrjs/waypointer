package com.babbur.waypointer.screen;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.catalog.CatalogErrors;
import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.catalog.CatalogRouteInstaller;
import com.babbur.waypointer.catalog.CatalogRouteTooNewException;
import com.babbur.waypointer.catalog.InstallTokenStore;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.dungeon.DungeonRoutePacks;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.SUCCESS;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.ui.Theme.WARNING;
import static com.babbur.waypointer.screen.GuiTokens.styledButton;

/**
 * The dungeon route pack manager: every pack with what it covers and whether it is in use, and
 * for packs from the route catalog, whether a newer version is published, with an update in place
 * that keeps the pack's own looks and which rooms are on.
 */
final class DungeonRoutePacksScreen extends Screen {

    private static final int PANEL_MAX_W = 480;
    private static final int PANEL_MARGIN = 8;
    private static final int ROW_PITCH = 34;
    private static final int HEADER_H = 32;
    private static final int ICON_BTN_W = 22;
    private static final int STATE_BAR_W = 2;
    /** A catalog check is reused for this long, so reopening the screen does not ask again. */
    private static final long CHECK_MAX_AGE_MS = 10 * 60_000L;

    /** What the catalog says about a pack's route. */
    enum Status { CHECKING, CURRENT, UPDATE, UPDATING, UPDATED, TOO_NEW, FAILED }

    record Check(Status status, int version, CatalogRouteInstaller.PreparedRoute prepared, long checkedAt) {
        static Check of(Status status) {
            return new Check(status, 0, null, System.currentTimeMillis());
        }
    }

    /** Shared by every opening of the screen; keyed by catalog route id. */
    private static final Map<String, Check> CHECKS = new ConcurrentHashMap<>();

    private final Screen parent;
    private final ClientServices services;
    private final ActiveGroupManager manager;
    private final RouteCatalogClient catalogClient;

    private List<DungeonRoutePacks.Pack> packs = List.of();
    /** Scrolls in whole rows. */
    private final ScrollState scroll = new ScrollState();
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int rowsTop;
    private int visibleRows;
    private int textRight;
    private final Map<FocusKey, Button> focusTargets = new HashMap<>();
    private FocusKey restoreFocus;

    DungeonRoutePacksScreen(Screen parent, ClientServices services) {
        super(Component.translatable("waypointer.dungeon.packs.title"));
        this.parent = parent;
        this.services = services;
        this.manager = services.manager();
        this.catalogClient = RouteCatalogClient.production();
    }

    @Override
    protected void init() {
        packs = DungeonRoutePacks.list(manager.allGroups());
        checkForUpdates();
        focusTargets.clear();
        panelW = Math.min(PANEL_MAX_W, Math.max(280, width - PANEL_MARGIN * 2));
        int footerH = BTN_H + GAP * 2;
        int wantedH = HEADER_H + Math.max(1, packs.size()) * ROW_PITCH + footerH + GAP;
        panelH = Math.min(height - PANEL_MARGIN * 2, wantedH);
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        rowsTop = panelY + HEADER_H;
        visibleRows = Math.max(1, (panelY + panelH - footerH - rowsTop) / ROW_PITCH);
        scroll.setBounds(visibleRows, packs.size());
        int scrollRows = scroll.offset();

        int buttonsRight = panelX + panelW - GAP_SECTION;
        Component use = Component.translatable("waypointer.dungeon.packs.use");
        Component hide = Component.translatable("waypointer.dungeon.packs.hide");
        Component update = Component.translatable("waypointer.screen.route_catalog.update");
        int toggleW = GuiTokens.iconButtonWidth(font, font.width(use) > font.width(hide) ? use : hide,
                Icons.Icon.EYE);
        int updateW = GuiTokens.iconButtonWidth(font, update, Icons.Icon.DOWNLOAD);
        // Room for every button a row can show, so names line up whichever ones it has.
        textRight = buttonsRight - ICON_BTN_W * 2 - toggleW - updateW - GAP_TIGHT * 3 - GAP;
        for (int row = 0; row < visibleRows && scrollRows + row < packs.size(); row++) {
            DungeonRoutePacks.Pack pack = packs.get(scrollRows + row);
            int y = rowsTop + row * ROW_PITCH + (ROW_PITCH - BTN_H) / 2;
            int x = buttonsRight;

            x -= ICON_BTN_W;
            GuiTokens.StyledButton delete = styledButton(x, y, ICON_BTN_W, BTN_H,
                    Component.translatable("waypointer.dungeon.packs.delete"), ignored -> confirmDelete(pack),
                    Tooltip.create(Component.translatable("waypointer.dungeon.packs.delete")), Icons.Icon.TRASH);
            delete.setIconOnly(true);
            addRenderableWidget(delete);
            focusTargets.put(new FocusKey(pack.key(), Role.DELETE), delete);

            CatalogRouteProvenance source = pack.catalogSource();
            if (source != null) {
                x -= ICON_BTN_W + GAP_TIGHT;
                GuiTokens.StyledButton view = styledButton(x, y, ICON_BTN_W, BTN_H,
                        Component.translatable("waypointer.dungeon.packs.view"),
                        ignored -> CatalogRouteInstallScreen.open(this, services, source.routeId()),
                        Tooltip.create(Component.translatable("waypointer.dungeon.packs.view")), Icons.Icon.GLOBE);
                view.setIconOnly(true);
                addRenderableWidget(view);
                focusTargets.put(new FocusKey(pack.key(), Role.VIEW), view);
            }

            boolean active = pack.state() == DungeonRoutePacks.State.ACTIVE;
            x -= toggleW + GAP_TIGHT;
            Button toggle = styledButton(x, y, toggleW, BTN_H,
                    active ? hide : use,
                    ignored -> {
                        if (active) DungeonRoutePacks.hide(manager, pack);
                        else DungeonRoutePacks.activate(manager, pack);
                        rebuildKeepingFocus();
                    },
                    null, active ? Icons.Icon.EYE_OFF : Icons.Icon.EYE);
            addRenderableWidget(toggle);
            focusTargets.put(new FocusKey(pack.key(), Role.TOGGLE), toggle);

            Check check = check(pack);
            if (check != null && (check.status() == Status.UPDATE || check.status() == Status.UPDATING)) {
                x -= updateW + GAP_TIGHT;
                Button updateButton = styledButton(x, y, updateW, BTN_H,
                        GuiTokens.colored(update, ACCENT), ignored -> update(pack),
                        Tooltip.create(Component.translatable("waypointer.dungeon.packs.update.tooltip",
                                source.routeVersion(), check.version())),
                        Icons.Icon.DOWNLOAD);
                updateButton.active = check.status() == Status.UPDATE;
                addRenderableWidget(updateButton);
                focusTargets.put(new FocusKey(pack.key(), Role.UPDATE), updateButton);
            }
        }

        Component doneLabel = Component.translatable("gui.done");
        int doneW = Math.max(70, font.width(doneLabel) + 18);
        int footerY = panelY + panelH - BTN_H - GAP;
        Button done = styledButton(panelX + panelW - GAP_SECTION - doneW,
                footerY, doneW, BTN_H, doneLabel, ignored -> onClose(), null);
        addRenderableWidget(done);
        focusTargets.put(FocusKey.DONE, done);

        Component browse = Component.translatable("waypointer.dungeon.packs.browse");
        int browseW = GuiTokens.iconButtonWidth(font, browse, Icons.Icon.SEARCH);
        addRenderableWidget(styledButton(panelX + GAP_SECTION, footerY, browseW, BTN_H, browse,
                ignored -> RouteCatalogScreen.open(this, services),
                Tooltip.create(Component.translatable("waypointer.dungeon.packs.browse.tooltip")), Icons.Icon.SEARCH));

        List<DungeonRoutePacks.Pack> updatable = updatable();
        if (updatable.size() > 1) {
            Component all = Component.translatable("waypointer.dungeon.packs.update_all", updatable.size());
            int allW = GuiTokens.iconButtonWidth(font, all, Icons.Icon.DOWNLOAD);
            addRenderableWidget(styledButton(panelX + GAP_SECTION + browseW + GAP_TIGHT, footerY, allW, BTN_H,
                    GuiTokens.colored(all, ACCENT), ignored -> updatable().forEach(this::update), null,
                    Icons.Icon.DOWNLOAD));
        }
    }

    // Updates ------------------------------------------------------------------------------------

    /** The pack's check, judged against the version installed now (it may have been updated elsewhere). */
    private Check check(DungeonRoutePacks.Pack pack) {
        CatalogRouteProvenance source = pack.catalogSource();
        Check check = source == null ? null : CHECKS.get(source.routeId());
        if (check != null && check.status() == Status.UPDATE && check.version() <= source.routeVersion()) {
            return new Check(Status.CURRENT, check.version(), null, check.checkedAt());
        }
        return check;
    }

    private List<DungeonRoutePacks.Pack> updatable() {
        List<DungeonRoutePacks.Pack> out = new ArrayList<>();
        for (DungeonRoutePacks.Pack pack : packs) {
            Check check = check(pack);
            if (check != null && check.status() == Status.UPDATE) out.add(pack);
        }
        return out;
    }

    /** Asks the catalog about every catalog pack not checked recently. */
    private void checkForUpdates() {
        long now = System.currentTimeMillis();
        for (DungeonRoutePacks.Pack pack : packs) {
            CatalogRouteProvenance source = pack.catalogSource();
            if (source == null || !source.apiRoot().equals(CatalogRouteProvenance.normalizeApiRoot(
                    catalogClient.apiRoot()))) continue;
            Check known = CHECKS.get(source.routeId());
            if (known != null && (known.status() == Status.CHECKING || known.status() == Status.UPDATING
                    || now - known.checkedAt() < CHECK_MAX_AGE_MS)) continue;
            String routeId = source.routeId();
            CHECKS.put(routeId, Check.of(Status.CHECKING));
            try {
                catalogClient.getRoute(routeId)
                        .thenApplyAsync(CatalogRouteInstaller::prepare)
                        .whenComplete((prepared, failure) -> Minecraft.getInstance().execute(
                                () -> onChecked(routeId, source.routeVersion(), prepared, failure)));
            } catch (RuntimeException failure) {
                onChecked(routeId, source.routeVersion(), null, failure);
            }
        }
    }

    private void onChecked(String routeId, int localVersion, CatalogRouteInstaller.PreparedRoute prepared,
                           Throwable failure) {
        long now = System.currentTimeMillis();
        if (failure != null || prepared == null) {
            if (failure != null) CatalogFailures.record("pack update check", routeId, failure);
            boolean tooNew = CatalogErrors.unwrap(failure) instanceof CatalogRouteTooNewException;
            CHECKS.put(routeId, new Check(tooNew ? Status.TOO_NEW : Status.FAILED, 0, null, now));
        } else {
            int latest = prepared.summary().version();
            CHECKS.put(routeId, latest > localVersion
                    ? new Check(Status.UPDATE, latest, prepared, now)
                    : new Check(Status.CURRENT, latest, null, now));
        }
        if (minecraft != null && MinecraftCompat.screen(minecraft) == this) rebuildKeepingFocus();
    }

    /** Installs the newer version over the pack; looks, folders and which rooms are on carry over. */
    private void update(DungeonRoutePacks.Pack pack) {
        CatalogRouteProvenance source = pack.catalogSource();
        Check check = check(pack);
        if (source == null || check == null || check.status() != Status.UPDATE || check.prepared() == null) return;
        boolean wasHidden = pack.state() == DungeonRoutePacks.State.HIDDEN;
        CHECKS.put(source.routeId(), new Check(Status.UPDATING, check.version(), check.prepared(), check.checkedAt()));
        try {
            CatalogRouteInstaller.install(manager, catalogClient.apiRoot(), check.prepared());
            catalogClient.recordInstall(source.routeId(), InstallTokenStore.shared().tokenFor(source.routeId()));
            CHECKS.put(source.routeId(), new Check(Status.UPDATED, check.version(), null, System.currentTimeMillis()));
            if (wasHidden) {
                // An update never turns a hidden pack back on.
                DungeonRoutePacks.list(manager.allGroups()).stream()
                        .filter(updated -> source.routeId().equals(updated.catalogSource() == null
                                ? null : updated.catalogSource().routeId()))
                        .findFirst().ifPresent(updated -> DungeonRoutePacks.hide(manager, updated));
            }
        } catch (RuntimeException failure) {
            CatalogFailures.record("pack update", source.routeId(), failure);
            Waypointer.LOGGER.warn("Could not update dungeon route pack {}", source.routeId(), failure);
            CHECKS.put(source.routeId(), new Check(Status.FAILED, check.version(), null, System.currentTimeMillis()));
        }
        rebuildKeepingFocus();
    }

    // Focus --------------------------------------------------------------------------------------

    /**
     * Rebuilding would move keyboard focus to the first row, where the next Enter acts on the wrong
     * pack. Focus returns to the same control of the same pack; when that pack is gone it goes to
     * Done, never to another pack's delete button.
     */
    private void rebuildKeepingFocus() {
        restoreFocus = focusKey(getFocused());
        try {
            rebuildWidgets();
        } finally {
            restoreFocus = null;
        }
    }

    private FocusKey focusKey(GuiEventListener focused) {
        if (focused == null) return null;
        for (Map.Entry<FocusKey, Button> entry : focusTargets.entrySet()) {
            if (entry.getValue() == focused) return entry.getKey();
        }
        return null;
    }

    @Override
    protected void setInitialFocus() {
        if (restoreFocus != null) {
            Button target = focusTargets.getOrDefault(restoreFocus, focusTargets.get(FocusKey.DONE));
            if (target != null) {
                setInitialFocus(target);
                return;
            }
        }
        super.setInitialFocus();
    }

    private void confirmDelete(DungeonRoutePacks.Pack pack) {
        ConfirmDialogScreen.askDestructive(this,
                Component.translatable("waypointer.dungeon.packs.delete.title", packName(pack)),
                Component.translatable("waypointer.dungeon.packs.delete.message", pack.routeCount()),
                Component.translatable("waypointer.dungeon.packs.delete"),
                () -> DungeonRoutePacks.delete(manager, pack));
    }

    // Text ---------------------------------------------------------------------------------------

    static Component packName(DungeonRoutePacks.Pack pack) {
        if (pack.unlabeled()) return Component.translatable("waypointer.dungeon.packs.unlabeled");
        if (pack.name().isBlank()) return Component.translatable("waypointer.dungeon.packs.unnamed");
        return Component.literal(pack.name());
    }

    static Component packDetail(DungeonRoutePacks.Pack pack) {
        Component rooms = Component.translatable("waypointer.dungeon.packs.rooms", pack.roomCount());
        Component state = switch (pack.state()) {
            case ACTIVE -> Component.translatable("waypointer.dungeon.packs.state.active");
            case HIDDEN -> Component.translatable("waypointer.dungeon.packs.state.hidden");
            case PARTLY_ACTIVE -> Component.translatable(
                    "waypointer.dungeon.packs.state.partly", pack.activeRoomCount());
        };
        return Component.empty().append(rooms).append(" · ").append(state);
    }

    /** Where the pack came from and, for a catalog pack, whether it is up to date. */
    private Component sourceLine(DungeonRoutePacks.Pack pack) {
        CatalogRouteProvenance source = pack.catalogSource();
        if (source == null) {
            return Component.translatable(pack.unlabeled()
                    ? "waypointer.dungeon.packs.source.local" : "waypointer.dungeon.packs.source.imported");
        }
        Check check = check(pack);
        Status status = check == null ? Status.CHECKING : check.status();
        return Component.translatable("waypointer.dungeon.packs.source.catalog", source.routeVersion(),
                Component.translatable("waypointer.dungeon.packs.status." + status.name().toLowerCase(Locale.ROOT),
                        check == null ? 0 : check.version()));
    }

    private int sourceColor(DungeonRoutePacks.Pack pack) {
        Check check = check(pack);
        if (check == null) return TEXT_MUTED;
        return switch (check.status()) {
            case UPDATE, UPDATING -> ACCENT;
            case UPDATED -> SUCCESS;
            case TOO_NEW, FAILED -> WARNING;
            default -> TEXT_MUTED;
        };
    }

    private static int stateColor(DungeonRoutePacks.State state) {
        return switch (state) {
            case ACTIVE -> SUCCESS;
            case PARTLY_ACTIVE -> WARNING;
            case HIDDEN -> 0;
        };
    }

    // Rendering ----------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(g, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        int scrollRows = scroll.offset();

        int textX = panelX + GAP_SECTION;
        int titleY = panelY + GAP;
        g.text(font, getTitle(), textX, titleY, TEXT, false);
        Component summary = summary();
        g.text(font, summary, panelX + panelW - GAP_SECTION - font.width(summary), titleY, TEXT_MUTED, false);
        g.fill(textX, titleY + font.lineHeight + GAP_TIGHT,
                panelX + panelW - GAP_SECTION, titleY + font.lineHeight + GAP_TIGHT + 1, ACCENT);

        if (packs.isEmpty()) {
            g.text(font, Component.translatable("waypointer.dungeon.packs.empty"),
                    textX, rowsTop + GAP, TEXT_DIM, false);
            g.text(font, Component.translatable("waypointer.dungeon.packs.empty.hint"),
                    textX, rowsTop + GAP + font.lineHeight + GAP_TIGHT, TEXT_MUTED, false);
        }
        for (int row = 0; row < visibleRows && scrollRows + row < packs.size(); row++) {
            DungeonRoutePacks.Pack pack = packs.get(scrollRows + row);
            int y = rowsTop + row * ROW_PITCH;
            if (((scrollRows + row) & 1) == 1) {
                g.fill(panelX + GAP, y, panelX + panelW - GAP, y + ROW_PITCH, SURFACE_SUBTLE);
            }
            if (row > 0) g.fill(panelX + GAP, y, panelX + panelW - GAP, y + 1, BORDER);
            int bar = stateColor(pack.state());
            if (bar != 0) g.fill(panelX + GAP, y + 3, panelX + GAP + STATE_BAR_W, y + ROW_PITCH - 3, bar);

            boolean hidden = pack.state() == DungeonRoutePacks.State.HIDDEN;
            int nameWidth = Math.max(20, textRight - textX);
            g.text(font, TextFit.ellipsize(font, packName(pack).getString(), nameWidth),
                    textX, y + 3, hidden ? TEXT_DIM : TEXT, false);
            String detail = TextFit.ellipsize(font, packDetail(pack).getString(), nameWidth);
            int detailColor = pack.state() == DungeonRoutePacks.State.ACTIVE ? SUCCESS : TEXT_MUTED;
            g.text(font, detail, textX, y + 13, detailColor, false);
            g.text(font, TextFit.ellipsize(font, sourceLine(pack).getString(), nameWidth),
                    textX, y + 23, sourceColor(pack), false);
        }
        scroll.drawBar(g, panelX + panelW - GAP_TIGHT, rowsTop, visibleRows * ROW_PITCH, false);
        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    private Component summary() {
        int active = 0;
        for (DungeonRoutePacks.Pack pack : packs) {
            if (pack.state() != DungeonRoutePacks.State.HIDDEN) active++;
        }
        int updates = updatable().size();
        Component counts = Component.translatable("waypointer.dungeon.packs.summary", packs.size(), active);
        if (updates == 0) return counts;
        return Component.empty().append(counts).append(" · ")
                .append(GuiTokens.colored(Component.translatable("waypointer.dungeon.packs.summary.updates", updates),
                        ACCENT));
    }

    // Input --------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputCompat.MOUSE_BUTTON_LEFT) {
            int before = scroll.offset();
            if (scroll.pressBar(event.x(), event.y())) {
                if (scroll.offset() != before) rebuildKeepingFocus();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        int before = scroll.offset();
        if (scroll.dragBar(event.y())) {
            // The rows are widgets placed by init(), so a new offset rebuilds them, as the wheel does.
            if (scroll.offset() != before) rebuildKeepingFocus();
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
        if (scroll.canScroll() && vertical != 0) {
            if (scroll.scroll(vertical, 1)) rebuildKeepingFocus();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void onClose() {
        MinecraftCompat.setScreen(minecraft, parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum Role { UPDATE, TOGGLE, VIEW, DELETE, DONE }

    private record FocusKey(String packKey, Role role) {
        static final FocusKey DONE = new FocusKey("", Role.DONE);
    }
}
