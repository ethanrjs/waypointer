package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.RouteIcon;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.debug.DebugEventLog;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.data.DungeonRoomCatalogEntry;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import com.babbur.waypointer.screen.RouteListRows.Row;
import com.babbur.waypointer.screen.ui.Pointer;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.TextFit;
import com.babbur.waypointer.screen.ui.Tooltips;
import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.babbur.waypointer.screen.ui.Theme;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BORDER_STRONG;
import static com.babbur.waypointer.screen.ui.Theme.BTN_H;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_SECTION;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.OVERLAY;
import static com.babbur.waypointer.screen.ui.Theme.PAD_OUTER;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.SURFACE_SUBTLE;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.DUNGEON_ROOMS_ZONE_ID;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.displayZoneLabel;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomsZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isTemporaryZone;

/** The route menu's scrolling list: rows, selection clicks, drag-to-reorder and keyboard navigation. */
final class WaypointerRouteList {

    static final int ROW_PITCH = ROW_H + 4;
    static final int INFO_BUTTON_SIZE = 11;

    private static final int ROW_BOX_H = ROW_H + 2;
    private static final int LIST_BOTTOM_PAD = 8;
    private static final int ROUTE_TOGGLE_CHIP_W = 54;
    private static final int ROUTE_TOGGLE_CHIP_H = 14;
    private static final int ROUTE_ICON_SIZE = 16;
    private static final int CHIP_FILL = 0xE0181D22;
    private static final int EMPTY_ICON_SCALE = 2;
    private static final int MIN_TEXT_W = 12;
    private static final int MOUSE_BUTTON_LEFT = InputConstants.MOUSE_BUTTON_LEFT;
    private static final int MOUSE_BUTTON_RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    private static final String DEBUG_SOURCE = "WaypointerRouteList";
    private static final String[] INFO_IDS = {
            "right_click", "double_click", "space", "toggle_chip", "multi_select", "select_all", "delete",
    };

    private final WaypointerScreen screen;
    private final RouteListRows rowCache;
    private final ScrollState scroll = new ScrollState();
    private ListNavigationWidget navigation;
    private String dragGroupId;
    private double dragStartX;
    private double dragStartY;
    private double dragRowOffsetY;
    private double dragMouseX;
    private double dragMouseY;
    private boolean dragging;
    private DropTarget dropTarget;

    record DropTarget(String folderId, String beforeGroupId) {
    }

    WaypointerRouteList(WaypointerScreen screen) {
        this.screen = screen;
        this.rowCache = new RouteListRows(screen.manager);
    }

    // Lifecycle and model ------------------------------------------------------------------------

    void listen() {
        rowCache.listen();
    }

    void stopListening() {
        rowCache.stopListening();
    }

    void invalidateRows() {
        rowCache.invalidate();
    }

    long dataGeneration() {
        return rowCache.dataGeneration();
    }

    List<Row> rows() {
        return rowCache.rows(screen.selectedZoneId, screen.searchQuery);
    }

    void resetNavigation() {
        navigation = null;
        clearDrag();
        scroll.endDrag();
    }

    void scrollToTop() {
        scroll.reset();
    }

    int scrollOffset() {
        return scroll.offset();
    }

    void buildNavigation(int left, int panelTop, int right, int bottom) {
        int rowsTop = rowsTop(panelTop);
        int listHeight = bottom - rowsTop;
        if (listHeight <= 0) return;
        navigation = new ListNavigationWidget(left, rowsTop, right - left, listHeight,
                new ListNavigationWidget.Metrics(0, ROW_PITCH, ROW_BOX_H), new NavigationRows());
        screen.registerRouteListNavigation(navigation);
    }

    private final class NavigationRows implements ListNavigationWidget.Rows {
        @Override
        public int count() {
            return rows().size();
        }

        @Override
        public int initialIndex() {
            return initialNavigationIndex();
        }

        @Override
        public Component narration(int index) {
            return WaypointerRouteList.this.narration(index);
        }

        @Override
        public void activate(int index) {
            activateRow(index);
        }

        @Override
        public int scrollOffset() {
            return scroll.offset();
        }

        @Override
        public void reveal(int index) {
            scrollRowIndexIntoView(index);
        }

        @Override
        public boolean hasSecondaryAction() {
            return true;
        }

        @Override
        public void secondaryAction(int index) {
            spaceActivateRow(index);
        }
    }

    private void syncScrollBounds(int panelTop, int bottom) {
        scroll.setBounds(Math.max(0, bottom - rowsTop(panelTop)), contentHeight(rows().size()));
    }

    private static int contentHeight(int rowCount) {
        return rowCount * ROW_PITCH + LIST_BOTTOM_PAD;
    }

    // Selection and reveal -----------------------------------------------------------------------

