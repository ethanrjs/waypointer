package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.settings.RecentSettings;
import com.babbur.waypointer.screen.settings.SettingsCatalog;
import com.babbur.waypointer.screen.ui.TextFit;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Surfaces;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/** The settings screen's category list: its entries, scroll, drawing and icons. */
final class SettingsSidebar {
    record Entry(String id, String label) {}

    /** The appearance level being edited, or null for the settings screen itself. */
    private final AppearanceTarget target;
    private final List<SettingsCatalog.Category> categories;
    private final BooleanSupplier updatePageAvailable;
    private final ScrollState scroll = new ScrollState();
    private List<Entry> cache;

    SettingsSidebar(AppearanceTarget target, List<SettingsCatalog.Category> categories,
                    BooleanSupplier updatePageAvailable) {
        this.target = target;
        this.categories = categories;
        this.updatePageAvailable = updatePageAvailable;
    }

    /** Sidebar rows, built once and dropped whenever a setting, the scope or the update state changes. */
    List<Entry> entries() {
        if (cache == null) cache = buildEntries();
        return cache;
    }

    void invalidate() {
        cache = null;
    }

    /** Where the entry for {@code categoryId} is, or 0. */
    int indexOf(String categoryId) {
        List<Entry> entries = entries();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(categoryId)) return i;
        }
        return 0;
    }

    ScrollState scroll() {
        return scroll;
    }

    private List<Entry> buildEntries() {
        List<Entry> out = new ArrayList<>();
        if (target != null) {
            int count = target.scope().count();
            if (count > 0) {
                out.add(new Entry(SettingsScreen.CHANGED_ID, Component.translatable(
                        "waypointer.screen.appearance.changed_here", count).getString()));
            }
            for (SettingsCatalog.Category category : categories) {
                out.add(new Entry(category.id(), SettingsText.categoryLabel(category)));
            }
            return out;
        }
        if (!RecentSettings.isEmpty()) {
            out.add(new Entry(SettingsScreen.RECENT_ID,
                    Component.translatable("waypointer.screen.settings.recent").getString()));
        }
        for (SettingsCatalog.Category category : categories) {
            out.add(new Entry(category.id(), SettingsText.categoryLabel(category)));
        }
        if (updatePageAvailable.getAsBoolean()) {
            out.add(new Entry(SettingsScreen.UPDATE_ID,
                    Component.translatable("waypointer.screen.settings.update").getString()));
        }
        return out;
    }

    void reveal(int index, int viewportHeight) {
        scroll.setBounds(viewportHeight, entries().size() * ROW_H);
        scroll.ensureVisible(index * ROW_H, (index + 1) * ROW_H);
    }

    /** Draws the sidebar; returns the rail tooltip to show, or null. */
    Component render(GuiGraphicsExtractor g, Font font, SettingsScreen.Layout layout, int mouseX, int mouseY,
                     String activeCategoryId, boolean searching, Map<String, Integer> searchCategoryCounts) {
        Component railTooltip = null;
        int x1 = layout.sidebarLeft();
        int x2 = layout.sidebarRight();
        g.fill(x1, layout.top(), x2, layout.bottom(), Surfaces.translucent(target == null ? SURFACE : SettingsScreen.SCOPED_PANEL));
        g.fill(x2, layout.top(), x2 + 1, layout.bottom(), BORDER);
        boolean rail = layout.rail();
        if (!rail) {
            g.text(font, Component.translatable(target == null
                            ? "waypointer.screen.settings.categories"
                            : "waypointer.screen.appearance.sections"),
                    x1 + GAP, layout.top() + 10, TEXT_DIM, false);
        }

        int rowsTop = rowsTop(layout.top());
        int rowsBottom = layout.bottom() - GAP_TIGHT;
        if (rowsBottom <= rowsTop) return null;

        List<Entry> entries = entries();
        scroll.setBounds(rowsBottom - rowsTop, entries.size() * ROW_H);
        g.enableScissor(x1, rowsTop, x2, rowsBottom);
        for (int i = 0; i < entries.size(); i++) {
            int rowY = rowsTop - scroll.offset() + i * ROW_H;
            if (rowY + ROW_H <= rowsTop) continue;
            if (rowY >= rowsBottom) break;
            Entry entry = entries.get(i);
            boolean selected = !searching && entry.id().equals(activeCategoryId);
            boolean hovered = mouseX >= x1 && mouseX <= x2
                    && mouseY >= rowY && mouseY <= Math.min(rowsBottom, rowY + ROW_H);
            if (hovered) g.requestCursor(CursorTypes.POINTING_HAND);

            int bg = selected ? SELECTED : hovered ? HOVER : 0;
            if (bg != 0) g.fill(x1, rowY, x2, rowY + ROW_H, bg);
            boolean gold = SettingsScreen.UPDATE_ID.equals(entry.id());
            if (selected) g.fill(x1, rowY, x1 + 2, rowY + ROW_H, gold ? SettingsUpdatePage.GOLD : ACCENT);

            Icons.Icon icon = icon(entry.id());
            if (rail) {
                boolean empty = searching && searchCategoryCounts.getOrDefault(entry.id(), 0) == 0;
                int tint = gold ? SettingsUpdatePage.GOLD
                        : selected ? ACCENT : hovered ? TEXT : empty ? 0x60FFFFFF : TEXT_MUTED;
                if (icon != null) {
                    Icons.drawCentered(g, icon, x1 + 2, rowY, x2 - x1 - 2, ROW_H, tint);
                } else {
                    String initial = entry.label().isEmpty() ? "?" : entry.label().substring(0, 1);
                    g.text(font, initial, x1 + (x2 - x1 - font.width(initial)) / 2, rowY + 7, tint, false);
                }
                if (hovered) railTooltip = Component.literal(entry.label());
                continue;
            }
            int labelX = x1 + GAP + 2;
            if (icon != null) {
                Icons.draw(g, icon, labelX, rowY + (ROW_H - Icons.SIZE) / 2,
                        gold ? SettingsUpdatePage.GOLD : selected ? ACCENT : hovered ? TEXT : TEXT_MUTED);
                labelX += Icons.SIZE + GAP_TIGHT;
            }
            int labelMaxW = x2 - GAP - labelX;
            if (searching) {
                Integer count = searchCategoryCounts.get(entry.id());
                if (count != null && count > 0) {
                    String countStr = Integer.toString(count);
                    int countX = x2 - GAP - font.width(countStr);
                    g.text(font, countStr, countX, rowY + 7, TEXT_MUTED, false);
                    labelMaxW = countX - GAP_TIGHT - labelX;
                }
            }
            String clipped = TextFit.ellipsize(font, entry.label(), Math.max(12, labelMaxW));
            g.text(font, clipped, labelX, rowY + 7, gold ? SettingsUpdatePage.GOLD : selected ? TEXT : TEXT_DIM, false);
        }
        g.disableScissor();
        return railTooltip;
    }

    static Icons.Icon icon(String id) {
        return switch (id) {
            case SettingsScreen.RECENT_ID -> Icons.Icon.CLOCK;
            case SettingsScreen.CHANGED_ID -> Icons.Icon.SPARKLE;
            case SettingsScreen.UPDATE_ID -> Icons.Icon.STAR;
            case SettingsScreen.SCOPED_VISIBILITY_ID -> Icons.Icon.EYE;
            case "waypoints" -> Icons.Icon.PIN;
            case "appearance" -> Icons.Icon.BRUSH;
            case "routes" -> Icons.Icon.ROUTE;
            case "dungeons" -> Icons.Icon.SKULL;
            case "mining" -> Icons.Icon.DUNGEON_BREAKER;
            case "chat" -> Icons.Icon.CHAT;
            case "sharing" -> Icons.Icon.SHARE;
            case "system" -> Icons.Icon.GEAR;
            case "feedback" -> Icons.Icon.MAIL;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "waypoint_marker" -> Icons.Icon.MARKER;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "sequenced" -> Icons.Icon.PREV_NEXT;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "etherwarp" -> Icons.Icon.DUNGEON_ETHERWARP;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "labels" -> Icons.Icon.TAG;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "tracers" -> Icons.Icon.TRACER;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "beacon_beams" -> Icons.Icon.BEACON;
            case SettingsScreen.SCOPED_SECTION_PREFIX + "route_lines" -> Icons.Icon.ROUTE;
            default -> null;
        };
    }

    static int rowsTop(int panelTop) {
        return panelTop + 4 + BTN_H + GAP;
    }
}
