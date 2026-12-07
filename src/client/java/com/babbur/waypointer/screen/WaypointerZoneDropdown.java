package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.OVERLAY;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.DUNGEON_ROOMS_ZONE_ID;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.canRetargetRoute;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.currentDungeonRoomZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.currentZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.displayZoneLabel;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.dungeonSecretRoomCount;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomsZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isTemporaryZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.islandDropdownIdsForManager;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.structureMenuZoneId;

/**
 * The island picker under the route menu's zone selector: islands and dungeon tabs, a search,
 * the "show more" toggle, and the "move route to" mode. Its zone list is cached and rebuilt only
 * when the routes, the search or the filter change.
 */
final class WaypointerZoneDropdown {

    static final int WIDTH = 210;
    private static final long MODEL_MAX_AGE_MS = 1_000L;
    private static final int TEXT_INSET_Y = 7;
    private static final int TAB_TEXT_INSET_Y = 6;
    private static final int SEARCH_ARROW_ROOM = 18;
    private static final int SEARCH_HIT_ARROW_ROOM = 16;
    private static final int MIN_LABEL_W = 12;
    private static final int CURRENT_DOT = 4;
    private static final int CURRENT_DOT_ROOM = 12;
    /** How far around the current-zone dot its tooltip answers. */
    private static final int CURRENT_DOT_HOVER = 3;
    private static final int SELECTED_BAR = 2;
    private static final int CURRENT_STRUCTURE_DOT = 0xFF5599FF;
    /** How far a family's zones sit in from its row. */
    private static final int NESTED_INDENT = 10;
    /** Rows below the text's top where its capitals are centred. */
    private static final int CAP_CENTER = 3;

    private enum Tab { ISLANDS, DUNGEONS }

    private record Geometry(int x1, int y1, int x2, int y2, int tabsTop, int tabsBottom,
                            int rowsTop, int rowsBottom) {}

    private record ModelKey(long dataGeneration, String query, boolean showAll, String movingGroupId,
                            String selectedZoneId, String currentZoneId, String structureZoneId,
                            Set<String> expandedFamilies) {}

    /** Row ids that open or close a family of zones instead of showing a zone. */
    static final String FAMILY_ROW_PREFIX = "\u0000family:";
    private static final Pattern CATACOMBS_FLOOR = Pattern.compile("dungeon_f\\d+");
    private static final Pattern MASTER_MODE_FLOOR = Pattern.compile("dungeon_m\\d+");

    /** The zone rows, whether the "show more" row appears, and every row's route count. */
    private record Model(List<String> ids, boolean showToggle, Map<String, Integer> counts, Set<String> nested) {}

    private final WaypointerScreen screen;
    private final LongSupplier clock;
    private final ScrollState scroll = new ScrollState();
    private boolean open;
    private Tab tab = Tab.ISLANDS;
    private boolean showAllIslands;
    private String movingGroupId;
    private String zoneSearchQuery = "";
    private boolean zoneSearchFocusPending;
    private final Set<String> expandedFamilies = new HashSet<>();
    private ModelKey modelKey;
    private long modelBuiltAt;
    private Model model;

    WaypointerZoneDropdown(WaypointerScreen screen) {
        this(screen, System::currentTimeMillis);
    }

    WaypointerZoneDropdown(WaypointerScreen screen, LongSupplier clock) {
        this.screen = screen;
        this.clock = clock;
    }

    boolean isOpen() {
        return open;
    }

    boolean movingRoute() {
        return movingGroupId != null;
    }

    String zoneSearchQuery() {
        return zoneSearchQuery;
    }

    /** Closes the dropdown and leaves "move route to" mode. */
    void close() {
        open = false;
        movingGroupId = null;
        scroll.releaseBar();
        syncZoneSearchVisibility();
    }

    void toggle() {
        movingGroupId = null;
        if (open) {
            close();
            return;
        }
        tab = isDungeonRoomsZone(screen.selectedZoneId) ? Tab.DUNGEONS : Tab.ISLANDS;
        showAllIslands = false;
        openDropdown();
        scroll.setOffset(scrollForSelectedZone());
    }

    /** Opens the island list to pick a new zone for {@code group}. */
    void startMove(WaypointGroup group) {
        movingGroupId = group.id();
        tab = Tab.ISLANDS;
        showAllIslands = true;
        openDropdown();
        scroll.reset();
    }

