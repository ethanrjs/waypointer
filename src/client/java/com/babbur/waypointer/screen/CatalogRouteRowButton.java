package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogInstallState;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

final class CatalogRouteRowButton extends AbstractButton {
    static final int HEIGHT = 32;
    private static final int TITLE_TOP = 6;
    private static final int META_TOP = 18;
    static final int ICON_SLOT = 22;

    static final int MINING_CULT = 0xFF9B6BFF;
    private static final int MINING_CULT_FILL = 0xFF3A2470;
    private static final int MINING_CULT_TEXT = 0xFFEADFFF;

    private static final int COLUMN_GAP = 12;
    static final int ZONE_COLUMN_MAX = 110;

    /** Room for the check after a migrated publisher's name: a gap, then the 7 px glyph. */
    private static final int MIGRATED_W = 10;

    private static final int PILL_PAD = 3;
    private static final int LOGO_W = 8;

    private static final int STAT_ICON = 7;
    private static final int STAT_ICON_GAP = 3;
    private static final int STAT_GAP = 8;

    final CatalogRouteSummary route;
    private boolean selected;
    private boolean divider;
    private final CatalogInstallState.Action installAction;
    private final int zoneColumn;
    private final Runnable onPress;

    private RowText text;

    CatalogRouteRowButton(
            int x, int y, int width, int height, CatalogRouteSummary route,
            boolean selected, boolean divider, CatalogInstallState.Action installAction,
            int zoneColumn, Runnable onPress) {
        super(x, y, width, height, Component.literal(route.title()));
        this.route = route;
        this.selected = selected;
        this.divider = divider;
        this.installAction = installAction;
        this.zoneColumn = zoneColumn;
        this.onPress = onPress;
    }

    /** Selection moves without recreating rows, so keyboard focus and hover survive it. */
    void setSelection(boolean selected, boolean divider) {
        this.selected = selected;
        this.divider = divider;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        onPress.run();
    }

    /** Everything a frame needs, measured and translated once per row width. */
    private record RowText(int width, String title, int badgeX, String stateText, int stateColor, int stateX,
                           String waypoints, String installs, int statsX, int statsW,
                           String zone, int zoneX, MetaLine meta) {
    }

    /**
     * A zone label followed by "by publisher" and, for migrated publishers, a check. X positions are
     * offsets from the origin passed to {@link #drawMeta}; a null text is not drawn, a negative
     * {@code checkX} means no check.
     */
    record MetaLine(String zone, int zoneX, String publisher, int publisherX, int checkX) {
    }

    private RowText text(Font font) {
        if (text != null && text.width() == getWidth()) return text;
        int textX = GAP + ICON_SLOT + GAP;
        int right = getWidth() - GAP;
        String stateText = installStateText(installAction, route);
        int stateW = stateText == null ? 0 : GuiTokens.chipWidth(font, stateText);
        int titleRight = right - (stateW > 0 ? stateW + GAP : 0);
        int badgeW = route.hasTag(CatalogRouteSummary.TAG_MINING_CULT) ? miningCultWidth(font) + GAP_TIGHT : 0;
        String title = TextFit.ellipsize(font, route.title(), Math.max(20, titleRight - textX - badgeW));
        int badgeX = badgeW > 0 ? textX + font.width(title) + GAP_TIGHT : -1;

        // Right to left: the two count columns, then the zone in a column of its own, so the
        // author gets the rest of the line. Too narrow for a column, the zone leads the line.
        int statsW = statsWidth(font);
        int metaRight = right;
        int statsX = -1;
        String waypoints = null;
        String installs = null;
        if (right - textX - statsW - GAP >= 60) {
            statsX = right - statsW;
            LocalizedNumberFormatter numbers = LocalizedNumberFormatter.active();
            waypoints = compactCount(route.waypointCount(), numbers);
            installs = compactCount(route.downloads(), numbers);
            metaRight = statsX - COLUMN_GAP;
        }
        int zoneX = metaRight - zoneColumn;
        String zone = null;
        MetaLine meta;
        if (zoneColumn > 0 && zoneX - GAP - textX >= 60) {
            zone = TextFit.ellipsize(font, route.zoneLabel(), zoneColumn);
            meta = publisherLine(font, route, textX, zoneX - GAP - textX);
        } else {
            meta = zoneAndPublisher(font, route, textX, metaRight - textX);
        }
        text = new RowText(getWidth(), title, badgeX, stateText, installStateColor(installAction),
                right - stateW, waypoints, installs, statsX, statsW, zone, zoneX, meta);
        return text;
    }

