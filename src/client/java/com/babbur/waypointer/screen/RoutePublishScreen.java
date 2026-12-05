package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.i18n.Counts;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.MinecraftAccountAutoLink;
import com.babbur.waypointer.catalog.MinecraftClientSession;
import com.babbur.waypointer.catalog.MinecraftLinkException;
import com.babbur.waypointer.catalog.MinecraftSession;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static com.babbur.waypointer.screen.GuiTokens.ACCENT;
import static com.babbur.waypointer.screen.GuiTokens.BTN_H;
import static com.babbur.waypointer.screen.GuiTokens.BORDER;
import static com.babbur.waypointer.screen.GuiTokens.GAP;
import static com.babbur.waypointer.screen.GuiTokens.GAP_SECTION;
import static com.babbur.waypointer.screen.GuiTokens.GAP_TIGHT;
import static com.babbur.waypointer.screen.GuiTokens.PAD_OUTER;
import static com.babbur.waypointer.screen.GuiTokens.SURFACE;
import static com.babbur.waypointer.screen.GuiTokens.TEXT;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_MUTED;
import static com.babbur.waypointer.compat.InputCompat.KEY_ENTER;
import static com.babbur.waypointer.compat.InputCompat.KEY_KP_ENTER;

public final class RoutePublishScreen extends Screen implements RoutePickerHost {
    private static final int PANEL_MARGIN = 16;
    private static final int LINE_H = 10;
    private static final int LABEL_H = LINE_H + GAP_TIGHT;
    private static final int FIELD_GAP = 12;
    private static final int TIGHT_FIELD_GAP = 6;
    private static final int DESCRIPTION_H = 64;
    private static final int MIN_DESCRIPTION_H = 26;
    private static final int LIST_ROW_H = PublishRouteList.ROW_H;
    private static final int LIST_PAD = PublishRouteList.PAD;
    private static final int MAX_LIST_ROWS = 4;
    private static final int CHOICE_H = 128;
    private static final int MIN_CHOICE_H = 56;

    private static final int TIGHT_HEIGHT = 340;

    private static final int FORM_W_TARGET = 392;
    private static final int FORM_W_MIN = 176;
    private static final int STATUS_LINES = 2;
    private static final int PROGRESS_STATUS_LINES = 3;
    private static final int COUNTER_AT_PERCENT = 75;

    private static final int TITLE_MAX = CatalogPublishFormModel.TITLE_MAX;
    private static final int DESCRIPTION_MIN = CatalogPublishFormModel.DESCRIPTION_MIN;
    private static final int DESCRIPTION_MAX = CatalogPublishFormModel.DESCRIPTION_MAX;

    private static final int STATUS_OK = GuiTokens.SUCCESS;
    private static final int STATUS_ERROR = GuiTokens.DANGER;


    private enum StatusKind { INFO, BUSY, OK, ERROR }

    private final Screen parent;
    private final WaypointerConfig config;
    private final WaypointGroup group;
    private final RouteCatalogClient catalogClient;
    private final PublisherIdentityStore identityStore;
    private final CatalogPublicationRegistry publicationRegistry;
    private final CatalogPublishSession session;
    private final CatalogPublishFormModel form;
    private final RoutePublishFlow flow = new RoutePublishFlow();
    private final PublishStepper stepper = new PublishStepper();

    private CatalogPublishSession.Snapshot publishState;
    private boolean normalizingDescription;
    private Component statusText = Component.empty();
    private StatusKind statusKind = StatusKind.INFO;
    private boolean initializing;
    private boolean screenActive;
    private Runnable removeSessionListener = () -> { };

    private EditBox titleBox;
    private MultiLineEditBox descriptionBox;
    private Button addRoutesButton;
    private PublishChoiceTile publicTile;
    private PublishChoiceTile unlistedTile;
    private Button copyButton;
    private Button backButton;
    private Button manageButton;
    private Button primaryButton;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int contentX;
    private int contentW;
    private int titleY;
    private int pagesY;
    private int bodyTop;
    private int bodyBottom;
    private int fieldGap;
    private int descriptionH = DESCRIPTION_H;
    private int routesY;
    private int listY;
    private int listRows;
    private int paintNoticeY;
    private boolean showPaintNotice;
    private int choiceY;
    private int choiceH;
    private int choicePromptY;
    private PublishStepper.Size stepperSize = PublishStepper.Size.LARGE;
    private int stepperY;
    private int progressStatusY;
    private int progressStatusLines;
    private int statusY;
    private int statusLines;
    private int footerY;
    private int columnW;

    public RoutePublishScreen(
            Screen parent, WaypointerConfig config, WaypointGroup group,
            RouteCatalogClient catalogClient, PublisherIdentityStore identityStore) {
        this(parent, config, group, catalogClient, identityStore,
                CatalogPublicationRegistry.nextToIdentity(identityStore));
    }

    RoutePublishScreen(
            Screen parent, WaypointerConfig config, WaypointGroup group,
            RouteCatalogClient catalogClient, PublisherIdentityStore identityStore,
            CatalogPublicationRegistry publicationRegistry) {
        super(Component.translatable("waypointer.screen.route_publish.title"));
        this.parent = parent;
        this.config = config;
        this.group = group;
        this.catalogClient = catalogClient;
        this.identityStore = identityStore;
        this.publicationRegistry = publicationRegistry;
        this.session = new CatalogPublishSession(
                group, catalogClient, identityStore, publicationRegistry);
        this.form = session.form();
        if (form.title().isBlank()) form.setTitle(displayRouteName(group));
        this.publishState = session.snapshot();
    }

