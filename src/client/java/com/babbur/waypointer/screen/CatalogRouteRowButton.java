package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogInstallState;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import static com.babbur.waypointer.screen.GuiTokens.ACCENT;
import static com.babbur.waypointer.screen.GuiTokens.BORDER;
import static com.babbur.waypointer.screen.GuiTokens.GAP;
import static com.babbur.waypointer.screen.GuiTokens.GAP_TIGHT;
import static com.babbur.waypointer.screen.GuiTokens.HOVER;
import static com.babbur.waypointer.screen.GuiTokens.SELECTED;
import static com.babbur.waypointer.screen.GuiTokens.TEXT;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_DIM;
import static com.babbur.waypointer.screen.GuiTokens.TEXT_MUTED;

final class CatalogRouteRowButton extends AbstractButton {
    static final int HEIGHT = 32;
    private static final int TITLE_TOP = 6;
    private static final int META_TOP = 18;
    static final int ICON_SLOT = 22;

    static final int MINING_CULT = 0xFF9B6BFF;
    private static final int MINING_CULT_FILL = 0xFF3A2470;
    private static final int MINING_CULT_TEXT = 0xFFEADFFF;

    final CatalogRouteSummary route;
    private final boolean selected;
    private final boolean divider;
    private final CatalogInstallState.Action installAction;
    private final int zoneColumn;
    private final Runnable onPress;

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

    @Override
    public void onPress(InputWithModifiers input) {
        onPress.run();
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
        RouteIcons.slotted(graphics, route.displayIcon(), x1 + GAP, y1 + (HEIGHT - ICON_SLOT) / 2, ICON_SLOT, 16);
        int textX = x1 + GAP + ICON_SLOT + GAP;
        int right = x2 - GAP;

        int stateW = drawInstallState(graphics, font, installAction, route, right, y1 + TITLE_TOP, true);
        int titleRight = right - (stateW > 0 ? stateW + GAP : 0);
        int badgeW = route.hasTag(CatalogRouteSummary.TAG_MINING_CULT) ? miningCultWidth(font) + GAP_TIGHT : 0;
        String title = GuiTokens.ellipsize(font, route.title(), Math.max(20, titleRight - textX - badgeW));
        graphics.text(font, title, textX, y1 + TITLE_TOP, TEXT, false);
        if (badgeW > 0) {
            int pillX = textX + font.width(title) + GAP_TIGHT;
            drawMiningCult(graphics, font, pillX, y1 + TITLE_TOP);
            miningCultTooltip(graphics, font, pillX, y1 + TITLE_TOP, mouseX, mouseY);
        }

        // Right to left: the two count columns, then the zone in a column of its own, so the
        // author gets the rest of the line. Too narrow for a column, the zone leads the line.
        int statsW = statsWidth(font);
        int metaRight = right;
        if (right - textX - statsW - GAP >= 60) {
            int statsX = right - statsW;
            drawStats(graphics, font, statsX, y1 + META_TOP);
            statsTooltip(graphics, font, statsX, y1 + META_TOP, statsW, mouseX, mouseY);
            metaRight = statsX - COLUMN_GAP;
        }
        int zoneX = metaRight - zoneColumn;
        if (zoneColumn > 0 && zoneX - GAP - textX >= 60) {
            graphics.text(font, GuiTokens.ellipsize(font, route.zoneLabel(), zoneColumn),
                    zoneX, y1 + META_TOP, ACCENT, false);
            drawPublisher(graphics, font, route, textX, y1 + META_TOP, zoneX - GAP - textX, mouseX, mouseY);
        } else {
            drawZoneAndPublisher(graphics, font, route, textX, y1 + META_TOP, metaRight - textX, mouseX, mouseY);
        }
    }

    private static final int COLUMN_GAP = 12;
    static final int ZONE_COLUMN_MAX = 110;

    /** One width for every row's zone column: the widest zone label on show, within reason. */
    static int zoneColumnWidth(Font font, Iterable<CatalogRouteSummary> routes) {
        int widest = 0;
        for (CatalogRouteSummary route : routes) widest = Math.max(widest, font.width(route.zoneLabel()));
        return Math.min(widest, ZONE_COLUMN_MAX);
    }

