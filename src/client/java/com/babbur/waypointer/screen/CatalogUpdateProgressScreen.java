package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/**
 * Sends an update for an already published route and shows it on the same upload, review and
 * published steps as a first publish.
 */
final class CatalogUpdateProgressScreen extends Screen {
    private static final int PANEL_W = 424;
    private static final int PANEL_H = 260;
    private static final int MARGIN = 12;
    private static final int LINE_H = Theme.LINE_H;
    private static final int MESSAGE_LINES = 3;

    private final Screen fixScreen;
    private final PublishedRoutesScreen home;
    private final String routeId;
    private final String routeTitle;
    private final String failureLabel;
    private final Consumer<CatalogPublication> onSuccess;
    private final CatalogUpdateSession session;
    private final PublishStepper stepper = new PublishStepper();

    private CatalogUpdateSession.State state;
    private boolean started;
    private boolean finished;
    private final RequestGate requests = new RequestGate();
    private GuiTokens.StyledButton backButton;
    private GuiTokens.StyledButton primaryButton;
    private int panelX, panelY, panelW, panelH, contentX, contentW, pad;
    private int stepperY, messageY, footerY, columnW;
    private PublishStepper.Size size = PublishStepper.Size.LARGE;

    /**
     * @param fixScreen   where Back and "Edit details" return to (the screen that asked for this)
     * @param home        where Done returns to; it reloads the route list
     * @param onSuccess   extra bookkeeping on the client thread once the catalog accepted it
     */
    CatalogUpdateProgressScreen(Screen fixScreen, PublishedRoutesScreen home, CatalogPublication publication,
                                String failureLabel, CatalogUpdateSession.Operation operation,
                                Consumer<CatalogPublication> onSuccess) {
        super(Component.translatable("waypointer.screen.route_reupload.title"));
        this.fixScreen = fixScreen;
        this.home = home;
        this.routeId = publication.routeId();
        this.routeTitle = publication.title();
        this.failureLabel = failureLabel;
        this.onSuccess = onSuccess == null ? ignored -> { } : onSuccess;
        this.session = new CatalogUpdateSession(operation);
        this.state = session.state();
        session.setListener(next -> runOnClient(() -> apply(session.state())));
    }

    @Override
    protected void init() {
        requests.activate();
        boolean tight = height < 300;
        pad = tight ? GAP : PAD_OUTER;
        int margin = tight ? GAP : MARGIN;
        panelW = Math.min(PANEL_W, Math.max(200, width - margin * 2));
        panelH = Math.min(PANEL_H, Math.max(120, height - margin * 2));
        panelX = Math.max(0, (width - panelW) / 2);
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + pad;
        contentW = Math.max(1, panelW - pad * 2);
        footerY = panelY + panelH - pad - BTN_H;
        int top = panelY + pad + LINE_H * 2 + (tight ? GAP : GAP_SECTION);
        int bottom = footerY - GAP;
        int lines = tight ? 2 : MESSAGE_LINES;
        int extras = GAP + lines * LINE_H;
        size = PublishStepper.Size.fitting(contentW, bottom - top - extras);
        stepperY = top + Math.max(0, (bottom - top - size.height() - extras) / 2);
        messageY = stepperY + size.height() + GAP;

        columnW = Math.max(1, (contentW - GAP) / 2);
        backButton = new GuiTokens.StyledButton(contentX, footerY, Math.min(columnW, 120), BTN_H,
                Component.translatable("gui.back"), button -> goBack());
        backButton.icon(Icons.Icon.ARROW_LEFT);
        addRenderableWidget(backButton);
        int primaryW = Math.min(columnW, 150);
        primaryButton = new GuiTokens.StyledButton(contentX + contentW - primaryW, footerY, primaryW, BTN_H,
                Component.empty(), button -> pressPrimary());
        addRenderableWidget(primaryButton);
        refresh();
        if (!started) {
            started = true;
            session.start();
        }
    }

    private void apply(CatalogUpdateSession.State next) {
        state = next;
        stepper.update(PublishStepper.target(next.phase(), next.failure(), next.bodySent()), nowMillis());
        if (next.phase() == CatalogPublishSession.Phase.FAILED && !finished) {
            CatalogFailures.record(failureLabel, routeId, next.failure());
        }
        if (next.phase() == CatalogPublishSession.Phase.SUCCEEDED && !finished) {
            finished = true;
            onSuccess.accept(next.result());
        }
        if (requests.active()) refresh();
    }