    public static void open(Screen parent, WaypointerConfig config, WaypointGroup group) {
        if (group == null || group.temp() || group.runtimeOnly()) return;
        MinecraftAccountAutoLink.onPublishingScreenOpened();
        MinecraftCompat.setScreen(Minecraft.getInstance(), new RoutePublishScreen(
                parent, config, group, RouteCatalogClient.production(),
                PublisherIdentityStore.defaultLocation(),
                CatalogPublicationRegistry.defaultLocation()));
    }

    static void open(Screen parent, WaypointerConfig config, List<WaypointGroup> groups) {
        if (!CatalogPublishFormModel.eligibleBundle(groups)) return;
        MinecraftAccountAutoLink.onPublishingScreenOpened();
        RoutePublishScreen screen = new RoutePublishScreen(parent, config, groups.getFirst(),
                RouteCatalogClient.production(), PublisherIdentityStore.defaultLocation(),
                CatalogPublicationRegistry.defaultLocation());
        screen.addRoutes(groups);
        MinecraftCompat.setScreen(Minecraft.getInstance(), screen);
    }

    @Override
    protected void init() {
        screenActive = true;
        initializing = true;
        titleBox = null;
        descriptionBox = null;
        addRoutesButton = null;
        publicTile = null;
        unlistedTile = null;
        copyButton = null;
        applySessionState(session.snapshot());

        computeLayout();
        switch (flow.page()) {
            case DETAILS -> buildDetails();
            case VISIBILITY -> buildVisibility();
            case PROGRESS -> buildProgress();
        }
        buildFooter();

        initializing = false;
        removeSessionListener.run();
        removeSessionListener = session.addListener(this::sessionChanged);
        refreshControlState();
        setInitialFocus(switch (flow.page()) {
            case DETAILS -> titleBox.getValue().isEmpty() ? titleBox : primaryButton;
            case VISIBILITY -> form.visibility() == CatalogPublishRequest.Visibility.PUBLIC
                    ? publicTile : unlistedTile;
            case PROGRESS -> copyButton != null && copyButton.visible ? copyButton : primaryButton;
        });
    }

    private void computeLayout() {
        boolean tight = height < TIGHT_HEIGHT;
        int margin = tight ? GAP : PANEL_MARGIN;
        int pad = tight ? GAP : PAD_OUTER;
        fieldGap = tight ? TIGHT_FIELD_GAP : FIELD_GAP;
        statusLines = tight ? 1 : STATUS_LINES;
        showPaintNotice = form.groups().stream().anyMatch(RoutePublishScreen::customPaintOmitted);

        contentW = Math.min(FORM_W_TARGET, Math.max(FORM_W_MIN, width - (margin + pad) * 2));
        columnW = Math.max(1, (contentW - GAP * 2) / 3);

        int headerGap = tight ? GAP : GAP_SECTION;
        int chromeH = pad * 2 + LINE_H * 2 + headerGap + GAP + statusLines * LINE_H + GAP + BTN_H;
        int wantedRows = Math.min(form.groups().size(), MAX_LIST_ROWS);
        int desiredBody = detailsFixedHeight() + DESCRIPTION_H + wantedRows * LIST_ROW_H;

        // Every page shares the details page's panel, so moving between pages never jumps.
        panelW = contentW + pad * 2;
        panelH = Math.min(Math.max(0, height - margin * 2), chromeH + desiredBody);
        panelX = Math.max(0, (width - panelW) / 2);
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + pad;
        titleY = panelY + pad;
        pagesY = titleY + LINE_H + 1;
        bodyTop = pagesY + LINE_H + headerGap;
        footerY = panelY + panelH - pad - BTN_H;
        statusY = footerY - GAP - statusLines * LINE_H;
        bodyBottom = statusY - GAP;

        layoutDetails(wantedRows);
        layoutVisibility();
        layoutProgress(tight);
    }

    private int detailsFixedHeight() {
        return LABEL_H + BTN_H + fieldGap + LABEL_H + fieldGap + BTN_H + GAP_TIGHT + LIST_PAD * 2
                + (showPaintNotice ? GAP_TIGHT + LINE_H : 0);
    }

    private void layoutDetails(int wantedRows) {
        int flex = bodyBottom - bodyTop - detailsFixedHeight();
        if (showPaintNotice && flex < MIN_DESCRIPTION_H + LIST_ROW_H) {
            showPaintNotice = false;
            flex = bodyBottom - bodyTop - detailsFixedHeight();
        }
        descriptionH = Math.max(MIN_DESCRIPTION_H,
                Math.min(DESCRIPTION_H, flex - wantedRows * LIST_ROW_H));
        listRows = Math.max(1, Math.min(form.groups().size(), (flex - descriptionH) / LIST_ROW_H));
        routesY = bodyTop + LABEL_H + BTN_H + fieldGap + LABEL_H + descriptionH + fieldGap;
        listY = routesY + BTN_H + GAP_TIGHT;
        paintNoticeY = listY + LIST_PAD * 2 + listRows * LIST_ROW_H + GAP_TIGHT;
    }

    private void layoutVisibility() {
        // The question and its two answers sit together, centred in the page body.
        int available = bodyBottom - bodyTop - LABEL_H;
        choiceH = Math.max(Math.min(MIN_CHOICE_H, available), Math.min(CHOICE_H, available));
        choiceY = bodyTop + LABEL_H + Math.max(0, (available - choiceH) / 2);
        choicePromptY = choiceY - LABEL_H;
    }