    @Override
    protected void extractContents(
            GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        int x1 = getX();
        int y1 = getY();
        int x2 = x1 + getWidth();
        int y2 = y1 + getHeight();
        int background = selected ? SELECTED : isHoveredOrFocused() ? HOVER : 0;
        if (background != 0) graphics.fill(x1, y1, x2, y2, background);
        if (divider) graphics.fill(x1 + GAP, y2 - 1, x2 - GAP, y2, BORDER);
        if (selected) graphics.fill(x1, y1, x1 + 2, y2, ACCENT);
        if (isFocused() && !selected) graphics.fill(x1, y1, x1 + 1, y2, ACCENT);

        Font font = Minecraft.getInstance().font;
        RowText row = text(font);
        RouteIcons.slotted(graphics, route.displayIcon(), x1 + GAP, y1 + (HEIGHT - ICON_SLOT) / 2, ICON_SLOT, 16);
        int textX = x1 + GAP + ICON_SLOT + GAP;
        if (row.stateText() != null) {
            // A status chip, the same badge style My Published Routes uses for Public and Changed.
            GuiTokens.drawChip(graphics, font, row.stateText(), x1 + row.stateX(), y1 + TITLE_TOP - 2,
                    row.stateColor());
        }
        graphics.text(font, row.title(), textX, y1 + TITLE_TOP, TEXT, false);
        if (row.badgeX() >= 0) {
            drawMiningCult(graphics, font, x1 + row.badgeX(), y1 + TITLE_TOP);
            miningCultTooltip(graphics, font, x1 + row.badgeX(), y1 + TITLE_TOP, mouseX, mouseY);
        }
        int metaY = y1 + META_TOP;
        if (row.statsX() >= 0) {
            int statsX = x1 + row.statsX();
            drawStat(graphics, font, Icons.Icon.STAT_WAYPOINTS, row.waypoints(), statsX, metaY);
            drawStat(graphics, font, Icons.Icon.STAT_INSTALLS, row.installs(),
                    statsX + statColumnWidth(font) + STAT_GAP, metaY);
            statsTooltip(graphics, font, statsX, metaY, row.statsW(), mouseX, mouseY);
        }
        if (row.zone() != null) graphics.text(font, row.zone(), x1 + row.zoneX(), metaY, ACCENT, false);
        drawMeta(graphics, font, row.meta(), x1, metaY, mouseX, mouseY);
    }

    /** One width for every row's zone column: the widest zone label on show, within reason. */
    static int zoneColumnWidth(Font font, Iterable<CatalogRouteSummary> routes) {
        int widest = 0;
        for (CatalogRouteSummary route : routes) widest = Math.max(widest, font.width(route.zoneLabel()));
        return Math.min(widest, ZONE_COLUMN_MAX);
    }

    /** Lays out the zone, then the publisher, starting at offset {@code x} within {@code maxWidth}. */
    static MetaLine zoneAndPublisher(Font font, CatalogRouteSummary route, int x, int maxWidth) {
        String zone = TextFit.ellipsize(font, route.zoneLabel(), Math.max(20, maxWidth * 3 / 5));
        int used = font.width(zone) + GAP;
        MetaLine publisher = publisherLine(font, route, x + used, maxWidth - used);
        return new MetaLine(zone, x, publisher.publisher(), publisher.publisherX(), publisher.checkX());
    }