    private void openDropdown() {
        open = true;
        resetZoneSearch();
    }

    boolean zoneSearchShown() {
        return open && tab == Tab.ISLANDS;
    }

    private boolean zoneSearchActive() {
        return zoneSearchShown() && !zoneSearchQuery.isBlank();
    }

    void onZoneSearchChanged(String raw) {
        String next = raw == null ? "" : raw;
        if (next.equals(zoneSearchQuery)) return;
        zoneSearchQuery = next;
        scroll.reset();
    }

    void syncZoneSearchVisibility() {
        EditBox box = screen.zoneSearchBox();
        if (box == null) return;
        box.visible = zoneSearchShown();
        if (!box.visible && screen.getFocused() == box) screen.setFocused(null);
    }

    private void resetZoneSearch() {
        zoneSearchQuery = "";
        EditBox box = screen.zoneSearchBox();
        if (box != null) box.setValue("");
        syncZoneSearchVisibility();
        if (box != null && box.visible) {
            screen.setFocused(box);
            zoneSearchFocusPending = true;
        }
    }

    void tick() {
        if (!zoneSearchFocusPending) return;
        zoneSearchFocusPending = false;
        EditBox box = screen.zoneSearchBox();
        if (box != null && box.visible) screen.setFocused(box);
    }

    // Model --------------------------------------------------------------------------------------

    private Model model() {
        ModelKey key = new ModelKey(screen.dataGeneration(), zoneSearchActive() ? zoneSearchQuery : "",
                showAllIslands, movingGroupId, screen.selectedZoneId, currentZoneId(screen.manager),
                currentStructureZoneId(), Set.copyOf(expandedFamilies));
        long now = clock.getAsLong();
        if (key.equals(modelKey) && model != null && now - modelBuiltAt < MODEL_MAX_AGE_MS) return model;
        model = buildModel(key);
        modelKey = key;
        modelBuiltAt = now;
        return model;
    }

    private Model buildModel(ModelKey key) {
        var manager = screen.manager;
        boolean searching = !key.query().isBlank();
        List<String> withEmpty = islandDropdownIdsForManager(manager, true, key.structureZoneId());
        List<String> populated = islandDropdownIdsForManager(manager, false, key.structureZoneId());
        List<String> ids = new ArrayList<>(key.showAll() || key.movingGroupId() != null || searching
                ? withEmpty : populated);
        if (key.movingGroupId() != null) {
            WaypointGroup moving = manager.get(key.movingGroupId());
            ids.removeIf(id -> !canRetargetRoute(moving, id));
        }
        String selected = key.selectedZoneId();
        if (key.movingGroupId() == null && !isTemporaryZone(selected) && !isDungeonRoomsZone(selected)
                && !ids.contains(selected)) {
            ids.add(0, selected);
        }
        if (searching) {
            String[] tokens = WaypointerScreen.searchTokens(key.query());
            ids.removeIf(id -> !WaypointerScreen.zoneMatchesSearch(id, displayZoneLabel(id), tokens));
        }
        boolean canToggleEmpty = withEmpty.size() > populated.size();
        boolean showToggle = key.movingGroupId() == null && !searching && canToggleEmpty;
        Map<String, Integer> counts = new HashMap<>();
        for (String id : ids) counts.put(id, countForZone(id));
        // A search or a move lists matches flat; browsing folds mineshafts and dungeon floors.
        List<String> rows = searching || key.movingGroupId() != null ? ids
                : foldFamilies(ids, key.expandedFamilies(), key.selectedZoneId(), key.currentZoneId());
        for (String row : rows) {
            String family = familyOfRow(row);
            if (family == null) continue;
            int total = 0;
            for (String id : ids) {
                if (family.equals(familyOf(id))) total += counts.getOrDefault(id, 0);
            }
            counts.put(row, total);
        }
        return new Model(List.copyOf(rows), showToggle, counts, nestedRows(rows));
    }

    /** The zones listed under an open family's row (drawn indented). */
    static Set<String> nestedRows(List<String> rows) {
        Set<String> nested = new HashSet<>();
        String open = null;
        for (String row : rows) {
            String family = familyOfRow(row);
            if (family != null) {
                open = family;
                continue;
            }
            if (open != null && open.equals(familyOf(row))) nested.add(row);
            else open = null;
        }
        return nested;
    }