    private void refresh() {
        backButton.active = CatalogUpdateSession.canGoBack(state);
        backButton.visible = state.phase() != CatalogPublishSession.Phase.SUCCEEDED;
        RoutePublishFlow.Primary primary = CatalogUpdateSession.primary(state);
        primaryButton.icon(switch (primary) {
            case DONE -> Icons.Icon.CHECK;
            case RETRY -> Icons.Icon.RESET;
            case EDIT_DETAILS -> Icons.Icon.PENCIL;
            case CHANGE_VISIBILITY -> Icons.Icon.GLOBE;
            default -> Icons.Icon.UPLOAD;
        });
        primaryButton.setMessage(GuiTokens.colored(switch (primary) {
            case DONE -> Component.translatable("gui.done");
            case RETRY -> Component.translatable("waypointer.screen.route_publish.action.retry");
            case EDIT_DETAILS -> Component.translatable("waypointer.screen.route_publish.action.edit_details");
            case CHANGE_VISIBILITY -> Component.translatable(
                    "waypointer.screen.route_publish.action.change_visibility");
            default -> Component.translatable(state.phase() == CatalogPublishSession.Phase.VERIFYING_ACCOUNT
                    ? "waypointer.screen.route_publish.action.verifying"
                    : stepper.shownStage() == PublishStepper.Stage.REVIEWING
                    ? "waypointer.screen.route_publish.action.waiting_for_review"
                    : "waypointer.screen.route_reupload.action.uploading");
        }, ACCENT));
        primaryButton.active = primary != RoutePublishFlow.Primary.BUSY;
    }

    private void pressPrimary() {
        switch (CatalogUpdateSession.primary(state)) {
            case DONE -> close();
            case RETRY, PUBLISH -> session.start();
            case EDIT_DETAILS, CHANGE_VISIBILITY -> goBack();
            default -> {
            }
        }
    }

    private void goBack() {
        if (!CatalogUpdateSession.canGoBack(state)) return;
        MinecraftCompat.setScreen(minecraft, fixScreen);
    }

    private void close() {
        home.refreshFromRegistry(state.result() == null ? null : Component.translatable(
                "waypointer.screen.route_reupload.status.uploaded", state.result().version()), Theme.SUCCESS);
        MinecraftCompat.setScreen(minecraft, home);
    }

    @Override
    public void tick() {
        super.tick();
        if (stepper.update(PublishStepper.target(state.phase(), state.failure(), state.bodySent()), nowMillis())) {
            refresh();
        }
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        Surfaces.dialog(graphics, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        int titleY = panelY + pad;
        graphics.text(font, TextFit.ellipsize(font, getTitle().getString(), contentW), contentX, titleY, TEXT, false);
        graphics.text(font, TextFit.ellipsize(font, routeTitle, contentW), contentX, titleY + LINE_H + 1,
                TEXT_MUTED, false);
        int dividerY = titleY + LINE_H * 2 + (height < 300 ? GAP : GAP_SECTION) / 2;
        graphics.fill(contentX, dividerY, contentX + contentW, dividerY + 1, BORDER);
        PublishStepperView.draw(graphics, font, stepper.view(), size, contentX, contentW, stepperY);
        if (state.phase() == CatalogPublishSession.Phase.FAILED) {
            PublishStepperView.drawMessage(graphics, font, failureMessage(), Theme.DANGER,
                    contentX, contentW, messageY, height < 300 ? 2 : MESSAGE_LINES);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partial);
    }

    private Component failureMessage() {
        PublishStepper.Target target = PublishStepper.target(state.phase(), state.failure(), state.bodySent());
        return target.failure() == PublishStepper.Label.NO_RESPONSE
                ? Component.translatable("waypointer.screen.route_publish.error.no_response")
                : RoutePublishScreen.friendlyFailure(state.failure());
    }

    @Override
    public void onClose() {
        if (state.busy()) return;
        if (state.phase() == CatalogPublishSession.Phase.SUCCEEDED) {
            close();
        } else {
            goBack();
        }
    }

    @Override
    public void removed() {
        requests.deactivate();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void runOnClient(Runnable action) {
        Minecraft.getInstance().execute(action);
    }
}