    private void layoutProgress(boolean tight) {
        // The progress page has no separate status line: its messages sit under the steps.
        int top = bodyTop;
        int bottom = footerY - GAP;
        progressStatusLines = tight ? STATUS_LINES : PROGRESS_STATUS_LINES;
        int extras = GAP + progressStatusLines * LINE_H + GAP + BTN_H;
        stepperSize = PublishStepper.Size.fitting(contentW, bottom - top - extras);
        int block = stepperSize.height() + extras;
        stepperY = top + Math.max(0, (bottom - top - block) / 2);
        progressStatusY = stepperY + stepperSize.height() + GAP;
    }

    private void buildDetails() {
        int y = bodyTop + LABEL_H;
        titleBox = new EditBox(font, contentX, y, contentW, BTN_H,
                Component.translatable("waypointer.screen.route_publish.field.title"));
        titleBox.setMaxLength(TITLE_MAX);
        titleBox.setValue(form.title());
        titleBox.setResponder(value -> {
            if (initializing) return;
            form.setTitle(value);
        });
        addRenderableWidget(titleBox);
        y += BTN_H + fieldGap + LABEL_H;

        descriptionBox = MultiLineEditBox.builder()
                .setX(contentX)
                .setY(y)
                .build(font, contentW, descriptionH,
                        Component.translatable(
                                "waypointer.screen.route_publish.field.description"));
        descriptionBox.setValue(form.description());
        descriptionBox.setValueListener(value -> {
            if (initializing || normalizingDescription) return;
            String normalized = descriptionAfterEdit(form.description(), value);
            if (!normalized.equals(value)) {
                normalizingDescription = true;
                descriptionBox.setValue(normalized);
                normalizingDescription = false;
            }
            form.setDescription(normalized);
        });
        addRenderableWidget(descriptionBox);

        Component addLabel = Component.translatable(
                form.group().routeKind() == WaypointGroup.RouteKind.DUNGEON
                        ? "waypointer.screen.route_publish.action.add_room_routes"
                        : "waypointer.screen.route_publish.action.add_routes");
        int addW = Math.min(contentW / 2, GuiTokens.iconButtonWidth(font, addLabel, Icons.Icon.PLUS));
        addRoutesButton = GuiTokens.styledButton(contentX + contentW - addW, routesY, addW, BTN_H,
                addLabel, button -> addMoreRoutes(), null, Icons.Icon.PLUS);
        addRenderableWidget(addRoutesButton);
    }

    private void buildVisibility() {
        int tileW = (contentW - GAP) / 2;
        // Public is the default and sits on the left.
        publicTile = new PublishChoiceTile(contentX, choiceY, tileW, choiceH, Icons.Icon.GLOBE,
                Component.translatable("waypointer.screen.route_publish.visibility.public"),
                Component.translatable("waypointer.screen.route_publish.visibility.public.description"),
                () -> form.visibility() == CatalogPublishRequest.Visibility.PUBLIC,
                () -> chooseVisibility(CatalogPublishRequest.Visibility.PUBLIC));
        unlistedTile = new PublishChoiceTile(contentX + contentW - tileW, choiceY, tileW, choiceH,
                Icons.Icon.EYE_OFF,
                Component.translatable("waypointer.screen.route_publish.visibility.unlisted"),
                Component.translatable("waypointer.screen.route_publish.visibility.unlisted.description"),
                () -> form.visibility() == CatalogPublishRequest.Visibility.UNLISTED,
                () -> chooseVisibility(CatalogPublishRequest.Visibility.UNLISTED));
        addRenderableWidget(publicTile);
        addRenderableWidget(unlistedTile);
    }

    private void buildProgress() {
        Component label = Component.translatable("waypointer.screen.route_publish.action.copy");
        int copyW = Math.min(contentW, GuiTokens.iconButtonWidth(font, label, Icons.Icon.SHARE));
        copyButton = GuiTokens.styledButton(contentX + (contentW - copyW) / 2,
                progressStatusY + progressStatusLines * LINE_H + GAP,
                copyW, BTN_H, label, button -> copyPublishedCode(), null, Icons.Icon.SHARE);
        addRenderableWidget(copyButton);
    }

    private void buildFooter() {
        int gridX = contentX + Math.max(0, (contentW - (columnW * 3 + GAP * 2)) / 2);
        backButton = new GuiTokens.StyledButton(gridX, footerY, columnW, BTN_H,
                Component.translatable("gui.back"), button -> pressBack());
        addRenderableWidget(backButton);
        manageButton = GuiTokens.styledButton(gridX + columnW + GAP, footerY, columnW, BTN_H,
                Component.translatable("waypointer.screen.route_publish.action.manage"),
                button -> PublishedRoutesScreen.open(
                        this, catalogClient, identityStore, publicationRegistry),
                null, Icons.Icon.ROUTE);
        addRenderableWidget(manageButton);
        // Only a warning earns a tooltip here: custom paint is left out of published routes.
        Component publishTooltip = form.groups().stream().anyMatch(RoutePublishScreen::customPaintOmitted)
                ? paintOmittedNotice() : null;
        primaryButton = new GuiTokens.StyledButton(gridX + (columnW + GAP) * 2, footerY, columnW,
                BTN_H, Component.empty(), button -> pressPrimary());
        if (publishTooltip != null && flow.page() == RoutePublishFlow.Page.VISIBILITY) {
            primaryButton.setTooltip(Tooltip.create(publishTooltip));
        }
        addRenderableWidget(primaryButton);
    }