    /** The family a zone folds into ("mineshaft", "catacombs", "master_mode"), or null. */
    static String familyOf(String zoneId) {
        if (zoneId == null) return null;
        if (zoneId.startsWith("mineshaft_")) return "mineshaft";
        if (CATACOMBS_FLOOR.matcher(zoneId).matches()) return "catacombs";
        if (MASTER_MODE_FLOOR.matcher(zoneId).matches()) return "master_mode";
        return null;
    }

    static String familyOfRow(String rowId) {
        return rowId != null && rowId.startsWith(FAMILY_ROW_PREFIX)
                ? rowId.substring(FAMILY_ROW_PREFIX.length()) : null;
    }

    /**
     * Replaces each family of two or more zones with one header row where its first zone was,
     * followed by its zones when the family is open. The selected zone and the zone the player is
     * in stay where they are, outside any family.
     */
    static List<String> foldFamilies(List<String> ids, Set<String> expanded, String selectedId, String currentId) {
        Map<String, List<String>> members = new LinkedHashMap<>();
        for (String id : ids) {
            String family = familyOf(id);
            if (family == null || id.equals(selectedId) || id.equals(currentId)) continue;
            members.computeIfAbsent(family, f -> new ArrayList<>()).add(id);
        }
        members.values().removeIf(list -> list.size() < 2);
        List<String> out = new ArrayList<>(ids.size());
        Set<String> placed = new HashSet<>();
        for (String id : ids) {
            String family = familyOf(id);
            List<String> group = family == null ? null : members.get(family);
            if (group == null || !group.contains(id)) {
                out.add(id);
                continue;
            }
            if (!placed.add(family)) continue;
            out.add(FAMILY_ROW_PREFIX + family);
            if (expanded.contains(family)) out.addAll(group);
        }
        return out;
    }

    private int countForZone(String zoneId) {
        var manager = screen.manager;
        if (isTemporaryZone(zoneId)) {
            int count = 0;
            for (WaypointGroup group : manager.allGroups()) {
                if (group.temp()) count += group.size();
            }
            return count;
        }
        if (isDungeonRoomsZone(zoneId)) return dungeonSecretRoomCount(manager);
        return WaypointerZoneCatalog.normalGroupCountForZone(manager, zoneId);
    }

    private int rowCount(Model model) {
        return tab == Tab.DUNGEONS ? 1 : model.ids().size() + (model.showToggle() ? 1 : 0);
    }

    String currentStructureZoneId() {
        var tracker = screen.services.crystalHollowsTracker();
        if (!"crystal_hollows".equals(currentZoneId(screen.manager))
                || tracker == null || !tracker.active()) return null;
        return structureMenuZoneId(tracker.sidebarStructure());
    }

    // Geometry -----------------------------------------------------------------------------------

    private Geometry geometry(int rowCount) {
        int x2 = screen.width - PAD_OUTER;
        int x1 = x2 - WIDTH;
        int y1 = WaypointerScreen.HEADER_BTN_Y + BTN_H + GAP_TIGHT;
        int maxBottom = Math.max(y1 + BTN_H + ROW_H + 3, screen.layoutForRouteList().bottom());
        int tabsTop = y1 + 1;
        int tabsBottom = tabsTop + BTN_H;
        int rowsTop = tabsBottom + 1;
        int availableRows = Math.max(1, (maxBottom - rowsTop - 1) / ROW_H);
        int visibleRows = MathUtil.clampLowWins(availableRows, 1, rowCount);
        int y2 = rowsTop + visibleRows * ROW_H + 1;
        return new Geometry(x1, y1, x2, y2, tabsTop, tabsBottom, rowsTop, y2 - 1);
    }

    private Geometry syncedGeometry(Model model) {
        int rowCount = rowCount(model);
        Geometry geo = geometry(rowCount);
        scroll.setBounds(geo.rowsBottom() - geo.rowsTop(), rowCount * ROW_H);
        return geo;
    }