    static void drawZoneAndPublisher(GuiGraphicsExtractor graphics, Font font, CatalogRouteSummary route,
                                     int x, int y, int maxWidth, int mouseX, int mouseY) {
        String zone = GuiTokens.ellipsize(font, route.zoneLabel(), Math.max(20, maxWidth * 3 / 5));
        graphics.text(font, zone, x, y, ACCENT, false);
        int used = font.width(zone) + GAP;
        drawPublisher(graphics, font, route, x + used, y, maxWidth - used, mouseX, mouseY);
    }

    /** Room for the check after a migrated publisher's name: a gap, then the 7 px glyph. */
    private static final int MIGRATED_W = 10;

    /**
     * "by name", followed by a green check when the publisher verified a Minecraft account;
     * hovering the check says so.
     */
    private static void drawPublisher(GuiGraphicsExtractor graphics, Font font, CatalogRouteSummary route,
                                      int x, int y, int maxWidth, int mouseX, int mouseY) {
        if (maxWidth < 24) return;
        String publisher = Component.translatable("waypointer.screen.route_catalog.publisher.by",
                route.authorName().isBlank()
                        ? Component.translatable("waypointer.screen.route_catalog.publisher.unknown")
                        : Component.literal(route.authorName())).getString();
        int checkW = route.publisherMigrated() ? MIGRATED_W : 0;
        String shown = GuiTokens.ellipsize(font, publisher, maxWidth - checkW);
        graphics.text(font, shown, x, y, TEXT_DIM, false);
        if (checkW == 0) return;
        int checkX = x + font.width(shown) + 3;
        Icons.drawAt(graphics, Icons.Icon.BADGE_CHECK, checkX + 3, y + 4, GuiTokens.SUCCESS);
        if (mouseX >= checkX - 2 && mouseX < checkX + 9 && mouseY >= y - 2 && mouseY < y + 10) {
            graphics.setTooltipForNextFrame(font, font.split(Component.translatable(
                    "waypointer.screen.route_catalog.publisher.migrated"), 200), mouseX, mouseY);
        }
    }

    private static final int PILL_PAD = 3;
    private static final int LOGO_W = 8;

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

    static int drawInstallState(GuiGraphicsExtractor graphics, Font font, CatalogInstallState.Action action,
                                CatalogRouteSummary route, int right, int y, boolean compact) {
        if (action == null) return 0;
        String key;
        int color;
        switch (action) {
            case INSTALLED, LOCAL_NEWER -> {
                key = "waypointer.screen.route_catalog.state.installed";
                color = GuiTokens.SUCCESS;
            }
            case UPDATE -> {
                key = "waypointer.screen.route_catalog.state.update";
                color = GuiTokens.WARNING;
            }
            case REPAIR -> {
                key = "waypointer.screen.route_catalog.state.repair";
                color = GuiTokens.WARNING;
            }
            case UNSUPPORTED_CODEC -> {
                key = route.requiredModVersion().isEmpty()
                        ? "waypointer.screen.route_catalog.state.unsupported"
                        : "waypointer.screen.route_catalog.state.requires";
                color = GuiTokens.WARNING;
            }
            default -> {
                return 0;
            }
        }
        // A status chip, the same badge style My Published Routes uses for Public and Changed.
        String text = Component.translatable(key, route.requiredModVersion()).getString();
        int w = GuiTokens.chipWidth(font, text);
        GuiTokens.drawChip(graphics, font, text, right - w, y - 2, color);
        return w;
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

    private static final int STAT_ICON = 7;
    private static final int STAT_ICON_GAP = 3;
    private static final int STAT_GAP = 8;

    /** Room for the widest compact count ("999k", "1.2M"), so every row's columns line up. */
    private static int statColumnWidth(Font font) {
        return STAT_ICON + STAT_ICON_GAP + font.width("888M");
    }

    static int statsWidth(Font font) {
        return statColumnWidth(font) * 2 + STAT_GAP;
    }

    /**
     * Waypoint and install counts as two fixed columns: each 7 px glyph sits at the same x on
     * every row, level with the digits, and its count starts right after it.
     */
    private void drawStats(GuiGraphicsExtractor graphics, Font font, int x, int y) {
        LocalizedNumberFormatter numbers = LocalizedNumberFormatter.active();
        drawStat(graphics, font, Icons.Icon.STAT_WAYPOINTS,
                compactCount(route.waypointCount(), numbers), x, y);
        drawStat(graphics, font, Icons.Icon.STAT_INSTALLS,
                compactCount(route.downloads(), numbers), x + statColumnWidth(font) + STAT_GAP, y);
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