    private RoutePublishFlow.Footer footer() {
        return RoutePublishFlow.footer(flow.page(), publishState, form.valid());
    }

    private void pressBack() {
        RoutePublishFlow.Footer footer = footer();
        if (footer.backEnabled()) follow(footer.back());
    }

    private void follow(RoutePublishFlow.Back back) {
        if (back == null) return;
        if (back == RoutePublishFlow.Back.CLOSE) {
            if (canNavigateBack(publishState.phase())) MinecraftCompat.setScreen(minecraft, parent);
            return;
        }
        showPage(RoutePublishFlow.target(back));
    }

    private void showPage(RoutePublishFlow.Page page) {
        if (page == null || page == flow.page()) return;
        flow.goTo(page);
        rebuildWidgets();
    }

    private void pressPrimary() {
        RoutePublishFlow.Footer footer = footer();
        if (!footer.primaryEnabled()) return;
        switch (footer.primary()) {
            case NEXT -> {
                if (flow.next(form.valid())) rebuildWidgets();
            }
            case PUBLISH, PUBLISH_AGAIN, RETRY -> publish();
            case BUSY -> {
            }
            case DONE -> follow(RoutePublishFlow.Back.CLOSE);
            case EDIT_DETAILS -> showPage(RoutePublishFlow.Page.DETAILS);
            case CHANGE_VISIBILITY -> showPage(RoutePublishFlow.Page.VISIBILITY);
        }
    }

    private void publish() {
        switch (RoutePublishUiState.primaryAction(publishState.phase())) {
            case NONE -> {
            }
            case BEGIN_PUBLISH -> session.beginPublish();
        }
    }

    private Component primaryLabel(RoutePublishFlow.Primary primary) {
        return switch (primary) {
            case NEXT -> Component.translatable("waypointer.screen.route_publish.action.next");
            case PUBLISH -> Component.translatable("waypointer.screen.route_publish.action.publish");
            case PUBLISH_AGAIN -> Component.translatable(
                    "waypointer.screen.route_publish.action.publish_again");
            case BUSY -> busyLabel();
            case DONE -> Component.translatable("gui.done");
            case RETRY -> Component.translatable("waypointer.screen.route_publish.action.retry");
            case EDIT_DETAILS -> Component.translatable(
                    "waypointer.screen.route_publish.action.edit_details");
            case CHANGE_VISIBILITY -> Component.translatable(
                    "waypointer.screen.route_publish.action.change_visibility");
        };
    }

    private static Icons.Icon primaryIcon(RoutePublishFlow.Primary primary) {
        return switch (primary) {
            case NEXT -> Icons.Icon.ARROW_RIGHT;
            case PUBLISH, PUBLISH_AGAIN, BUSY -> Icons.Icon.UPLOAD;
            case DONE -> Icons.Icon.CHECK;
            case RETRY -> Icons.Icon.RESET;
            case EDIT_DETAILS -> Icons.Icon.PENCIL;
            case CHANGE_VISIBILITY -> Icons.Icon.GLOBE;
        };
    }

    private Component busyLabel() {
        Component verifying = Component.translatable("waypointer.screen.route_publish.action.verifying");
        if (publishState.phase() == CatalogPublishSession.Phase.VERIFYING_ACCOUNT
                && (font == null || font.width(verifying) + 10 <= columnW)) {
            return verifying;
        }
        Component reviewing = Component.translatable(
                "waypointer.screen.route_publish.action.waiting_for_review");
        // A narrow footer keeps the shorter label; the step row still says which wait it is.
        boolean showReviewing = stepper.shownStage() == PublishStepper.Stage.REVIEWING
                && (font == null || font.width(reviewing) + 10 <= columnW);
        return showReviewing ? reviewing
                : Component.translatable("waypointer.screen.route_publish.action.publishing");
    }

    private void addMoreRoutes() {
        if (publishState.phase().busy()) return;
        WaypointerScreen picker = new WaypointerScreen(WaypointerClient.manager(), config);
        picker.publishDraft = this;
        picker.selectedZoneId = form.group().routeKind() == WaypointGroup.RouteKind.DUNGEON
                ? WaypointerZoneCatalog.DUNGEON_ROOMS_ZONE_ID : form.group().zoneId();
        MinecraftCompat.setScreen(minecraft, picker);
    }

    CatalogPublishFormModel draftForm() {
        return form;
    }

    @Override
    public Screen screen() {
        return this;
    }

    @Override
    public boolean accepts(WaypointGroup group) {
        return form.accepts(group);
    }

    @Override
    public boolean contains(WaypointGroup group) {
        return form.contains(group);
    }

    @Override
    public WaypointGroup.RouteKind routeKind() {
        return form.group().routeKind();
    }

    @Override
    public int routeCount() {
        return form.groups().size();
    }

    @Override
    public void addRoutes(List<WaypointGroup> routes) {
        if (!publishState.phase().busy()) form.addGroups(routes);
    }

    @Override
    public void removeRoutes(List<WaypointGroup> routes) {
        if (!publishState.phase().busy()) form.removeGroups(routes);
    }

    private void chooseVisibility(CatalogPublishRequest.Visibility next) {
        if (publishState.phase().busy()) return;
        form.setVisibility(next);
        refreshControlState();
    }