    private int scrollForSelectedZone() {
        if (tab == Tab.DUNGEONS) return 0;
        Model model = model();
        int index = model.ids().indexOf(screen.selectedZoneId);
        if (index <= 0) return 0;
        Geometry geo = syncedGeometry(model);
        int viewport = geo.rowsBottom() - geo.rowsTop();
        return index * ROW_H - Math.max(0, viewport / 2 - ROW_H / 2);
    }

    // Rendering ----------------------------------------------------------------------------------

    void render(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        if (!open) return;
        Font font = screen.routeListFont();
        Model model = model();
        Geometry geo = syncedGeometry(model);
        screen.fillOutlinedOverlay(g, geo.x1(), geo.y1(), geo.x2(), geo.y2());
        renderTabs(g, font, geo, mouseX, mouseY);

        if (tab == Tab.DUNGEONS) {
            centeredText(g, font, Component.translatable("waypointer.screen.main.dungeons.all_rooms").getString(),
                    geo, geo.rowsTop() + TEXT_INSET_Y, WaypointerScreen.DUNGEON_ROOM_ACCENT);
            return;
        }
        renderZoneSearch(g, mouseX, mouseY, partial);
        List<String> ids = model.ids();
        if (ids.isEmpty() && zoneSearchActive()) {
            centeredText(g, font, Component.translatable("waypointer.screen.main.zone_search.empty").getString(),
                    geo, geo.rowsTop() + TEXT_INSET_Y, TEXT_MUTED);
            return;
        }

        String currentId = currentZoneId(screen.manager);
        String structureId = currentStructureZoneId();
        int offset = scroll.offset();
        g.enableScissor(geo.x1(), geo.rowsTop(), geo.x2(), geo.rowsBottom());
        for (int i = 0; i < ids.size(); i++) {
            int rowY = geo.rowsTop() - offset + i * ROW_H;
            if (rowY + ROW_H <= geo.rowsTop()) continue;
            if (rowY >= geo.rowsBottom()) break;
            String id = ids.get(i);
            boolean hovered = rowHovered(geo, rowY, mouseX, mouseY);
            if (hovered) g.requestCursor(CursorTypes.POINTING_HAND);
            String family = familyOfRow(id);
            if (family != null) {
                drawFamilyRow(g, font, geo.x1() + 1, rowY, geo.x2() - 1, family,
                        model.counts().getOrDefault(id, 0), hovered, i < ids.size() - 1);
            } else {
                drawZoneRow(g, font, geo.x1() + 1, rowY, geo.x2() - 1, id, model.counts().getOrDefault(id, 0),
                        hovered, currentId, structureId, i < ids.size() - 1,
                        model.nested().contains(id) ? NESTED_INDENT : 0, mouseX, mouseY);
            }
        }
        if (model.showToggle()) {
            int rowY = geo.rowsTop() - offset + ids.size() * ROW_H;
            if (rowY < geo.rowsBottom() && rowY + ROW_H > geo.rowsTop()) {
                boolean hovered = rowHovered(geo, rowY, mouseX, mouseY);
                if (hovered) {
                    g.fill(geo.x1() + 1, rowY, geo.x2() - 1, rowY + ROW_H, HOVER);
                    g.requestCursor(CursorTypes.POINTING_HAND);
                }
                g.fill(geo.x1() + 1, rowY, geo.x2() - 1, rowY + 1, BORDER);
                String label = Component.translatable(showAllIslands
                        ? "waypointer.screen.main.show_less"
                        : "waypointer.screen.main.show_more").getString();
                g.text(font, label, geo.x1() + (geo.x2() - geo.x1() - font.width(label)) / 2,
                        rowY + TEXT_INSET_Y, hovered ? TEXT : ACCENT, false);
            }
        }
        g.disableScissor();
        scroll.drawBar(g, geo.x2() - 1, geo.rowsTop(), geo.rowsBottom() - geo.rowsTop(), false);
    }

    private static boolean rowHovered(Geometry geo, int rowY, int mouseX, int mouseY) {
        return Rect.containsEdges(geo.x1(), Math.max(rowY, geo.rowsTop()), geo.x2(),
                Math.min(rowY + ROW_H, geo.rowsBottom()), mouseX, mouseY);
    }

    private static void centeredText(GuiGraphicsExtractor g, Font font, String label, Geometry geo,
                                     int y, int color) {
        g.text(font, label, geo.x1() + (geo.x2() - geo.x1() - font.width(label)) / 2, y, color, false);
    }

