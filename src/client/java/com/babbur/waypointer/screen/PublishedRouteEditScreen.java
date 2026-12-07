package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublicationManager;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogRouteUpdate;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.screen.ui.Theme;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static com.babbur.waypointer.screen.CatalogPublishFormModel.DESCRIPTION_MAX;
import static com.babbur.waypointer.screen.CatalogPublishFormModel.DESCRIPTION_MIN;
import static com.babbur.waypointer.screen.CatalogPublishFormModel.TITLE_MAX;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/** Edits a published route's name, description and visibility, laid out like the publish flow. */
final class PublishedRouteEditScreen extends Screen {
    private static final int CONTENT_W = 392;
    private static final int MARGIN = 16;
    private static final int LINE_H = Theme.LINE_H;
    private static final int LABEL_H = LINE_H + GAP_TIGHT;
    private static final int FIELD_GAP = 12;
    private static final int TIGHT_FIELD_GAP = 6;
    private static final int DESCRIPTION_H = 64;
    private static final int MIN_DESCRIPTION_H = 26;
    private static final int TILE_H = 72;
    private static final int MIN_TILE_H = 34;
    private static final int TIGHT_HEIGHT = 340;
    private static final int COUNTER_AT_PERCENT = 75;

    private final PublishedRoutesScreen parent;
    private final ClientServices services;
    private final RouteCatalogClient catalogClient;
    private final PublisherIdentity identity;
    private final CatalogPublicationRegistry registry;
    private final CatalogPublication publication;

    private String title;
    private String description;
    private CatalogPublishRequest.Visibility visibility;

    private EditBox titleBox;
    private MultiLineEditBox descriptionBox;
    private PublishChoiceTile publicTile;
    private PublishChoiceTile unlistedTile;
    private GuiTokens.StyledButton saveButton;
    private int panelX, panelY, panelW, panelH, contentX, contentW;
    private int titleY, bodyTop, fieldGap, descriptionH, tilesY, tileH, statusY, footerY;

    PublishedRouteEditScreen(
            PublishedRoutesScreen parent, ClientServices services, RouteCatalogClient catalogClient,
            PublisherIdentity identity, CatalogPublicationRegistry registry,
            CatalogPublication publication) {
        super(Component.translatable("waypointer.screen.route_edit.title"));
        this.parent = parent;
        this.services = services;
        this.catalogClient = catalogClient;
        this.identity = identity;
        this.registry = registry;
        this.publication = publication;
        this.title = publication.title();
        this.description = publication.description();
        this.visibility = publication.visibility();
    }

