package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/**
 * The text of a route's detail header and description, measured, translated and wrapped once per
 * route and width. The community browser and the install screen draw it every frame.
 */
final class CatalogDetailText {
    private final CatalogRouteSummary route;
    private final int metaWidth;
    private final int descriptionWidth;
    private final CatalogRouteRowButton.MetaLine meta;
    private final String shownFacts;
    private final int ageLeft;
    private final int factsWidth;
    private final List<FormattedCharSequence> dateTooltip;
    private final List<FormattedCharSequence> description;
    private final boolean descriptionEmpty;

    private CatalogDetailText(Font font, CatalogRouteSummary route, int metaWidth, int descriptionWidth) {
        this.route = route;
        this.metaWidth = metaWidth;
        this.descriptionWidth = descriptionWidth;
        this.meta = CatalogRouteRowButton.zoneAndPublisher(font, route, 0, metaWidth);
        String facts = facts(route);
        this.shownFacts = TextFit.ellipsize(font, facts, metaWidth);
        this.factsWidth = font.width(facts);
        Component age = age(route);
        // The exact dates only show when the age at the end of the line is visible.
        if (age != null && facts.equals(shownFacts)) {
            this.ageLeft = factsWidth - font.width(age);
            this.dateTooltip = dateLines(route);
        } else {
            this.ageLeft = -1;
            this.dateTooltip = List.of();
        }
        String text = route.description() == null ? "" : route.description().strip();
        this.descriptionEmpty = text.isEmpty();
        this.description = font.split(descriptionEmpty
                ? Component.translatable("waypointer.screen.route_catalog.description.empty")
                : Component.literal(text), Math.max(1, descriptionWidth));
    }

    /** Returns {@code cached} when it still fits, otherwise builds the text again. */
    static CatalogDetailText of(CatalogDetailText cached, Font font, CatalogRouteSummary route,
                                int metaWidth, int descriptionWidth) {
        if (cached != null && cached.route == route && cached.metaWidth == metaWidth
                && cached.descriptionWidth == descriptionWidth) {
            return cached;
        }
        return new CatalogDetailText(font, route, metaWidth, descriptionWidth);
    }

    List<FormattedCharSequence> description() {
        return description;
    }

    boolean descriptionEmpty() {
        return descriptionEmpty;
    }

    void drawMeta(GuiGraphicsExtractor graphics, Font font, int x, int y, int mouseX, int mouseY) {
        CatalogRouteRowButton.drawMeta(graphics, font, meta, x, y, mouseX, mouseY);
    }

    /** The counts and age line; hovering the age shows the exact dates. */
    void drawFacts(GuiGraphicsExtractor graphics, Font font, int x, int y, int mouseX, int mouseY) {
        graphics.text(font, shownFacts, x, y, TEXT_MUTED, false);
        if (ageLeft < 0 || dateTooltip.isEmpty()) return;
        if (mouseX >= x + ageLeft && mouseX < x + factsWidth && mouseY >= y - 1 && mouseY < y + 9) {
            graphics.setTooltipForNextFrame(font, dateTooltip, mouseX, mouseY);
        }
    }

    static String facts(CatalogRouteSummary route) {
        List<String> parts = new ArrayList<>();
        parts.add(RouteCatalogScreen.waypointCount(route.waypointCount()).getString());
        if (route.groupCount() > 1) parts.add(RouteCatalogScreen.groupCount(route.groupCount()).getString());
        parts.add(RouteCatalogScreen.installCount(route.downloads()).getString());
        Component age = age(route);
        if (age != null) parts.add(age.getString());
        return String.join("  ·  ", parts);
    }

    private static Component age(CatalogRouteSummary route) {
        return RouteCatalogScreen.ageLabel(route.updatedAt().isBlank() ? route.createdAt() : route.updatedAt());
    }

    private static List<FormattedCharSequence> dateLines(CatalogRouteSummary route) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        String updated = RouteCatalogScreen.exactTime(route.updatedAt());
        String published = RouteCatalogScreen.exactTime(route.createdAt());
        if (updated != null && !updated.equals(published)) {
            lines.add(Component.translatable("waypointer.screen.route_catalog.updated_at", updated)
                    .getVisualOrderText());
        }
        if (published != null) {
            lines.add(Component.translatable("waypointer.screen.route_catalog.published_at", published)
                    .getVisualOrderText());
        }
        return List.copyOf(lines);
    }
}