    private void renderZoneSearch(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        EditBox box = screen.zoneSearchBox();
        Button selector = screen.islandSelectorButton();
        if (box == null || !zoneSearchShown() || selector == null) return;
        int x1 = selector.getX();
        int y1 = selector.getY();
        int x2 = x1 + selector.getWidth();
        int y2 = y1 + selector.getHeight();
        g.fill(x1, y1, x2, y2, OVERLAY);
        Surfaces.outline(g, x1, y1, x2, y2, ACCENT);
        g.nextStratum();
        box.setX(x1 + GAP);
        box.setY(y1 + (BTN_H - 8) / 2);
        box.setWidth(x2 - x1 - GAP - SEARCH_ARROW_ROOM);
        box.extractRenderState(g, mouseX, mouseY, partial);
        renderSelectorDirection(g);
    }

    void renderSelectorDirection(GuiGraphicsExtractor g) {
        Button selector = screen.islandSelectorButton();
        if (selector == null) return;
        GuiTokens.drawDirectionGlyph(g, open ? GuiTokens.Direction.UP : GuiTokens.Direction.DOWN,
                selector.getX() + selector.getWidth() - GAP - 5,
                selector.getY() + selector.getHeight() / 2,
                open ? ACCENT : TEXT_DIM);
    }

    private void renderTabs(GuiGraphicsExtractor g, Font font, Geometry geo, int mouseX, int mouseY) {
        if (movingGroupId != null) {
            g.fill(geo.x1() + 1, geo.tabsTop(), geo.x2() - 1, geo.tabsBottom(), SELECTED);
            centeredText(g, font, Component.translatable("waypointer.screen.main.move_route_to").getString(),
                    geo, geo.tabsTop() + TAB_TEXT_INSET_Y, TEXT);
            g.fill(geo.x1() + 1, geo.tabsBottom(), geo.x2() - 1, geo.tabsBottom() + 1, BORDER);
            return;
        }
        int split = (geo.x1() + geo.x2()) / 2;
        drawTab(g, font, geo.x1() + 1, split, geo.tabsTop(), geo.tabsBottom(),
                Component.translatable("waypointer.screen.main.islands").getString(),
                tab == Tab.ISLANDS, mouseX, mouseY);
        drawTab(g, font, split, geo.x2() - 1, geo.tabsTop(), geo.tabsBottom(),
                Component.translatable("waypointer.screen.main.dungeons").getString(),
                tab == Tab.DUNGEONS, mouseX, mouseY);
        g.fill(split, geo.tabsTop(), split + 1, geo.tabsBottom() - 1, BORDER);
        g.fill(geo.x1() + 1, geo.tabsBottom(), geo.x2() - 1, geo.tabsBottom() + 1, BORDER);
        if (tab == Tab.ISLANDS) {
            g.fill(geo.x1() + 1, geo.tabsBottom() - 1, split + 1, geo.tabsBottom(), ACCENT);
        } else {
            g.fill(split, geo.tabsBottom() - 1, geo.x2() - 1, geo.tabsBottom(), ACCENT);
        }
    }

    private static void drawTab(GuiGraphicsExtractor g, Font font, int x1, int x2, int y1, int y2,
                                String label, boolean selected, int mouseX, int mouseY) {
        boolean hovered = Rect.containsEdges(x1, y1, x2, y2, mouseX, mouseY);
        if (selected || hovered) g.fill(x1, y1, x2, y2, selected ? SELECTED : HOVER);
        g.text(font, label, x1 + (x2 - x1 - font.width(label)) / 2, y1 + TAB_TEXT_INSET_Y,
                selected || hovered ? TEXT : TEXT_DIM, false);
        if (hovered) g.requestCursor(CursorTypes.POINTING_HAND);
    }