    private void sessionChanged(CatalogPublishSession.Snapshot ignored) {
        runOnClient(() -> applySessionState(session.snapshot()));
    }

    private void applySessionState(CatalogPublishSession.Snapshot next) {
        boolean resultLayoutChanged = RoutePublishUiState.resultLayoutChanged(
                publishState, next);
        publishState = next;
        stepper.update(PublishStepper.target(next), nowMillis());
        boolean pageChanged = flow.sync(next.phase());
        switch (next.phase()) {
            case IDLE -> {
                statusText = Component.empty();
                statusKind = StatusKind.INFO;
            }
            case LOADING_IDENTITY, VERIFYING_ACCOUNT, PUBLISHING, AWAITING_REVIEW -> {
                statusText = busyStatus();
                statusKind = StatusKind.BUSY;
            }
            case FAILED -> {
                // After the body left, silence does not mean the route was turned away.
                statusText = PublishStepper.target(next).failure() == PublishStepper.Label.NO_RESPONSE
                        ? Component.translatable("waypointer.screen.route_publish.error.no_response")
                        : friendlyFailure(next.failure());
                statusKind = StatusKind.ERROR;
            }
            case SUCCEEDED -> applyPublishedStatus(next);
        }
        if (!initializing && screenActive && minecraft != null
                && MinecraftCompat.screen(minecraft) == this) {
            if (pageChanged
                    || (resultLayoutChanged && flow.page() == RoutePublishFlow.Page.PROGRESS)) {
                rebuildWidgets();
            } else {
                refreshControlState();
            }
        }
    }

    private Component busyStatus() {
        if (publishState.phase() == CatalogPublishSession.Phase.VERIFYING_ACCOUNT) {
            return Component.translatable("waypointer.screen.route_publish.status.verifying");
        }
        return Component.translatable(stepper.shownStage() == PublishStepper.Stage.REVIEWING
                ? "waypointer.screen.route_publish.status.reviewing"
                : "waypointer.screen.route_publish.status.preparing");
    }

    @Override
    public void tick() {
        super.tick();
        if (!stepper.update(PublishStepper.target(publishState), nowMillis())) return;
        if (publishState.phase().busy()) statusText = busyStatus();
        refreshControlState();
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    /** The "Published" step already says the route went out; only extra news gets a line. */
    private void applyPublishedStatus(CatalogPublishSession.Snapshot next) {
        statusKind = StatusKind.OK;
        if (next.copied()) {
            statusText = Component.translatable(
                    "waypointer.screen.route_publish.status.copied");
        } else if (next.publicationSaveFailed()) {
            statusText = Component.translatable(
                    "waypointer.screen.route_publish.status.record_not_saved");
            statusKind = StatusKind.ERROR;
        } else {
            statusText = Component.empty();
        }
    }

    private void copyPublishedCode() {
        if (publishState.publishedPayload() == null || minecraft == null) return;
        String code = publishState.result() != null && publishState.result().route() != null
                ? UniversalShareCodec.encodeCatalogReference(publishState.result().route().id())
                : publishState.publishedPayload();
        if (SafeClipboard.set(code)) {
            session.markCopied();
        } else {
            statusText = Component.translatable("waypointer.common.copy_failed");
            statusKind = StatusKind.ERROR;
            refreshControlState();
        }
    }

    private Component validationHint() {
        CatalogPublishFormModel.Validation validation = form.validation();
        if (validation == null) return null;
        return switch (validation) {
            case DUNGEON_ROUTE -> Component.translatable(
                    "waypointer.screen.route_publish.validation.dungeon");
            case MIXED_ROUTES -> Component.translatable(
                    "waypointer.screen.route_publish.validation.mixed_routes");
            case EMPTY_ROUTE -> Component.translatable(
                    "waypointer.screen.route_publish.validation.empty_route");
            case TEMPORARY_ROUTE -> Component.translatable(
                    "waypointer.screen.route_publish.validation.temporary");
            case UNPUBLISHABLE_ZONE -> Component.translatable(
                    "waypointer.screen.route_publish.validation.zone");
            case TITLE_REQUIRED -> Component.translatable(
                    "waypointer.screen.route_publish.validation.title_required");
            case DESCRIPTION_TOO_SHORT -> Component.translatable(
                    "waypointer.screen.route_publish.validation.description_min",
                    DESCRIPTION_MIN);
            case DESCRIPTION_TOO_LONG -> Component.translatable(
                    "waypointer.screen.route_publish.validation.description_max",
                    DESCRIPTION_MAX);
        };
    }

    private void refreshControlState() {
        RoutePublishUiState.Controls controls = RoutePublishUiState.controls(
                publishState, form.valid());
        RoutePublishFlow.Footer footer = footer();
        if (backButton != null) {
            boolean edit = footer.back() == RoutePublishFlow.Back.EDIT_DETAILS;
            backButton.setMessage(Component.translatable(edit
                    ? "waypointer.screen.route_publish.action.edit_details" : "gui.back"));
            ((GuiTokens.StyledButton) backButton).icon(edit ? Icons.Icon.PENCIL : Icons.Icon.ARROW_LEFT);
            backButton.active = footer.backEnabled();
        }
        if (primaryButton != null) {
            GuiTokens.StyledButton primary = (GuiTokens.StyledButton) primaryButton;
            primary.icon(primaryIcon(footer.primary()));
            if (footer.primary() == RoutePublishFlow.Primary.NEXT) primary.iconAfterLabel();
            primaryButton.setMessage(GuiTokens.colored(primaryLabel(footer.primary()), ACCENT));
            primaryButton.active = footer.primaryEnabled();
        }
        if (manageButton != null) manageButton.active = controls.manageEnabled();
        if (addRoutesButton != null) addRoutesButton.active = controls.editable();
        if (titleBox != null) titleBox.active = controls.editable();
        if (descriptionBox != null) descriptionBox.active = controls.editable();
        if (publicTile != null) publicTile.active = controls.editable();
        if (unlistedTile != null) unlistedTile.active = controls.editable();
        if (copyButton != null) {
            copyButton.visible = controls.copyVisible();
            copyButton.active = controls.copyEnabled();
            int lines = progressStatusLineCount();
            copyButton.setY(progressStatusY + lines * LINE_H + (lines > 0 ? GAP : 0));
        }
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0x80000000);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, SURFACE);