    @Override
    protected void init() {
        layout();
        int y = bodyTop + LABEL_H;
        titleBox = new EditBox(font, contentX, y, contentW, BTN_H,
                Component.translatable("waypointer.screen.route_publish.field.title"));
        titleBox.setMaxLength(TITLE_MAX);
        titleBox.setValue(title);
        titleBox.setResponder(value -> {
            title = value == null ? "" : value;
            refreshButtons();
        });
        addRenderableWidget(titleBox);
        y += BTN_H + fieldGap + LABEL_H;

        descriptionBox = MultiLineEditBox.builder()
                .setX(contentX)
                .setY(y)
                .setPlaceholder(Component.translatable(
                        "waypointer.screen.route_publish.field.description.hint", DESCRIPTION_MIN))
                .setShowDecorations(false)
                .build(font, contentW, descriptionH,
                        Component.translatable("waypointer.screen.route_publish.field.description"));
        // The box refuses text past the limit itself, so the caret never jumps to the end.
        descriptionBox.setCharacterLimit(CatalogPublishFormModel.descriptionBoxLimit(description));
        descriptionBox.setValue(description);
        descriptionBox.setValueListener(value -> {
            descriptionBox.setCharacterLimit(CatalogPublishFormModel.descriptionBoxLimit(value));
            description = CatalogPublishFormModel.normalizeDescriptionInput(value);
            refreshButtons();
        });
        addRenderableWidget(descriptionBox);

        int tileW = (contentW - GAP) / 2;
        publicTile = new PublishChoiceTile(contentX, tilesY, tileW, tileH, Icons.Icon.GLOBE,
                Component.translatable("waypointer.screen.route_publish.visibility.public"),
                Component.translatable("waypointer.screen.route_publish.visibility.public.description"),
                () -> visibility == CatalogPublishRequest.Visibility.PUBLIC,
                () -> chooseVisibility(CatalogPublishRequest.Visibility.PUBLIC));
        unlistedTile = new PublishChoiceTile(contentX + contentW - tileW, tilesY, tileW, tileH,
                Icons.Icon.EYE_OFF,
                Component.translatable("waypointer.screen.route_publish.visibility.unlisted"),
                Component.translatable("waypointer.screen.route_publish.visibility.unlisted.description"),
                () -> visibility == CatalogPublishRequest.Visibility.UNLISTED,
                () -> chooseVisibility(CatalogPublishRequest.Visibility.UNLISTED));
        addRenderableWidget(publicTile);
        addRenderableWidget(unlistedTile);

        int columnW = Math.max(1, (contentW - GAP * 3) / 4);
        addRenderableWidget(GuiTokens.styledButton(contentX, footerY, columnW, BTN_H,
                Component.translatable("gui.back"), button -> onClose(), null, Icons.Icon.ARROW_LEFT));
        addRenderableWidget(GuiTokens.styledButton(contentX + columnW + GAP, footerY,
                columnW, BTN_H, Component.translatable("waypointer.screen.route_edit.action.routes"),
                button -> MinecraftCompat.setScreen(minecraft, PublishedRouteSettingsScreen.forOwner(this, parent,
                        catalogClient, identity, registry, publication)), null, Icons.Icon.PENCIL)
                .fitLabel(font));
        addRenderableWidget(GuiTokens.styledButton(contentX + (columnW + GAP) * 2, footerY,
                columnW, BTN_H, Component.translatable("waypointer.screen.route_edit.action.update"),
                button -> new RouteReuploadScreen(this, services, catalogClient,
                        identity, registry, publication).openPicker(minecraft), null, Icons.Icon.ROUTE)
                .fitLabel(font));
        saveButton = new GuiTokens.StyledButton(contentX + (columnW + GAP) * 3, footerY, columnW, BTN_H,
                GuiTokens.colored(Component.translatable("waypointer.screen.route_edit.action.save"), ACCENT),
                button -> save());
        saveButton.icon(Icons.Icon.CHECK).fitLabel(font);
        addRenderableWidget(saveButton);
        refreshButtons();
    }

    private void layout() {
        boolean tight = height < TIGHT_HEIGHT;
        int margin = tight ? GAP : MARGIN;
        int pad = tight ? GAP : PAD_OUTER;
        fieldGap = tight ? TIGHT_FIELD_GAP : FIELD_GAP;
        contentW = Math.min(CONTENT_W, Math.max(176, width - (margin + pad) * 2));
        int headerGap = tight ? GAP : GAP_SECTION;
        int chrome = pad * 2 + LINE_H * 2 + headerGap + GAP + LINE_H + GAP + BTN_H;
        int fixed = LABEL_H + BTN_H + fieldGap + LABEL_H + fieldGap + LABEL_H;
        panelW = contentW + pad * 2;
        panelH = Math.min(Math.max(0, height - margin * 2), chrome + fixed + DESCRIPTION_H + TILE_H);
        panelX = Math.max(0, (width - panelW) / 2);
        panelY = Math.max(0, (height - panelH) / 2);
        contentX = panelX + pad;
        titleY = panelY + pad;
        bodyTop = titleY + LINE_H * 2 + headerGap;
        footerY = panelY + panelH - pad - BTN_H;
        statusY = footerY - GAP - LINE_H;
        int flex = Math.max(0, statusY - GAP - bodyTop - fixed);
        // The description keeps its room first; the visibility tiles take what is left.
        descriptionH = MathUtil.clamp(flex - MIN_TILE_H, MIN_DESCRIPTION_H, DESCRIPTION_H);
        tileH = MathUtil.clamp(flex - descriptionH, MIN_TILE_H, TILE_H);
        tilesY = bodyTop + LABEL_H + BTN_H + fieldGap + LABEL_H + descriptionH + fieldGap + LABEL_H;
    }