    /**
     * "by name", followed by a green check when the publisher verified a Minecraft account;
     * hovering the check says so.
     */
    private static MetaLine publisherLine(Font font, CatalogRouteSummary route, int x, int maxWidth) {
        if (maxWidth < 24) return new MetaLine(null, x, null, x, -1);
        String publisher = Component.translatable("waypointer.screen.route_catalog.publisher.by",
                route.authorName().isBlank()
                        ? Component.translatable("waypointer.screen.route_catalog.publisher.unknown")
                        : Component.literal(route.authorName())).getString();
        int checkW = route.publisherMigrated() ? MIGRATED_W : 0;
        String shown = TextFit.ellipsize(font, publisher, maxWidth - checkW);
        int checkX = checkW == 0 ? -1 : x + font.width(shown) + 3;
        return new MetaLine(null, x, shown, x, checkX);
    }

    static void drawMeta(GuiGraphicsExtractor graphics, Font font, MetaLine line, int originX, int y,
                         int mouseX, int mouseY) {
        if (line.zone() != null) graphics.text(font, line.zone(), originX + line.zoneX(), y, ACCENT, false);
        if (line.publisher() == null) return;
        graphics.text(font, line.publisher(), originX + line.publisherX(), y, TEXT_DIM, false);
        if (line.checkX() < 0) return;
        int checkX = originX + line.checkX();
        Icons.drawAt(graphics, Icons.Icon.BADGE_CHECK, checkX + 3, y + 4, Theme.SUCCESS);
        if (mouseX >= checkX - 2 && mouseX < checkX + 9 && mouseY >= y - 2 && mouseY < y + 10) {
            graphics.setTooltipForNextFrame(font, font.split(Component.translatable(
                    "waypointer.screen.route_catalog.publisher.migrated"), 200), mouseX, mouseY);
        }
    }

    static int miningCultWidth(Font font) {
        return PILL_PAD + LOGO_W + PILL_PAD + font.width(Component.translatable(
                "waypointer.screen.route_catalog.tag.mining_cult.short")) + PILL_PAD;
    }

    static int drawMiningCult(GuiGraphicsExtractor graphics, Font font, int x, int y) {
        String label = Component.translatable("waypointer.screen.route_catalog.tag.mining_cult.short").getString();
        int w = miningCultWidth(font);
        graphics.fill(x, y - 2, x + w, y + 9, MINING_CULT_FILL);
        graphics.fill(x, y - 2, x + w, y - 1, MINING_CULT);
        graphics.fill(x, y + 8, x + w, y + 9, MINING_CULT);
        graphics.fill(x, y - 2, x + 1, y + 9, MINING_CULT);
        graphics.fill(x + w - 1, y - 2, x + w, y + 9, MINING_CULT);
        Icons.drawAt(graphics, Icons.Icon.BADGE_GEM, x + PILL_PAD + 4, y + 4, MINING_CULT_TEXT);
        graphics.text(font, label, x + PILL_PAD + LOGO_W + PILL_PAD, y, MINING_CULT_TEXT, false);
        return w;
    }

    static void miningCultTooltip(GuiGraphicsExtractor graphics, Font font, int pillX, int y, int mouseX, int mouseY) {
        if (mouseX < pillX || mouseX >= pillX + miningCultWidth(font) || mouseY < y - 2 || mouseY >= y + 9) return;
        graphics.setTooltipForNextFrame(font, font.split(Component.translatable(
                "waypointer.screen.route_catalog.tag.mining_cult.hover"), 200), mouseX, mouseY);
    }

    /** The row's status chip text, or null when the route needs no chip. */
    private static String installStateText(CatalogInstallState.Action action, CatalogRouteSummary route) {
        if (action == null) return null;
        String key = switch (action) {
            case INSTALLED, LOCAL_NEWER -> "waypointer.screen.route_catalog.state.installed";
            case UPDATE -> "waypointer.screen.route_catalog.state.update";
            case REPAIR -> "waypointer.screen.route_catalog.state.repair";
            case UNSUPPORTED_CODEC -> route.requiredModVersion().isEmpty()
                    ? "waypointer.screen.route_catalog.state.unsupported"
                    : "waypointer.screen.route_catalog.state.requires";
            default -> null;
        };
        return key == null ? null : Component.translatable(key, route.requiredModVersion()).getString();
    }