    void selectGroupById(String id) {
        if (id == null) return;
        WaypointGroup storedGroup = screen.manager.get(id);
        boolean selectable = storedGroup == null || !storedGroup.runtimeOnly();
        if (storedGroup != null && !storedGroup.temp()
                && storedGroup.routeKind() == WaypointGroup.RouteKind.DUNGEON) {
            screen.selectedZoneId = DUNGEON_ROOMS_ZONE_ID;
            screen.selectedDungeonRoomZoneId = storedGroup.zoneId();
        }
        revealContainingFolder(screen.manager, id);
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (!row.roomHeader() && row.group() != null && row.group().id().equals(id)) {
                if (selectable) screen.selectOnlyGroupId(id);
                scrollRowIndexIntoView(i);
                return;
            }
        }
    }

    static void revealContainingFolder(ActiveGroupManager manager, String groupId) {
        if (manager == null || groupId == null) return;
        RouteFolder folder = manager.folderForGroup(groupId);
        if (folder != null && folder.collapsed()) {
            manager.setFolderCollapsed(folder.id(), false);
        }
    }

    /** Shows the dungeon rooms bucket scrolled to a room, clearing the selection (used on open). */
    void focusRoomByZoneId(String roomZoneId) {
        if (roomZoneId == null || roomZoneId.isBlank()) return;
        screen.selectedZoneId = DUNGEON_ROOMS_ZONE_ID;
        screen.selectedDungeonRoomZoneId = roomZoneId;
        screen.clearRouteSelection();
        revealRoom(roomZoneId);
    }

    /** Scrolls a room's row into view without changing the zone or the selection. */
    void revealRoom(String roomZoneId) {
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if ((row.roomHeader() || row.roomRoute()) && roomZoneId.equals(row.roomZoneId())) {
                scrollRowIndexIntoView(i);
                return;
            }
        }
    }

    void scrollRowIndexIntoView(int rowIndex) {
        if (rowIndex < 0) return;
        WaypointerScreen.Layout layout = screen.layoutForRouteList();
        int listHeight = Math.max(0, layout.bottom() - rowsTop(layout.top()));
        int rowCount = rows().size();
        scroll.setBounds(listHeight, contentHeight(rowCount));
        scroll.setOffset(scrollOffsetToRevealRow(scroll.offset(), rowIndex, rowCount, listHeight));
    }

    static int scrollOffsetToRevealRow(int currentOffset, int rowIndex, int rowCount, int listHeight) {
        if (rowIndex < 0 || rowIndex >= rowCount) return currentOffset;
        int rowTop = rowIndex * ROW_PITCH;
        int rowBottom = rowTop + ROW_BOX_H;
        int next = currentOffset;
        if (rowTop < next) {
            next = rowTop;
        } else if (rowBottom > next + listHeight) {
            next = rowBottom - listHeight + GAP;
        }
        return MathUtil.clamp(next, 0, Math.max(0, contentHeight(rowCount) - Math.max(0, listHeight)));
    }

    List<WaypointGroup> visibleGroups() {
        return RouteListRows.visibleGroups(screen.manager, screen.selectedZoneId, screen.searchQuery);
    }

    List<WaypointGroup> selectedVisibleGroups() {
        List<WaypointGroup> selectedGroups = new ArrayList<>();
        if (screen.selectedGroupIds.isEmpty()) return selectedGroups;
        for (Row row : rows()) {
            if (row.group() != null && !row.group().runtimeOnly()
                    && screen.selectedGroupIds.contains(row.group().id())) {
                selectedGroups.add(row.group());
            }
        }
        return selectedGroups;
    }

    void toggleFolderCollapsed(RouteFolder folder) {
        if (folder == null) return;
        screen.manager.toggleFolderCollapsed(folder.id());
        screen.refreshActionButtons();
    }

    // Rendering ----------------------------------------------------------------------------------

    void renderNavigationOverlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (navigation != null && !dragging) {
            navigation.extractRenderState(graphics, mouseX, mouseY, partialTick);
        }
    }

    void renderInfoButton(GuiGraphicsExtractor graphics, int x, int y, boolean hovered) {
        Tooltips.drawInfoButton(graphics, font(), x, y, INFO_BUTTON_SIZE, hovered);
    }

    void renderInfoTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                           int screenWidth, int contentBottom) {
        Tooltips.drawInfo(graphics, font(),
                Component.translatable("waypointer.screen.main.info.title").getString(),
                infoText("label"), infoText("description"),
                null, mouseX, mouseY, screenWidth - PAD_OUTER, contentBottom);
    }

    void render(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2, int mouseX, int mouseY) {
        syncScrollBounds(y1, y2);
        List<Row> rows = dragPreviewRows();
        graphics.fill(x1, y1, x2, y2, Surfaces.translucent(SURFACE_SUBTLE));
        int rowsTop = rowsTop(y1);
        if (rows.isEmpty()) {
            renderEmptyState(graphics, x1, rowsTop, x2, y2);
            return;
        }

        graphics.enableScissor(x1, rowsTop, x2, y2);
        int left = x1 + 2;
        int right = x2 - 2;
        int y = rowsTop - scroll.offset();
        Map<String, Integer> routeIndices = screen.config.showRouteIndicesInGui()
                ? rowCache.routeIndices(screen.selectedZoneId, screen.searchQuery) : Map.of();
        boolean barHot = scroll.isOverBar(mouseX, mouseY, x2, rowsTop, y2 - rowsTop);
        for (int i = 0; i < rows.size(); i++, y += ROW_PITCH) {
            int rowTop = y;
            int rowBottom = y + ROW_BOX_H;
            if (rowBottom < rowsTop || rowTop > y2) continue;

            boolean hovered = !barHot && Rect.containsEdges(left, rowTop, right, rowBottom, mouseX, mouseY);
            Row row = rows.get(i);
            if (row == null) {
                int previewLeft = dropTarget != null && dropTarget.folderId() != null
                        ? RouteListPresentation.routeRowBandLeft(left, true) : left;
                graphics.fill(previewLeft, rowTop, right, rowBottom, Theme.withAlpha(ACCENT, 0x30));
                GuiTokens.drawDragOutline(graphics, previewLeft, rowTop, right, rowBottom, ACCENT, true);
                continue;
            }
            if (hovered && RouteListPresentation.rowControlHit(row.group() != null, row.folder() != null,
                    mouseX, right)) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
            switch (row.kind()) {
                case ROOM_HEADER -> renderRoomHeader(graphics, row, left, rowTop, right, hovered);
                case FOLDER -> renderFolderHeader(graphics, row, left, rowTop, right, mouseX, hovered);
                case EMPTY_FOLDER -> renderEmptyFolderRow(graphics, left, rowTop, right);
                case ROOM_ROUTE -> renderRoomRouteRow(graphics, row, left, rowTop, right, hovered,
                        screen.selectedGroupIds.contains(row.group().id()));
                case ROUTE -> renderGroupRow(graphics, row.group(),
                        routeIndices.getOrDefault(row.group().id(), -1), left, rowTop, right, hovered,
                        screen.selectedGroupIds.contains(row.group().id()), row.indented(), row.folderChild());
            }
        }
        renderDraggedRoute(graphics, left, right, mouseX, mouseY, routeIndices);
        graphics.disableScissor();
        scroll.drawBar(graphics, x2 - 2, rowsTop, y2 - rowsTop, barHot);
    }

    private void renderDraggedRoute(GuiGraphicsExtractor graphics, int left, int right,
                                    int mouseX, int mouseY, Map<String, Integer> routeIndices) {
        if (!dragging) return;
        WaypointGroup group = screen.manager.get(dragGroupId);
        if (group == null) return;
        graphics.requestCursor(CursorTypes.POINTING_HAND);
        int x = (int) (mouseX - dragStartX);
        int y = (int) (mouseY - dragRowOffsetY);
        graphics.fill(left + x, y, right + x, y + ROW_BOX_H, OVERLAY);
        renderGroupRow(graphics, group, routeIndices.getOrDefault(group.id(), -1),
                left + x, y, right + x, false, true, false, false);
        GuiTokens.drawDragOutline(graphics, left + x, y, right + x, y + ROW_BOX_H, ACCENT, false);
    }

    private void renderFolderHeader(GuiGraphicsExtractor graphics, Row row,
                                    int x1, int y1, int x2, int mouseX, boolean hovered) {
        RouteFolder folder = row.folder();
        int rowBottom = y1 + ROW_BOX_H;
        graphics.fill(x1, y1, x2, rowBottom, RouteListPresentation.folderBackgroundTint(folder));
        if (hovered) graphics.fill(x1, y1, x2, rowBottom, HOVER);
        graphics.fill(x1, rowBottom - 1, x2, rowBottom, BORDER);
        boolean closed = folder.collapsed() && !row.searchReveal();
        Icons.draw(graphics, closed ? Icons.Icon.FOLDER : Icons.Icon.FOLDER_OPEN,
                x1 + GAP, y1 + 4, RouteListPresentation.folderIconTint(folder));
        int nameX = x1 + GAP + Icons.SIZE + GAP;
        int editX = RouteListPresentation.folderEditControlX(x2);
        int selectX = RouteListPresentation.folderSelectControlX(x2);
        int maxWidth = Math.max(16, (folder.runtimeOnly() ? selectX : editX) - nameX - GAP);
        graphics.text(font(), TextFit.ellipsize(font(), folder.name(), maxWidth), nameX, y1 + 4, TEXT, false);
        Component subtitle = RouteListPresentation.folderSubtitle(row.folderRouteCount(), row.searchReveal());
        graphics.text(font(), TextFit.ellipsize(font(), subtitle.getString(), maxWidth),
                nameX, y1 + 14, TEXT_DIM, false);
        int chipY = y1 + 5;
        List<String> folderMembers = screen.manager.groupIdsInFolder(folder.id());
        renderCompactChip(graphics,
                Component.translatable("waypointer.screen.main.folder.select").getString(),
                selectX, chipY,
                !folderMembers.isEmpty() && screen.selectedGroupIds.containsAll(folderMembers),
                hovered && RouteListPresentation.isFolderSelectControlHit(mouseX, x2));
        if (!folder.runtimeOnly()) {
            renderCompactChip(graphics,
                    Component.translatable("waypointer.screen.main.folder.edit").getString(),
                    editX, chipY, false,
                    hovered && RouteListPresentation.isFolderEditControlHit(mouseX, x2));
        }
    }

    private void renderEmptyFolderRow(GuiGraphicsExtractor graphics, int x1, int y1, int x2) {
        String text = Component.translatable("waypointer.crystal.folder.empty").getString();
        int textX = RouteListPresentation.routeRowTextX(x1, true, true);
        graphics.text(font(), TextFit.ellipsize(font(), text, Math.max(16, x2 - textX - GAP)),
                textX, y1 + 9, TEXT_MUTED, false);
    }

    private void renderEmptyState(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2) {
        String key;
        Icons.Icon icon;
        if (!RouteListRows.normalizedQuery(screen.searchQuery).isEmpty()) {
            key = "waypointer.screen.main.empty.search";
            icon = Icons.Icon.ROUTE;
        } else if (isTemporaryZone(screen.selectedZoneId)) {
            key = "waypointer.screen.main.empty.temporary";
            icon = Icons.Icon.CLOCK;
        } else if (isDungeonRoomsZone(screen.selectedZoneId)) {
            key = "waypointer.screen.main.empty.dungeons";
            icon = Icons.Icon.SKULL;
        } else {
            key = "waypointer.screen.main.empty.zone";
            icon = Icons.Icon.ROUTE;
        }
        Component title = Component.translatable(key);
        // An empty search needs no hint: the search field is right there.
        Component hint = key.endsWith(".search") ? Component.empty() : Component.translatable(key + "_hint");

        int iconSize = Icons.SIZE * EMPTY_ICON_SCALE;
        int lineH = font().lineHeight;
        int blockH = iconSize + 6 + lineH + 4 + lineH;
        int centerX = (x1 + x2) / 2;
        int top = Math.max(y1 + GAP, y1 + (y2 - y1 - blockH) / 2);
        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX - iconSize / 2f, top);
        graphics.pose().scale(EMPTY_ICON_SCALE, EMPTY_ICON_SCALE);
        Icons.draw(graphics, icon, 0, 0, TEXT_DIM);
        graphics.pose().popMatrix();
        int titleY = top + iconSize + 6;
        drawCentered(graphics, title, centerX, titleY, x1, TEXT);
        drawCentered(graphics, hint, centerX, titleY + lineH + 4, x1, TEXT_DIM);
    }

    private void drawCentered(GuiGraphicsExtractor graphics, Component text, int centerX, int y,
                              int left, int color) {
        int x = Math.max(left + GAP, centerX - font().width(text) / 2);
        graphics.text(font(), text, x, y, color, false);
    }

    private void renderRoomHeader(GuiGraphicsExtractor graphics, Row row,
                                  int x1, int y1, int x2, boolean hovered) {
        RouteListRows.Row.Room room = row.room();
        int rowBottom = y1 + ROW_BOX_H;
        boolean selected = !hasSelectedGroupInRoom(room.zoneId())
                && (room.zoneId().equals(screen.selectedDungeonRoomZoneId)
                || screen.selectedDungeonRoomZoneId == null && room.current());
        int accent = RouteListPresentation.roomHeaderAccent(room.current());
        int background = RouteListPresentation.roomHeaderBackground(selected, hovered, room.current());
        if (background != 0) graphics.fill(x1, y1, x2, rowBottom, background);
        if (selected || room.current()) graphics.fill(x1, y1, x1 + 2, rowBottom, accent);

        int labelX = x1 + GAP + 2;
        boolean hasRoutes = room.routeCount() > 0 || room.secretCount() > 0;
        int textColor = room.current() ? accent : hasRoutes ? TEXT : TEXT_DIM;
        int labelMaxWidth = Math.max(24, x2 - GAP - labelX);
        graphics.text(font(), TextFit.ellipsize(font(), roomLabel(room.zoneId()), labelMaxWidth),
                labelX, y1 + 4, textColor, false);
        String subtitle = RouteListPresentation.roomHeaderSubtitle(
                room.routeCount(), room.secretCount(), room.current());
        graphics.text(font(), TextFit.ellipsize(font(), subtitle, labelMaxWidth),
                labelX, y1 + 14, TEXT_MUTED, false);
    }

    private void renderRoomRouteRow(GuiGraphicsExtractor graphics, Row row,
                                    int x1, int y1, int x2, boolean hovered, boolean selected) {
        WaypointGroup group = row.group();
        RouteListRows.Row.Room room = row.room();
        int rowBottom = y1 + ROW_BOX_H;
        int accent = RouteListPresentation.roomHeaderAccent(room.current());
        int background = selected ? SELECTED
                : RouteListPresentation.roomHeaderBackground(false, hovered, room.current());
        if (background != 0) graphics.fill(x1, y1, x2, rowBottom, background);
        if (selected || room.current()) graphics.fill(x1, y1, x1 + 2, rowBottom, accent);

        int chipX = RouteListPresentation.routeToggleChipX(x2);
        int textX = RouteListPresentation.routeRowTextX(x1, false, false);
        RouteIcons.draw(graphics, RouteIcon.display(group.icon(), group.zoneId()), textX, y1 + 4, ROUTE_ICON_SIZE);
        textX += ROUTE_ICON_SIZE + GAP_TIGHT + 2;
        int textMaxWidth = Math.max(MIN_TEXT_W, chipX - GAP - textX);
        int titleColor = !group.enabled() ? TEXT_MUTED : room.current() ? accent : TEXT;
        String title = roomLabel(room.zoneId());
        if (screen.publishDraft != null && screen.publishDraft.contains(group)) {
            title = Component.translatable("waypointer.screen.main.route.in_draft", title).getString();
            titleColor = ACCENT;
        }
        graphics.text(font(), TextFit.ellipsize(font(), title, textMaxWidth), textX, y1 + 4, titleColor, false);
        String subtitle = withRouteId(group, RouteListPresentation.roomRouteSubtitle(
                group.name(), room.secretCount(), room.current()));
        graphics.text(font(), TextFit.ellipsize(font(), subtitle, textMaxWidth),
                textX, y1 + 14, TEXT_DIM, false);
        renderRouteToggleChip(graphics, group.enabled(), x2, y1);
    }

    private void renderGroupRow(GuiGraphicsExtractor graphics, WaypointGroup group, int index,
                                int x1, int y1, int x2, boolean hovered, boolean selected,
                                boolean indented, boolean folderChild) {
        int rowBottom = y1 + ROW_BOX_H;
        int background = selected ? SELECTED : hovered ? HOVER : 0;
        int bandX = RouteListPresentation.routeRowBandLeft(x1, folderChild);
        if (background != 0) graphics.fill(bandX, y1, x2, rowBottom, background);
        int accent = group.temp() ? WaypointerScreen.TEMPORARY_ACCENT
                : group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                ? WaypointerScreen.DUNGEON_ROOM_ACCENT
                : ACCENT;
        if (selected) graphics.fill(bandX, y1, bandX + 2, rowBottom, accent);

        int chipX = RouteListPresentation.routeToggleChipX(x2);
        int textX = RouteListPresentation.routeRowTextX(x1, indented, folderChild);
        if (!group.temp()) {
            RouteIcons.draw(graphics, RouteIcon.display(group.icon(), group.zoneId()), textX, y1 + 4, ROUTE_ICON_SIZE);
            textX += ROUTE_ICON_SIZE + GAP_TIGHT + 2;
        }
        int textMaxWidth = Math.max(MIN_TEXT_W, chipX - GAP - textX);
        int textColor = group.enabled() ? TEXT : TEXT_MUTED;
        String name = RouteListPresentation.routeRowName(group, index, screen.config.showRouteIndicesInGui());
        if (screen.publishDraft != null && screen.publishDraft.contains(group)) {
            name = Component.translatable("waypointer.screen.main.route.in_draft", name).getString();
            textColor = ACCENT;
        }
        graphics.text(font(), TextFit.ellipsize(font(), name, textMaxWidth), textX, y1 + 4, textColor, false);
        graphics.text(font(), TextFit.ellipsize(font(), routeRowSubtitle(group), textMaxWidth),
                textX, y1 + 14, TEXT_DIM, false);
        renderRouteToggleChip(graphics, group.enabled(), x2, y1);

        String zoneId = group.zoneId();
        if (!group.temp() && !zoneId.equals(screen.selectedZoneId) && !isDungeonRoomsZone(screen.selectedZoneId)) {
            String hint = Component.translatable("waypointer.screen.main.route.other_zone",
                    displayZoneLabel(zoneId)).getString();
            String clippedHint = TextFit.ellipsize(font(), hint, Math.max(0, chipX - GAP - textX));
            graphics.text(font(), clippedHint, chipX - GAP - font().width(clippedHint), y1 + 10, TEXT_MUTED, false);
        }
    }

    private void renderRouteToggleChip(GuiGraphicsExtractor graphics, boolean enabled, int rowRight, int rowY) {
        renderCompactChip(graphics, RouteListPresentation.routeToggleLabel(enabled),
                RouteListPresentation.routeToggleChipX(rowRight), rowY + 5, enabled, false);
    }

    private void renderCompactChip(GuiGraphicsExtractor graphics, String label,
                                   int chipX, int chipY, boolean selected, boolean hovered) {
        int chipRight = chipX + ROUTE_TOGGLE_CHIP_W;
        int chipBottom = chipY + ROUTE_TOGGLE_CHIP_H;
        graphics.fill(chipX, chipY, chipRight, chipBottom, selected ? ACCENT : hovered ? BORDER_STRONG : BORDER);
        graphics.fill(chipX + 1, chipY + 1, chipRight - 1, chipBottom - 1, CHIP_FILL);
        String clipped = font().plainSubstrByWidth(label, ROUTE_TOGGLE_CHIP_W - 6);
        graphics.text(font(), clipped, chipX + (ROUTE_TOGGLE_CHIP_W - font().width(clipped)) / 2,
                chipY + 3, selected ? TEXT : hovered ? ACCENT : TEXT_DIM, false);
    }

    // Input --------------------------------------------------------------------------------------

    boolean mouseClicked(MouseButtonEvent event, boolean doubleClick, int left, int top, int right, int bottom) {
        boolean leftClick = event.button() == MOUSE_BUTTON_LEFT;
        boolean rightClick = event.button() == MOUSE_BUTTON_RIGHT;
        boolean shiftDown = event.hasShiftDown();
        boolean controlDown = event.hasControlDown();
        boolean shiftRightClick = rightClick && shiftDown;
        boolean plainRightClick = rightClick && !shiftDown;
        if (!leftClick && !rightClick) return false;
        if (leftClick) clearDrag();

        double mouseX = event.x();
        double mouseY = event.y();
        if (!Rect.containsEdges(left, top, right, bottom, mouseX, mouseY)) return false;

        syncScrollBounds(top, bottom);
        int rowsTop = rowsTop(top);
        if (mouseY < rowsTop) return false;
        if (leftClick && scroll.isOverBar(mouseX, mouseY, right, rowsTop, bottom - rowsTop)) {
            return scroll.beginDrag(mouseY, rowsTop, bottom - rowsTop);
        }
        List<Row> rows = rows();
        if (rows.isEmpty()) return false;

        int index = (int) ((mouseY - rowsTop + scroll.offset()) / ROW_PITCH);
        if (index < 0 || index >= rows.size()) return false;
        int rowTop = rowsTop - scroll.offset() + index * ROW_PITCH;
        if (mouseY >= rowTop + ROW_BOX_H) return false;

        Row row = rows.get(index);
        if (navigation != null) navigation.setCursor(index);
        int rowRight = right - 2;
        if (row.emptyFolder()) return true;
        if (row.roomHeader()) {
            String selectedBefore = describe(screen.selectedGroupId);
            screen.selectedDungeonRoomZoneId = row.roomZoneId();
            screen.clearRouteSelection();
            screen.refreshActionButtons();
            DebugEventLog.record(DEBUG_SOURCE, "room-header", row.roomZoneId(), index, selectedBefore,
                    describe(null), doubleClick, shiftDown, controlDown, "room-header", "select-room");
            return true;
        }

        if (row.folder() != null) {
            if (plainRightClick) {
                screen.openFolderRowMenu(row.folder(), mouseX, mouseY);
                return true;
            }
            switch (RouteListPresentation.folderHeaderAction(mouseX, rowRight, doubleClick)) {
                case SELECT -> screen.selectFolderRoutes(row.folder());
                case EDIT -> {
                    if (!row.folder().runtimeOnly()) screen.openFolderEditor(row.folder(), List.of());
                }
                case TOGGLE -> toggleFolderCollapsed(row.folder());
                case NONE -> {
                }
            }
            return true;
        }

        WaypointGroup group = row.group();
        if (group == null) return false;
        boolean overToggle = RouteListPresentation.rowControlHit(true, false, mouseX, rowRight);
        if (plainRightClick) {
            if (!group.runtimeOnly() && !screen.selectedGroupIds.contains(group.id())) {
                screen.selectOnlyGroupId(group.id());
                screen.refreshActionButtons();
            }
            if (row.roomZoneId() != null) screen.selectedDungeonRoomZoneId = row.roomZoneId();
            screen.openRouteRowMenu(group, mouseX, mouseY);
            return true;
        }
        if (shiftRightClick) {
            if (!group.runtimeOnly()) screen.startZoneMove(group);
            return true;
        }
        if (group.runtimeOnly()) {
            if (overToggle) {
                screen.toggleRouteEnabled(group);
            } else {
                screen.openGroupEditor(group);
            }
            return true;
        }
        if (row.roomZoneId() != null) screen.selectedDungeonRoomZoneId = row.roomZoneId();
        String selectedBefore = describe(screen.selectedGroupId);
        boolean wasAlreadyPrimarySelected = group.id().equals(screen.selectedGroupId)
                && screen.selectedGroupIds.contains(group.id());
        screen.applyRouteRowSelection(group, visibleGroupIds(rows), shiftDown, controlDown);
        String selectedAfter = describe(screen.selectedGroupId);

        if (overToggle) {
            screen.toggleRouteEnabled(group);
            DebugEventLog.record(DEBUG_SOURCE, "route", group.id(), index, selectedBefore, selectedAfter,
                    doubleClick, shiftDown, controlDown, "toggle-chip",
                    group.enabled() ? "show-route" : "hide-route");
            return true;
        }
        screen.refreshActionButtons();

        boolean openEditor = RouteListPresentation.shouldOpenEditor(
                doubleClick, wasAlreadyPrimarySelected, shiftDown, controlDown);
        if (openEditor && screen.publishDraft != null) {
            DebugEventLog.record(DEBUG_SOURCE, "route", group.id(), index, selectedBefore, selectedAfter,
                    true, false, false, "route-row", "toggle-publish-draft");
            screen.togglePublishDraft(group);
        } else if (openEditor) {
            DebugEventLog.record(DEBUG_SOURCE, "route", group.id(), index, selectedBefore, selectedAfter,
                    true, false, false, "route-row", "open-editor");
            screen.openGroupEditor(group);
        } else {
            if (leftClick && RouteListPresentation.canStartRouteDrag(
                    group, screen.searchQuery, shiftDown, controlDown)) {
                beginDragCandidate(group.id(), mouseX, mouseY);
                dragRowOffsetY = mouseY - rowTop;
            }
            DebugEventLog.record(DEBUG_SOURCE, "route", group.id(), index, selectedBefore, selectedAfter,
                    doubleClick, shiftDown, controlDown, "route-row", doubleClick
                            ? "double-click ignored: route was not already primary selected"
                            : "select");
        }
        return true;
    }

    private static String describe(String groupId) {
        return groupId == null ? "(none)" : groupId;
    }

    boolean mouseDragged(MouseButtonEvent event, int left, int top, int right, int bottom) {
        if (scroll.isDragging()) {
            int rowsTop = rowsTop(top);
            return scroll.drag(event.y(), rowsTop, bottom - rowsTop);
        }
        if (dragGroupId == null || event.button() != MOUSE_BUTTON_LEFT) return false;
        if (!RouteListRows.normalizedQuery(screen.searchQuery).isEmpty()) {
            clearDrag();
            return false;
        }
        double dx = event.x() - dragStartX;
        double dy = event.y() - dragStartY;
        if (!dragging && !Pointer.isDrag(dx, dy)) return false;
        dragging = true;
        dragMouseX = event.x();
        dragMouseY = event.y();
        dropTarget = dropTargetAt(event.x(), event.y(), left, top, right, bottom);
        return true;
    }

    boolean mouseReleased(MouseButtonEvent event) {
        if (scroll.isDragging()) {
            scroll.endDrag();
            return true;
        }
        if (dragGroupId == null || event.button() != MOUSE_BUTTON_LEFT) return false;
        if (dragging && (event.x() != dragMouseX || event.y() != dragMouseY)) {
            WaypointerScreen.Layout layout = screen.layoutForRouteList();
            dropTarget = dropTargetAt(event.x(), event.y(), layout.mainLeft(), layout.top(),
                    layout.mainRight(), layout.bottom());
        }
        boolean consumed = dragging;
        String movedGroupId = dragGroupId;
        DropTarget target = dropTarget;
        clearDrag();
        if (consumed && target != null && screen.manager.moveGroupToContainer(
                movedGroupId, target.folderId(), target.beforeGroupId())) {
            screen.selectOnlyGroupId(movedGroupId);
            screen.refreshActionButtons();
        }
        return consumed;
    }

    void scroll(double wheelDelta, int panelTop, int bottom) {
        syncScrollBounds(panelTop, bottom);
        scroll.scroll(wheelDelta, ROW_PITCH);
        if (dragging) {
            WaypointerScreen.Layout layout = screen.layoutForRouteList();
            dropTarget = dropTargetAt(dragMouseX, dragMouseY, layout.mainLeft(), panelTop, layout.mainRight(), bottom);
        }
    }

    private void beginDragCandidate(String groupId, double x, double y) {
        dragGroupId = groupId;
        dragStartX = x;
        dragStartY = y;
        dragging = false;
        dropTarget = null;
    }

    private void clearDrag() {
        dragGroupId = null;
        dragging = false;
        dropTarget = null;
    }

    private DropTarget dropTargetAt(double mouseX, double mouseY, int left, int top, int right, int bottom) {
        if (!Rect.containsEdges(left, top, right, bottom, mouseX, mouseY)) return null;
        List<Row> rows = dragPreviewRows();
        int rowsTop = rowsTop(top);
        if (mouseY < rowsTop) return null;
        int index = (int) ((mouseY - rowsTop + scroll.offset()) / ROW_PITCH);
        if (index < 0) return null;
        if (index >= rows.size()) {
            if (!screen.manager.canMoveGroupToContainer(dragGroupId, null, null)) return null;
            return new DropTarget(null, null);
        }
        int rowTop = rowsTop - scroll.offset() + index * ROW_PITCH;
        if (mouseY >= rowTop + ROW_BOX_H) return null;

        Row row = rows.get(index);
        if (row == null) return dropTarget;
        String folderId;
        String beforeGroupId;
        if (row.folder() != null) {
            folderId = row.folder().id();
            beforeGroupId = null;
        } else if (row.group() != null && !row.group().temp() && !row.group().runtimeOnly()) {
            folderId = row.group().routeKind() == WaypointGroup.RouteKind.REGULAR
                    ? screen.manager.folderIdForGroup(row.group().id()) : null;
            beforeGroupId = mouseY < rowTop + ROW_BOX_H / 2.0
                    ? row.group().id()
                    : nextGroupIdInContainer(rows, index, row.group(), folderId);
        } else {
            return null;
        }
        if (!screen.manager.canMoveGroupToContainer(dragGroupId, folderId, beforeGroupId)) return null;
        return new DropTarget(folderId, beforeGroupId);
    }

    private String nextGroupIdInContainer(List<Row> rows, int index, WaypointGroup target, String folderId) {
        for (int next = index + 1; next < rows.size(); next++) {
            Row candidateRow = rows.get(next);
            if (candidateRow == null) continue;
            WaypointGroup candidate = candidateRow.group();
            if (candidate == null || candidate.id().equals(dragGroupId)
                    || candidate.temp() || candidate.runtimeOnly()) continue;
            if (candidate.routeKind() != target.routeKind()
                    || !candidate.zoneId().equals(target.zoneId())) continue;
            if (candidate.routeKind() == WaypointGroup.RouteKind.REGULAR
                    && !Objects.equals(folderId, screen.manager.folderIdForGroup(candidate.id()))) continue;
            return candidate.id();
        }
        return null;
    }

    private List<Row> dragPreviewRows() {
        return previewRows(rows(), screen.manager, dragGroupId, dragging ? dropTarget : null);
    }

    /** The rows with the dragged route lifted out and a {@code null} placeholder where it would land. */
    static List<Row> previewRows(List<Row> rows, ActiveGroupManager manager,
                                 String dragGroupId, DropTarget dropTarget) {
        if (dropTarget == null) return rows;
        List<Row> preview = new ArrayList<>(rows);
        WaypointGroup source = manager.get(dragGroupId);
        if (source == null) return preview;
        int sourceIndex = 0;
        for (int i = 0; i < preview.size(); i++) {
            if (preview.get(i).group() == source) {
                sourceIndex = i;
                preview.remove(i);
                break;
            }
        }
        int insertion = -1;
        for (int i = 0; i < preview.size(); i++) {
            Row row = preview.get(i);
            if (dropTarget.beforeGroupId() != null) {
                if (row.group() != null && row.group().id().equals(dropTarget.beforeGroupId())) {
                    insertion = i;
                    break;
                }
            } else if (dropTarget.folderId() != null && row.folder() != null
                    && row.folder().id().equals(dropTarget.folderId())) {
                insertion = i + 1;
            } else if (row.group() != null && !row.group().temp() && !row.group().runtimeOnly()
                    && row.group().routeKind() == source.routeKind()
                    && row.group().zoneId().equals(source.zoneId())
                    && Objects.equals(dropTarget.folderId(), manager.folderIdForGroup(row.group().id()))) {
                insertion = i + 1;
            }
        }
        if (insertion < 0) {
            insertion = source.routeKind() == WaypointGroup.RouteKind.REGULAR && dropTarget.folderId() == null
                    ? preview.size()
                    : Math.min(sourceIndex, preview.size());
        }
        preview.add(insertion, null);
        return preview;
    }

    static int rowsTop(int panelTop) {
        return panelTop + 4 + BTN_H + GAP;
    }

    private int initialNavigationIndex() {
        List<Row> rows = rows();
        int roomIndex = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.group() != null && row.group().id().equals(screen.selectedGroupId)) return i;
            if ((row.roomHeader() || row.roomRoute())
                    && row.roomZoneId().equals(screen.selectedDungeonRoomZoneId)) {
                roomIndex = i;
            }
        }
        return roomIndex;
    }

    private Component narration(int index) {
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return Component.empty();
        Row row = rows.get(index);
        return switch (row.kind()) {
            case ROOM_ROUTE -> Component.literal(roomLabel(row.roomZoneId()) + ". "
                    + RouteListPresentation.roomRouteSubtitle(row.group().name(), row.room().secretCount(),
                    row.currentRoom()));
            case ROOM_HEADER -> Component.literal(roomLabel(row.roomZoneId()) + ". "
                    + RouteListPresentation.roomHeaderSubtitle(row.room().routeCount(), row.room().secretCount(),
                    row.currentRoom()));
            case FOLDER -> Component.literal(row.folder().name() + ". ").append(
                    RouteListPresentation.folderSubtitle(row.folderRouteCount(), row.searchReveal()));
            case EMPTY_FOLDER -> Component.translatable("waypointer.crystal.folder.empty");
            case ROUTE -> Component.literal(RouteListPresentation.routeRowName(row.group(), -1, false) + ". "
                    + routeRowSubtitle(row.group()) + ". "
                    + RouteListPresentation.routeToggleLabel(row.group().enabled()));
        };
    }

    private void spaceActivateRow(int index) {
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return;
        Row row = rows.get(index);
        if (row.group() != null) {
            screen.toggleRouteEnabled(row.group());
        } else if (row.folder() != null) {
            toggleFolderCollapsed(row.folder());
        } else if (row.roomHeader()) {
            activateRow(index);
        }
    }

    int rowMenuAnchorY(int index) {
        WaypointerScreen.Layout layout = screen.layoutForRouteList();
        return rowsTop(layout.top()) - scroll.offset() + index * ROW_PITCH + ROW_BOX_H;
    }

    boolean openContextMenuAtCursor() {
        if (navigation == null || !navigation.isFocused()) return false;
        int index = navigation.cursor();
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return false;
        Row row = rows.get(index);
        WaypointerScreen.Layout layout = screen.layoutForRouteList();
        int anchorX = layout.mainLeft() + GAP_SECTION;
        int anchorY = rowMenuAnchorY(index);
        if (row.group() != null) {
            if (!row.group().runtimeOnly() && !screen.selectedGroupIds.contains(row.group().id())) {
                screen.selectOnlyGroupId(row.group().id());
                screen.refreshActionButtons();
            }
            screen.openRouteRowMenu(row.group(), anchorX, anchorY);
            return true;
        }
        if (row.folder() != null) {
            screen.openFolderRowMenu(row.folder(), anchorX, anchorY);
            return true;
        }
        return false;
    }

    private void activateRow(int index) {
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return;
        Row row = rows.get(index);
        if (row.roomHeader()) {
            screen.selectedDungeonRoomZoneId = row.roomZoneId();
            screen.clearRouteSelection();
            screen.refreshActionButtons();
            return;
        }
        if (row.folder() != null) {
            toggleFolderCollapsed(row.folder());
            return;
        }
        WaypointGroup group = row.group();
        if (group == null) return;
        if (group.runtimeOnly()) {
            screen.openGroupEditor(group);
            return;
        }
        if (row.roomZoneId() != null) screen.selectedDungeonRoomZoneId = row.roomZoneId();
        boolean alreadySelected = group.id().equals(screen.selectedGroupId)
                && screen.selectedGroupIds.contains(group.id());
        if (alreadySelected) {
            screen.openGroupEditor(group);
            return;
        }
        screen.selectOnlyGroupId(group.id());
        screen.refreshActionButtons();
    }

    private boolean hasSelectedGroupInRoom(String roomZoneId) {
        if (roomZoneId == null || screen.selectedGroupIds.isEmpty()) return false;
        for (String selectedId : screen.selectedGroupIds) {
            WaypointGroup group = screen.manager.get(selectedId);
            if (group != null && roomZoneId.equals(group.zoneId())) return true;
        }
        return false;
    }

    private static String roomLabel(String roomZoneId) {
        DungeonRoomCatalogEntry room = DungeonRoomData.entry(roomZoneId);
        return room != null ? room.displayName() : displayZoneLabel(roomZoneId);
    }

    private String routeRowSubtitle(WaypointGroup group) {
        if (group.isEmpty() && !group.temp()) {
            return withRouteId(group,
                    Component.translatable("waypointer.screen.main.route.subtitle.empty").getString());
        }
        List<String> parts = new ArrayList<>();
        int secrets = group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                ? RouteListPresentation.secretWaypointCount(group) : 0;
        parts.add(secrets > 0
                ? RouteListPresentation.roomRouteSubtitle("", secrets, false)
                : RouteListPresentation.waypointCount(group.size()).getString());
        if (group.temp()) {
            parts.add(displayZoneLabel(group.zoneId()));
            return RouteListPresentation.joinParts(parts);
        }
        String progress = RouteListPresentation.progressText(group);
        if (!progress.isEmpty()) parts.add(progress);
        return withRouteId(group, RouteListPresentation.joinParts(parts));
    }

    private String withRouteId(WaypointGroup group, String subtitle) {
        String id = screen.config.showRouteIdsInMenus()
                ? RouteIds.routeId(DungeonRoomRouteLibrary.durableEditTarget(screen.manager, group)) : null;
        if (id == null) return subtitle;
        return subtitle == null || subtitle.isEmpty() ? id : RouteListPresentation.joinParts(List.of(id, subtitle));
    }

    private static String[] infoText(String part) {
        String[] out = new String[INFO_IDS.length];
        for (int i = 0; i < INFO_IDS.length; i++) {
            out[i] = Component.translatable("waypointer.screen.main.info." + INFO_IDS[i] + "." + part).getString();
        }
        return out;
    }

    private Font font() {
        return screen.routeListFont();
    }

    private static List<String> visibleGroupIds(List<Row> rows) {
        List<String> ids = new ArrayList<>();
        for (Row row : rows) {
            if (row != null && row.selectableRoute()) ids.add(row.group().id());
        }
        return ids;
    }
}
