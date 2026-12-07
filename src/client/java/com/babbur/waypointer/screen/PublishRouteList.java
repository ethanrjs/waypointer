package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.RouteIcon;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.TextFit;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/** The read-only list of routes going into a publish or an update: icon, name, zone and size. */
final class PublishRouteList {
    static final int ROW_H = 18;
    static final int PAD = 2;
    private static final int FILL = 0x40000000;

    private PublishRouteList() {
    }

    static int height(int rows) {
        return PAD * 2 + Math.max(1, rows) * ROW_H;
    }

    /** Draws up to {@code rows} rows; routes that do not fit are counted as "+N more". */
    static void draw(GuiGraphicsExtractor graphics, Font font, List<WaypointGroup> routes,
                     int x, int y, int width, int rows) {
        rows = Math.max(1, rows);
        int listH = height(rows);
        graphics.fill(x, y, x + width, y + listH, FILL);
        Surfaces.outline(graphics, x, y, x + width, y + listH, BORDER);
        boolean overflow = routes.size() > rows;
        if (overflow && rows == 1) {
            // One row only: the first route, with the rest counted where its details would be.
            drawRow(graphics, font, routes.getFirst(), x, y + PAD, width, false,
                    more(routes.size() - 1));
            return;
        }
        int shown = overflow ? rows - 1 : routes.size();
        for (int i = 0; i < shown; i++) {
            drawRow(graphics, font, routes.get(i), x, y + PAD + i * ROW_H, width, i > 0, null);
        }
        if (overflow) {
            int rowY = y + PAD + shown * ROW_H;
            if (shown > 0) graphics.fill(x + GAP, rowY, x + width - GAP, rowY + 1, BORDER);
            graphics.text(font, more(routes.size() - shown), x + GAP, rowY + 5, TEXT_MUTED, false);
        }
    }

    private static String more(int count) {
        return Component.translatable("waypointer.screen.route_publish.routes.more",
                LocalizedNumberFormatter.active().integer(count)).getString();
    }

    private static void drawRow(GuiGraphicsExtractor graphics, Font font, WaypointGroup route,
                                int left, int y, int width, boolean divider, String metaOverride) {
        if (divider) graphics.fill(left + GAP, y, left + width - GAP, y + 1, BORDER);
        int x = left + GAP_TIGHT;
        RouteIcons.draw(graphics, RouteIcon.display(route.icon(), route.zoneId()), x, y + 1, 16);
        x += 16 + GAP_TIGHT + 2;
        String meta = metaOverride != null ? metaOverride
                : WaypointerZoneCatalog.displayZoneLabel(route.zoneId()) + " · "
                        + waypointCount(route.size()).getString();
        int right = left + width - GAP;
        int metaW = font.width(meta);
        int nameRoom = right - x;
        if (metaW + GAP + 40 <= nameRoom) {
            graphics.text(font, meta, right - metaW, y + 5, TEXT_MUTED, false);
            nameRoom -= metaW + GAP;
        }
        String name = route.name() == null || route.name().isBlank()
                ? Component.translatable("waypointer.screen.route_publish.untitled_route").getString()
                : route.name().trim();
        graphics.text(font, TextFit.ellipsize(font, name, Math.max(10, nameRoom)), x, y + 5, TEXT, false);
    }

    private static Component waypointCount(long value) {
        return Component.translatable(value == 1
                        ? "waypointer.screen.route_publish.waypoint_count.one"
                        : "waypointer.screen.route_publish.waypoint_count.many",
                LocalizedNumberFormatter.active().integer(value));
    }
}