        graphics.text(font, font.plainSubstrByWidth(getTitle().getString(), contentW),
                contentX, titleY, TEXT, false);
        renderPageIndicator(graphics);
        int dividerY = bodyTop - (height < TIGHT_HEIGHT ? GAP : GAP_SECTION) / 2;
        graphics.fill(contentX, dividerY, contentX + contentW, dividerY + 1, BORDER);

        switch (flow.page()) {
            case DETAILS -> renderDetails(graphics);
            case VISIBILITY -> drawLabel(graphics, Component.translatable(
                    "waypointer.screen.route_publish.visibility.prompt"), choicePromptY, null, 0, 0);
            case PROGRESS -> renderProgress(graphics);
        }
        if (flow.page() != RoutePublishFlow.Page.PROGRESS) renderStatus(graphics);
        super.extractRenderState(graphics, mouseX, mouseY, partial);
    }

    private void renderPageIndicator(GuiGraphicsExtractor graphics) {
        RoutePublishFlow.Page[] pages = RoutePublishFlow.Page.values();
        String separator = "  ·  ";
        String[] names = new String[pages.length];
        String[] numbers = new String[pages.length];
        int full = font.width(separator) * (pages.length - 1);
        for (int i = 0; i < pages.length; i++) {
            numbers[i] = LocalizedNumberFormatter.active().integer(i + 1);
            names[i] = pageName(pages[i]).getString();
            full += font.width(numbers[i] + " " + names[i]);
        }
        // When the full trail does not fit, only the current page keeps its name.
        boolean compact = full > contentW;
        int x = contentX;
        int current = flow.page().ordinal();
        for (int i = 0; i < pages.length; i++) {
            String text = compact && i != current ? numbers[i] : numbers[i] + " " + names[i];
            int color = i == current ? ACCENT : i < current ? TEXT_DIM : TEXT_MUTED;
            graphics.text(font, text, x, pagesY, color, false);
            if (i == current) {
                graphics.fill(x, pagesY + 10, x + font.width(text), pagesY + 11, ACCENT);
            }
            x += font.width(text);
            if (i + 1 < pages.length) {
                graphics.text(font, separator, x, pagesY, TEXT_MUTED, false);
                x += font.width(separator);
            }
        }
    }

    private static Component pageName(RoutePublishFlow.Page page) {
        return switch (page) {
            case DETAILS -> Component.translatable("waypointer.screen.route_publish.page.details");
            case VISIBILITY -> Component.translatable("waypointer.screen.route_publish.page.visibility");
            case PROGRESS -> Component.translatable("waypointer.screen.route_publish.page.publish");
        };
    }

    private void renderDetails(GuiGraphicsExtractor graphics) {
        drawLabel(graphics, Component.translatable("waypointer.screen.route_publish.field.title"),
                bodyTop, form.title(), 0, TITLE_MAX);
        drawLabel(graphics, Component.translatable("waypointer.screen.route_publish.field.description"),
                bodyTop + LABEL_H + BTN_H + fieldGap, form.description(), DESCRIPTION_MIN, DESCRIPTION_MAX);

        if (showPaintNotice) {
            graphics.text(font, font.plainSubstrByWidth(paintOmittedNotice().getString(), contentW),
                    contentX, paintNoticeY, GuiTokens.WARNING, false);
        }
        List<WaypointGroup> routes = form.groups();
        int labelRight = addRoutesButton == null ? contentW : addRoutesButton.getX() - contentX - GAP;
        String heading = Component.translatable("waypointer.screen.route_publish.field.routes",
                LocalizedNumberFormatter.active().integer(routes.size())).getString();
        graphics.text(font, font.plainSubstrByWidth(heading, Math.max(0, labelRight)),
                contentX, GuiTokens.opticalTextY(routesY, BTN_H), TEXT_DIM, false);

        PublishRouteList.draw(graphics, font, routes, contentX, listY, contentW, listRows);
    }

    private void renderProgress(GuiGraphicsExtractor graphics) {
        PublishStepperView.draw(graphics, font, stepper.view(), stepperSize, contentX, contentW, stepperY);
        if (progressStatusLineCount() == 0) return;
        PublishStepperView.drawMessage(graphics, font, statusText,
                statusKind == StatusKind.OK ? STATUS_OK : STATUS_ERROR,
                contentX, contentW, progressStatusY, progressStatusLines);
    }

    /** Only outcomes carry a message here; the step labels already narrate progress. */
    private int progressStatusLineCount() {
        if (statusKind != StatusKind.OK && statusKind != StatusKind.ERROR) return 0;
        return PublishStepperView.messageLines(font, statusText, contentW, progressStatusLines);
    }

    private void drawLabel(GuiGraphicsExtractor graphics, Component label, int y,
                           String value, int minimum, int maximum) {
        int labelMaxW = contentW;
        int used = value == null ? 0 : value.codePointCount(0, value.length());
        // Validation counts the trimmed text, so padding must not hide how much is still missing.
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.codePointCount(0, trimmed.length()) < minimum) {
            used = trimmed.codePointCount(0, trimmed.length());
        }
        int limit = used < minimum ? minimum
                : maximum > 0 && used * 100 >= maximum * COUNTER_AT_PERCENT ? maximum : 0;
        if (limit > 0) {
            String counter = counterText(used, minimum, limit);
            int counterW = font.width(counter);
            graphics.text(font, counter, contentX + contentW - counterW, y,
                    limit == maximum && used >= maximum ? STATUS_ERROR : TEXT_MUTED, false);
            labelMaxW = Math.max(0, contentW - counterW - GAP);
        }
        graphics.text(font, font.plainSubstrByWidth(label.getString(), labelMaxW), contentX, y,
                TEXT_DIM, false);
    }

    /**
     * Below the minimum, how many characters are still needed ("10 more characters"): a bare
     * "0/10" reads as a limit. Near the maximum, the usual used/limit count.
     */
    static String counterText(int used, int minimum, int limit) {
        LocalizedNumberFormatter numbers = LocalizedNumberFormatter.active();
        if (used < minimum) {
            int missing = minimum - used;
            return Component.translatable(missing == 1
                    ? "waypointer.screen.route_publish.field.more.one"
                    : "waypointer.screen.route_publish.field.more.many", numbers.integer(missing)).getString();
        }
        return Component.translatable("waypointer.screen.route_publish.field.counter",
                numbers.integer(used), numbers.integer(limit)).getString();
    }

    private void renderStatus(GuiGraphicsExtractor graphics) {
        boolean details = flow.page() == RoutePublishFlow.Page.DETAILS;
        Component validation = !details || fieldProblem(form.validation()) ? null : validationHint();
        boolean showsValidation = statusText.getString().isBlank() && validation != null;
        Component message = showsValidation ? validation : statusText;
        if (message == null || message.getString().isEmpty()) {
            renderAccountLine(graphics);
            return;
        }

        int color = showsValidation ? STATUS_ERROR : statusColor();
        int textX = contentX;
        String marker = showsValidation ? "!" : statusMarker();
        if (!marker.isEmpty()) {
            graphics.text(font, marker, textX, statusY, color, false);
            textX += font.width(marker) + GAP_TIGHT;
        }
        int wrapW = Math.max(20, contentX + contentW - textX);
        List<FormattedCharSequence> lines = font.split(message, wrapW);
        int shown = Math.min(lines.size(), statusLines);
        for (int i = 0; i < shown; i++) {
            graphics.text(font, lines.get(i), textX, statusY + i * LINE_H, color, false);
        }
    }

    /** Who the route will be published as, where nothing more pressing needs the status line. */
    private void renderAccountLine(GuiGraphicsExtractor graphics) {
        MinecraftSession.Account account = MinecraftClientSession.INSTANCE.current();
        Component line = accountLine(publishState.identity(), account);
        boolean known = accountName(publishState.identity(), account, MinecraftAccountAutoLink.state()) != null;
        graphics.text(font, font.plainSubstrByWidth(line.getString(), contentW), contentX, statusY,
                known ? TEXT_MUTED : GuiTokens.WARNING, false);
    }

    /**
     * "Publishing as <name>". Verification is automatic, so the signed-in name shows before it has
     * finished; only a session that cannot be verified says what to do about it.
     */
    static Component accountLine(PublisherIdentity identity, MinecraftSession.Account account) {
        String name = accountName(identity, account, MinecraftAccountAutoLink.state());
        return name == null
                ? Component.translatable("waypointer.screen.route_publish.error.account_required")
                : Component.translatable("waypointer.screen.route_publish.account.verified", name);
    }

    /** The verified name, else the signed-in name; null when this session cannot be verified. */
    static String accountName(PublisherIdentity identity, MinecraftSession.Account account,
                              MinecraftAccountAutoLink.State verification) {
        String verified = identity == null ? null
                : identity.verifiedNameFor(account == null ? null : account.profileId());
        if (verified != null) return verified;
        if (verification == MinecraftAccountAutoLink.State.ACCOUNT_REQUIRED) return null;
        return account == null || account.name() == null || account.name().isBlank() ? null : account.name();
    }

    /** Problems the description's own counter already explains; a missing title has no counter. */
    private static boolean fieldProblem(CatalogPublishFormModel.Validation validation) {
        return validation == CatalogPublishFormModel.Validation.DESCRIPTION_TOO_SHORT
                || validation == CatalogPublishFormModel.Validation.DESCRIPTION_TOO_LONG;
    }

    private int statusColor() {
        return switch (statusKind) {
            case OK -> STATUS_OK;
            case ERROR -> STATUS_ERROR;
            case INFO, BUSY -> TEXT_DIM;
        };
    }

    private String statusMarker() {
        if (statusText.getString().isBlank()) return "";
        return switch (statusKind) {
            case OK -> "✓";
            case ERROR -> "!";
            case INFO, BUSY -> "";
        };
    }

    private String previewName() {
        String trimmed = form.previewName();
        return trimmed.isEmpty() ? displayRouteName(group) : trimmed;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean enter = event.key() == KEY_ENTER || event.key() == KEY_KP_ENTER;
        // Enter belongs to whatever has focus: a focused Back, visibility tile or Copy must not publish.
        if (enter && primaryButton != null && primaryButton.active
                && (getFocused() == null || getFocused() == primaryButton)) {
            pressPrimary();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        follow(RoutePublishFlow.escape(flow.page(), publishState));
    }

    static boolean canNavigateBack(CatalogPublishSession.Phase phase) {
        return RoutePublishUiState.canNavigateBack(phase);
    }

    @Override
    public void removed() {
        screenActive = false;
        removeSessionListener.run();
        removeSessionListener = () -> { };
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

    private static String displayRouteName(WaypointGroup group) {
        String name = group.name() == null ? "" : group.name().trim();
        return name.isEmpty()
                ? Component.translatable(
                        "waypointer.screen.route_publish.untitled_route").getString()
                : name;
    }

    static boolean customPaintOmitted(WaypointGroup group) {
        return group != null && group.paint() != null && group.paintEnabled();
    }

    private static Component paintOmittedNotice() {
        return Component.translatable("waypointer.screen.route_publish.paint_omitted");
    }

    @Override
    public Component getNarrationMessage() {
        Component outcome = statusText.getString().isBlank() ? validationHint() : statusText;
        if (outcome == null) {
            outcome = Component.translatable(
                    "waypointer.screen.route_publish.narration.ready");
        }
        if (form.groups().stream().anyMatch(RoutePublishScreen::customPaintOmitted)) {
            outcome = Component.empty().append(paintOmittedNotice()).append(" ").append(outcome);
        }
        return Component.translatable(
                "waypointer.screen.route_publish.narration",
                getTitle(), previewName(), outcome);
    }

    static Component friendlyFailure(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException
                || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof MinecraftLinkException link) {
            return Component.translatable(switch (link.reason()) {
                case ACCOUNT_REQUIRED -> "waypointer.screen.route_publish.error.account_required";
                case SERVICES_UNAVAILABLE -> "waypointer.screen.route_publish.error.minecraft_unavailable";
                case RATE_LIMITED -> "waypointer.screen.route_publish.error.rate_limited";
                case WRONG_ACCOUNT -> "waypointer.screen.route_publish.error.wrong_account";
                case FAILED -> "waypointer.screen.route_publish.error.account_link_failed";
            });
        }
        if (cause instanceof CatalogApiException api) {
            String key = switch (api.code()) {
                case "route_not_found" -> "waypointer.screen.route_catalog.error.not_found";
                case "invalid_request", "invalid_response" -> "waypointer.screen.route_catalog.error.request_failed";
                case "publishing_disabled" ->
                        "waypointer.screen.route_publish.error.publishing_disabled";
                case "daily_limit" ->
                        "waypointer.screen.route_publish.error.daily_limit";
                case "content_flagged" ->
                        "waypointer.screen.route_publish.error.content_flagged";
                case "title_taken" -> "waypointer.screen.route_publish.error.title_taken";
                case "rate_limited" ->
                        "waypointer.screen.route_publish.error.rate_limited";
                case "duplicate_route" ->
                        "waypointer.screen.route_publish.error.duplicate";
                case "empty_route" ->
                        "waypointer.screen.route_publish.validation.empty_route";
                case "zone_required" ->
                        "waypointer.screen.route_publish.error.zone_required";
                case "payload_too_large", "request_too_large", "route_too_large" ->
                        "waypointer.screen.route_publish.error.too_large";
                case "invalid_route" ->
                        "waypointer.screen.route_publish.error.invalid_route";
                case "minecraft_verification_failed" ->
                        "waypointer.screen.route_publish.error.account_required";
                case "minecraft_unavailable" ->
                        "waypointer.screen.route_publish.error.minecraft_unavailable";
                case "minecraft_link_expired", "minecraft_link_required", "invalid_publisher_name",
                        "publisher_name_required", "publisher_name_taken", "publisher_name_locked" ->
                        "waypointer.screen.route_publish.error.account_link_failed";
                case "invalid_signature_headers", "invalid_publisher", "invalid_timestamp",
                        "expired_request", "invalid_nonce", "invalid_public_key",
                        "invalid_signature", "replayed_request" ->
                        "waypointer.screen.route_publish.error.identity";
                default -> "waypointer.screen.route_publish.error.failed";
            };
            return Component.translatable(key);
        }
        return Component.translatable("waypointer.screen.route_publish.error.failed");
    }

    static boolean descriptionLengthValid(String description) {
        return CatalogPublishFormModel.descriptionLengthValid(description);
    }

    static String normalizeDescriptionInput(String value) {
        return CatalogPublishFormModel.normalizeDescriptionInput(value);
    }

    /**
     * Cutting to the limit may only drop text that was just appended. An insert that would push
     * the end of the existing description past the limit is refused instead.
     */
    static String descriptionAfterEdit(String current, String edited) {
        boolean overflows = edited != null
                && edited.codePointCount(0, edited.length()) > DESCRIPTION_MAX;
        return overflows && !edited.startsWith(current) ? current : normalizeDescriptionInput(edited);
    }

    static int descriptionCharactersRemaining(String description) {
        return CatalogPublishFormModel.descriptionCharactersRemaining(description);
    }
}