    private void chooseVisibility(CatalogPublishRequest.Visibility next) {
        visibility = next;
        refreshButtons();
    }

    private boolean changed() {
        return !title.trim().equals(publication.title())
                || !description.trim().equals(publication.description().trim())
                || visibility != publication.visibility();
    }

    private Component validation() {
        if (title.isBlank()) {
            return Component.translatable("waypointer.screen.route_publish.validation.title_required");
        }
        String trimmed = description.trim();
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < DESCRIPTION_MIN) {
            return Component.translatable(
                    "waypointer.screen.route_publish.validation.description_min", DESCRIPTION_MIN);
        }
        if (length > DESCRIPTION_MAX) {
            return Component.translatable(
                    "waypointer.screen.route_publish.validation.description_max", DESCRIPTION_MAX);
        }
        return null;
    }

    private void refreshButtons() {
        if (saveButton != null) saveButton.active = changed() && validation() == null && identity != null;
    }

    private void save() {
        if (identity == null || !changed() || validation() != null) return;
        CatalogRouteUpdate update = metadataUpdate();
        MinecraftCompat.setScreen(minecraft, new CatalogUpdateProgressScreen(this, parent, publication, "edit",
                (progress, bodySent) -> CatalogPublicationManager.update(catalogClient, parent.linker(),
                        identity, registry, publication, update, null, progress, bodySent),
                null));
    }

    CatalogRouteUpdate metadataUpdate() {
        return CatalogRouteUpdate.metadata(
                title.trim().equals(publication.title()) ? null : title.trim(),
                description.trim().equals(publication.description().trim()) ? null : description.trim(),
                visibility == publication.visibility() ? null : visibility);
    }

    PublishedRoutesScreen home() {
        return parent;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        Surfaces.dialog(graphics, width, height, panelX, panelY, panelX + panelW, panelY + panelH);
        graphics.text(font, TextFit.ellipsize(font, getTitle().getString(), contentW), contentX, titleY, TEXT, false);
        graphics.text(font, TextFit.ellipsize(font, publication.title(), contentW),
                contentX, titleY + LINE_H + 1, TEXT_MUTED, false);
        int dividerY = bodyTop - (height < TIGHT_HEIGHT ? GAP : GAP_SECTION) / 2;
        graphics.fill(contentX, dividerY, contentX + contentW, dividerY + 1, BORDER);

        drawLabel(graphics, Component.translatable("waypointer.screen.route_publish.field.title"),
                bodyTop, title, 0, TITLE_MAX);
        drawLabel(graphics, Component.translatable("waypointer.screen.route_publish.field.description"),
                bodyTop + LABEL_H + BTN_H + fieldGap, description, DESCRIPTION_MIN, DESCRIPTION_MAX);
        drawLabel(graphics, Component.translatable("waypointer.screen.route_publish.field.visibility"),
                tilesY - LABEL_H, null, 0, 0);

        Component problem = changed() ? validation() : null;
        Component status = problem != null ? problem : changed() ? null
                : Component.translatable("waypointer.screen.route_edit.status.unchanged");
        if (status != null) {
            graphics.text(font, TextFit.ellipsize(font, status.getString(), contentW), contentX, statusY,
                    problem != null ? DANGER : TEXT_MUTED, false);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void drawLabel(GuiGraphicsExtractor graphics, Component label, int y,
                           String value, int minimum, int maximum) {
        int labelMaxW = contentW;
        int used = value == null ? 0 : value.codePointCount(0, value.length());
        int limit = used < minimum ? minimum
                : maximum > 0 && used * 100 >= maximum * COUNTER_AT_PERCENT ? maximum : 0;
        if (limit > 0) {
            String counter = RoutePublishScreen.counterText(used, minimum, limit);
            int counterW = font.width(counter);
            graphics.text(font, counter, contentX + contentW - counterW, y,
                    limit == maximum && used >= maximum ? DANGER : TEXT_MUTED, false);
            labelMaxW = Math.max(0, contentW - counterW - GAP);
        }
        graphics.text(font, TextFit.ellipsize(font, label.getString(), labelMaxW), contentX, y, TEXT_DIM, false);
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