    private void drawZoneRow(GuiGraphicsExtractor g, Font font, int x1, int y, int x2, String zoneId, int count,
                             boolean hovered, String currentId, String structureId, boolean divider, int indent,
                             int mouseX, int mouseY) {
        boolean selected = zoneId.equals(screen.selectedZoneId);
        boolean temporary = isTemporaryZone(zoneId);
        boolean dungeonParent = isDungeonRoomsZone(zoneId);
        boolean currentStructure = zoneId.equals(structureId);
        boolean isCurrent = currentStructure || !temporary
                && (zoneId.equals(currentId) || (dungeonParent && isDungeonRoomZone(currentId)));
        int bg = selected ? SELECTED : hovered ? HOVER : 0;
        if (bg != 0) g.fill(x1, y, x2, y + ROW_H, bg);

        boolean isUnknown = Zone.UNKNOWN.id().equals(zoneId);
        int accent = temporary ? WaypointerScreen.TEMPORARY_ACCENT
                : dungeonParent ? WaypointerScreen.DUNGEON_ROOM_ACCENT
                : ACCENT;
        // The selected zone gets a bar down its left edge, like the selected section of a sidebar.
        if (selected && (!isUnknown || temporary)) {
            g.fill(x1, y, x1 + SELECTED_BAR, y + ROW_H, accent);
        }

        int textColor = isUnknown && !temporary ? TEXT_MUTED : selected ? TEXT : TEXT_DIM;
        if (count == 0 && !selected && !isCurrent) textColor = TEXT_MUTED;

        String countStr = Integer.toString(count);
        int countX = (isCurrent ? x2 - GAP - CURRENT_DOT_ROOM : x2 - GAP) - font.width(countStr);
        int labelX = x1 + GAP + indent;
        int labelMaxW = Math.max(MIN_LABEL_W, countX - GAP_TIGHT - labelX);
        g.text(font, TextFit.ellipsize(font, displayZoneLabel(zoneId), labelMaxW), labelX, y + TEXT_INSET_Y,
                textColor, false);

        if (isCurrent) {
            int dotX = x2 - GAP - CURRENT_DOT - 2;
            int dotY = y + ROW_H / 2 - CURRENT_DOT / 2;
            g.fill(dotX, dotY, dotX + CURRENT_DOT, dotY + CURRENT_DOT,
                    currentStructure ? CURRENT_STRUCTURE_DOT : accent);
            if (Rect.containsEdges(dotX - CURRENT_DOT_HOVER, dotY - CURRENT_DOT_HOVER,
                    dotX + CURRENT_DOT + CURRENT_DOT_HOVER, dotY + CURRENT_DOT + CURRENT_DOT_HOVER, mouseX, mouseY)) {
                g.setTooltipForNextFrame(font, Component.translatable(currentStructure
                        ? "waypointer.screen.main.current_structure"
                        : "waypointer.screen.main.current_zone"), mouseX, mouseY);
            }
        }
        g.text(font, countStr, countX, y + TEXT_INSET_Y, TEXT_MUTED, false);
        if (divider) g.fill(x1, y + ROW_H - 1, x2, y + ROW_H, BORDER);
    }

    private void drawFamilyRow(GuiGraphicsExtractor g, Font font, int x1, int y, int x2, String family, int count,
                               boolean hovered, boolean divider) {
        if (hovered) g.fill(x1, y, x2, y + ROW_H, HOVER);
        boolean expanded = expandedFamilies.contains(family);
        // Centred on the capitals of the label, not on the row.
        GuiTokens.drawDirectionGlyph(g, expanded ? GuiTokens.Direction.DOWN : GuiTokens.Direction.RIGHT,
                x1 + GAP + 3, y + TEXT_INSET_Y + CAP_CENTER, hovered ? TEXT : TEXT_DIM);
        String countStr = Integer.toString(count);
        int countX = x2 - GAP - font.width(countStr);
        int labelX = x1 + GAP + 12;
        int labelMaxW = Math.max(MIN_LABEL_W, countX - GAP_TIGHT - labelX);
        String label = Component.translatable("waypointer.screen.main.zone_family." + family).getString();
        // Like a zone row: dimmer when none of its zones has routes, the arrow still marks it clickable.
        int labelColor = hovered ? TEXT : count == 0 ? TEXT_MUTED : TEXT_DIM;
        g.text(font, TextFit.ellipsize(font, label, labelMaxW), labelX, y + TEXT_INSET_Y, labelColor, false);
        g.text(font, countStr, countX, y + TEXT_INSET_Y, TEXT_MUTED, false);
        if (divider) g.fill(x1, y + ROW_H - 1, x2, y + ROW_H, BORDER);
    }