    private static int installStateColor(CatalogInstallState.Action action) {
        return action == CatalogInstallState.Action.INSTALLED || action == CatalogInstallState.Action.LOCAL_NEWER
                ? Theme.SUCCESS : Theme.WARNING;
    }

    static String compactCount(long value, LocalizedNumberFormatter numbers) {
        if (value < 1_000) return numbers.integer(Math.max(0, value));
        if (value < 1_000_000) return scaledCount(value, 1_000, "k", numbers);
        return scaledCount(value, 1_000_000, "M", numbers);
    }

    private static String scaledCount(
            long value, long unit, String suffix, LocalizedNumberFormatter numbers) {
        long tenths = value * 10 / unit;
        if (tenths >= 100 || tenths % 10 == 0) {
            return numbers.integer(tenths / 10) + suffix;
        }
        return numbers.oneDecimal(tenths / 10.0) + suffix;
    }

    /** Room for the widest compact count ("999k", "1.2M"), so every row's columns line up. */
    private static int statColumnWidth(Font font) {
        return STAT_ICON + STAT_ICON_GAP + font.width("888M");
    }

    static int statsWidth(Font font) {
        return statColumnWidth(font) * 2 + STAT_GAP;
    }

    private static void drawStat(GuiGraphicsExtractor graphics, Font font,
                                 Icons.Icon icon, String value, int x, int y) {
        int inset = (Icons.SIZE - STAT_ICON) / 2;
        Icons.draw(graphics, icon, x - inset, y - inset, TEXT_MUTED);
        graphics.text(font, value, x + STAT_ICON + STAT_ICON_GAP, y, TEXT_MUTED, false);
    }

    private void statsTooltip(GuiGraphicsExtractor graphics, Font font,
                              int x, int y, int width, int mouseX, int mouseY) {
        if (mouseX < x || mouseX >= x + width || mouseY < y - 2 || mouseY >= y + 10) return;
        graphics.setTooltipForNextFrame(font, font.split(Component.translatable(
                "waypointer.screen.route_catalog.row.stats",
                RouteCatalogScreen.waypointCount(route.waypointCount()),
                RouteCatalogScreen.installCount(route.downloads())), 200), mouseX, mouseY);
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        Component author = route.authorName().isBlank()
                ? Component.translatable("waypointer.screen.route_catalog.publisher.unknown")
                : Component.literal(route.authorName());
        MutableComponent description = Component.translatable(
                "waypointer.screen.route_catalog.row.narration",
                route.title(), route.zoneLabel(),
                RouteCatalogScreen.waypointCount(route.waypointCount()), author);
        description.append(Component.translatable(
                "waypointer.screen.route_catalog.row.downloads_narration",
                RouteCatalogScreen.installCount(route.downloads())));
        if (route.publisherMigrated()) {
            description.append(Component.literal(" (")).append(Component.translatable(
                    "waypointer.screen.route_catalog.publisher.migrated")).append(Component.literal(")"));
        }
        if (route.hasTag(CatalogRouteSummary.TAG_MINING_CULT)) {
            description.append(Component.literal(". ")).append(Component.translatable(
                    "waypointer.screen.route_catalog.tag.mining_cult"));
        }
        if (installAction == CatalogInstallState.Action.INSTALLED
                || installAction == CatalogInstallState.Action.LOCAL_NEWER) {
            description.append(Component.translatable(
                    "waypointer.screen.route_catalog.row.installed_narration"));
        }
        if (installAction == CatalogInstallState.Action.UNSUPPORTED_CODEC) {
            description.append(Component.literal(". "))
                    .append(RouteCatalogScreen.requiresLine(route.requiredModVersion()));
        }
        return selected
                ? Component.translatable(
                        "waypointer.screen.route_catalog.row.narration.selected", description)
                : description;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