    // Input --------------------------------------------------------------------------------------

    private boolean overZoneSearch(double mx, double my) {
        Button selector = screen.islandSelectorButton();
        return zoneSearchShown() && selector != null
                && Rect.contains(selector.getX(), selector.getY(),
                        selector.getWidth() - SEARCH_HIT_ARROW_ROOM, selector.getHeight(), mx, my);
    }

    /** Handles a click while open; every click is consumed. */
    boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!open) return false;
        double mx = event.x();
        double my = event.y();
        Model model = model();
        Geometry geo = syncedGeometry(model);
        EditBox box = screen.zoneSearchBox();
        if (box != null && overZoneSearch(mx, my)) {
            screen.setFocused(box);
            box.mouseClicked(event, doubleClick);
            return true;
        }
        if (!Rect.containsEdges(geo.x1(), geo.y1(), geo.x2(), geo.y2(), mx, my)) {
            close();
            return true;
        }
        if (my >= geo.tabsTop() && my < geo.tabsBottom()) {
            if (movingGroupId == null) selectTab(mx < (geo.x1() + geo.x2()) / 2.0 ? Tab.ISLANDS : Tab.DUNGEONS);
            return true;
        }
        if (tab == Tab.DUNGEONS) return true;
        if (event.button() == InputCompat.MOUSE_BUTTON_LEFT && scroll.pressBar(mx, my)) return true;
        int idx = WaypointerScreen.dropdownRowIndexAt(my, geo.rowsTop(), geo.rowsBottom(),
                scroll.offset(), rowCount(model));
        if (idx >= 0 && idx < model.ids().size()) {
            String family = familyOfRow(model.ids().get(idx));
            if (family != null) {
                if (!expandedFamilies.remove(family)) expandedFamilies.add(family);
                return true;
            }
            selectZone(model.ids().get(idx));
        } else if (model.showToggle() && idx == model.ids().size()) {
            showAllIslands = !showAllIslands;
            scroll.reset();
        }
        return true;
    }

    private void selectTab(Tab next) {
        tab = next;
        if (next == Tab.ISLANDS) {
            if (isDungeonRoomsZone(screen.selectedZoneId)) {
                String currentIsland = currentZoneId(screen.manager);
                if (isDungeonRoomZone(currentIsland)) {
                    List<String> visibleIslands = islandDropdownIdsForManager(screen.manager);
                    currentIsland = visibleIslands.isEmpty() ? Zone.UNKNOWN.id() : visibleIslands.get(0);
                }
                screen.showZone(currentIsland, null);
            }
        } else {
            screen.showZone(DUNGEON_ROOMS_ZONE_ID, currentDungeonRoomZoneId(screen.manager));
        }
        scroll.reset();
        syncZoneSearchVisibility();
        EditBox box = screen.zoneSearchBox();
        if (box != null && box.visible) screen.setFocused(box);
    }

    /** Picks a zone: shows it, or in "move route to" mode moves the route there. */
    void selectZone(String zoneId) {
        boolean moving = movingGroupId != null;
        String groupId = movingGroupId;
        close();
        if (moving) {
            screen.moveRouteToZone(screen.manager.get(groupId), zoneId);
            return;
        }
        if (zoneId.equals(screen.selectedZoneId)) return;
        screen.showZone(zoneId, null);
    }

    /** Moves the list's scrollbar thumb while it is being dragged. */
    boolean mouseDragged(double mouseY) {
        return open && scroll.dragBar(mouseY);
    }

    boolean mouseReleased() {
        return scroll.releaseBar();
    }

    boolean mouseScrolled(double mouseX, double mouseY, double vertical) {
        if (!open) return false;
        Geometry geo = syncedGeometry(model());
        if (!Rect.containsEdges(geo.x1(), geo.y1(), geo.x2(), geo.y2(), mouseX, mouseY)) return false;
        scroll.scroll(vertical, ROW_H);
        return true;
    }

    /** Enter in the zone search picks the first match. */
    boolean confirmZoneSearch() {
        if (!zoneSearchShown()) return false;
        List<String> matches = model().ids();
        if (zoneSearchActive() && !matches.isEmpty() && familyOfRow(matches.get(0)) == null) {
            selectZone(matches.get(0));
        }
        return true;
    }
}
