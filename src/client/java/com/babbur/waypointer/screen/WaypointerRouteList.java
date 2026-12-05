package com.babbur.waypointer.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.babbur.waypointer.core.RouteIcon;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteProgress;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.debug.DebugEventLog;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.data.DungeonRoomCatalogEntry;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import com.babbur.waypointer.dungeon.DungeonRoomRouteProjection;
import com.babbur.waypointer.util.MathUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.babbur.waypointer.screen.GuiTokens.*;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.*;

final class WaypointerRouteList {

    static final int ROW_PITCH = ROW_H + 4;

    private static final int ROUTE_TOGGLE_CHIP_W = 54;
    private static final int ROUTE_TOGGLE_CHIP_H = 14;
    private static final int FOLDER_ICON_SIZE = Icons.SIZE;
    private static final int MOUSE_BUTTON_LEFT = InputConstants.MOUSE_BUTTON_LEFT;
    private static final int MOUSE_BUTTON_RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    private static final double DRAG_THRESHOLD_SQUARED = 16.0;
    static final int INFO_BUTTON_SIZE = 11;
    private static final String[] INFO_IDS = {
            "right_click", "double_click", "space", "toggle_chip", "multi_select", "select_all", "delete",
    };

    private final WaypointerScreen screen;
    private ListNavigationWidget navigation;
    private String dragGroupId;
    private double dragStartX;
    private double dragStartY;
    private double dragRowOffsetY;
    private double dragMouseX;
    private double dragMouseY;
    private boolean dragging;
    private DropTarget dropTarget;
    private double scrollRemainder;

    WaypointerRouteList(WaypointerScreen screen) {
        this.screen = screen;
    }

    void resetNavigation() {
        navigation = null;
        clearDrag();
    }

    void buildNavigation(int left, int panelTop, int right, int bottom) {
        int rowsTop = rowsTop(panelTop);
        int listHeight = bottom - rowsTop;
        if (listHeight <= 0 || rows().isEmpty()) return;
        navigation = new ListNavigationWidget(
                left, rowsTop, contentRight(left, right) - left,
                listHeight, 0, ROW_PITCH, ROW_H + 2,
                () -> rows().size(), this::initialNavigationIndex,
                this::narration, this::activateRow,
                () -> screen.scrollOffset, this::scrollRowIndexIntoView,
                this::spaceActivateRow);
        screen.registerRouteListNavigation(navigation);
    }

    void renderNavigationOverlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                 float partialTick) {
        if (navigation != null && !dragging) {
            navigation.extractOverlay(graphics, mouseX, mouseY, partialTick);
        }
    }

    void renderInfoButton(GuiGraphicsExtractor graphics, int x, int y, boolean hovered) {
        GuiTokens.drawInfoButton(graphics, font(), x, y, INFO_BUTTON_SIZE, hovered);
    }

    void renderInfoTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                           int screenWidth, int contentBottom) {
        GuiTokens.drawInfoTooltip(graphics, font(),
                Component.translatable("waypointer.screen.main.info.title").getString(),
                infoText("label"), infoText("description"),
                null, mouseX, mouseY, screenWidth - PAD_OUTER, contentBottom);
    }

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
            if (!row.roomHeader && row.group != null && row.group.id().equals(id)) {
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

    void focusRoomByZoneId(String roomZoneId) {
        if (roomZoneId == null || roomZoneId.isBlank()) return;
        screen.selectedZoneId = DUNGEON_ROOMS_ZONE_ID;
        screen.selectedDungeonRoomZoneId = roomZoneId;
        screen.clearRouteSelection();
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if ((row.roomHeader || row.roomRoute) && roomZoneId.equals(row.roomZoneId)) {
                scrollRowIndexIntoView(i);
                return;
            }
        }
    }

    void scrollRowIndexIntoView(int rowIndex) {
        if (rowIndex < 0) return;
        WaypointerScreen.Layout layout = screen.layoutForRouteList();
        int listHeight = Math.max(0, layout.bottom() - rowsTop(layout.top()));
        screen.scrollOffset = scrollOffsetToRevealRow(
                screen.scrollOffset, rowIndex, rows().size(), listHeight);
    }

    static int scrollOffsetToRevealRow(int currentOffset, int rowIndex,
                                       int rowCount, int listHeight) {
        if (rowIndex < 0 || rowIndex >= rowCount) return currentOffset;
        int rowTop = rowIndex * ROW_PITCH;
        int rowBottom = rowTop + ROW_H + 2;
        int next = currentOffset;
        if (rowTop < next) {
            next = rowTop;
        } else if (rowBottom > next + listHeight) {
            next = rowBottom - listHeight + GAP;
        }
        return MathUtil.clamp(next, 0, maxScroll(rowCount, listHeight));
    }

    List<WaypointGroup> visibleGroups() {
        List<WaypointGroup> out = new ArrayList<>();
        if (isTemporaryZone(screen.selectedZoneId)) {
            out.addAll(temporaryGroups());
        } else if (isDungeonRoomsZone(screen.selectedZoneId)) {
            out.addAll(dungeonRoomGroups());
        } else {
            for (WaypointGroup group : screen.manager.groupsForZone(screen.selectedZoneId)) {
                if (!group.temp()) out.add(group);
            }
        }

        String query = normalizedSearchQuery();
        if (query.isEmpty()) return out;

        List<WaypointGroup> filtered = new ArrayList<>();
        for (WaypointGroup group : out) {
            if (RouteListPresentation.groupMatchesSearch(
                    group, query, displayZoneLabel(group.zoneId()))) {
                filtered.add(group);
            }
        }
        return filtered;
    }

    List<WaypointGroup> selectedVisibleGroups() {
        List<WaypointGroup> selectedGroups = new ArrayList<>();
        if (screen.selectedGroupIds.isEmpty()) return selectedGroups;
        for (Row row : rows()) {
            if (row.group != null && !row.group.runtimeOnly()
                    && screen.selectedGroupIds.contains(row.group.id())) {
                selectedGroups.add(row.group);
            }
        }
        return selectedGroups;
    }

    void toggleFolderCollapsed(RouteFolder folder) {
        if (folder == null) return;
        screen.manager.toggleFolderCollapsed(folder.id());
        screen.refreshActionButtons();
    }

    List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        if (isStructureBrowseZone(screen.selectedZoneId)) {
            for (WaypointGroup group : screen.manager.allGroups()) {
                if (screen.selectedZoneId.equals(generatedStructureZoneId(group))
                        && containsSearch(group.name(), normalizedSearchQuery())) {
                    rows.add(Row.group(null, group, false, false));
                }
            }
            return rows;
        }
        if (!isDungeonRoomsZone(screen.selectedZoneId)) {
            if (isTemporaryZone(screen.selectedZoneId)) {
                for (WaypointGroup group : visibleGroups()) {
                    rows.add(Row.group(null, group, false, false));
                }
                return rows;
            }
            RouteFolderListModel.Snapshot snapshot = RouteFolderListModel.build(
                    screen.manager, screen.selectedZoneId, normalizedSearchQuery());
            for (RouteFolderListModel.FolderSection section : snapshot.folders()) {
                rows.add(Row.folder(section.folder(), section.groups().size(),
                        section.searchReveal()));
                if (!section.folder().collapsed() || section.searchReveal()) {
                    if (section.folder().runtimeOnly() && section.groups().isEmpty()) {
                        rows.add(Row.emptyFolderRow());
                    }
                    for (WaypointGroup group : section.groups()) {
                        rows.add(Row.group(null, group, true, true));
                    }
                }
            }
            for (WaypointGroup group : snapshot.unfiled()) {
                rows.add(Row.group(null, group, false, false));
            }
            return rows;
        }

        String query = normalizedSearchQuery();
        boolean searching = !query.isEmpty();
        String currentRoomZoneId = currentDungeonRoomZoneId(screen.manager);
        for (String roomZoneId : dungeonRoomZoneIds(currentRoomZoneId)) {
            List<WaypointGroup> roomGroups = dungeonRoomGroupsForZone(roomZoneId);
            boolean roomMatches = searching && containsSearch(displayZoneLabel(roomZoneId), query);
            List<WaypointGroup> displayGroups = new ArrayList<>();
            for (WaypointGroup group : roomGroups) {
                if (!searching || roomMatches || RouteListPresentation.groupMatchesSearch(
                        group, query, displayZoneLabel(group.zoneId()))) {
                    displayGroups.add(group);
                }
            }
            if (searching && !roomMatches && displayGroups.isEmpty()) continue;
            displayGroups.sort(Comparator.comparing(group -> !group.enabled()));

            boolean currentRoom = roomZoneId.equals(currentRoomZoneId);
            int secretCount = RouteListPresentation.displayedInstalledSecretCount(
                    installedSecretCountForRoom(roomZoneId), roomGroups);
            if (roomGroups.size() == 1 && displayGroups.size() == 1) {
                WaypointGroup only = displayGroups.getFirst();
                rows.add(Row.roomRoute(roomZoneId, only,
                        Math.max(secretCount, RouteListPresentation.secretWaypointCount(only)), currentRoom));
                continue;
            }
            rows.add(Row.room(roomZoneId, roomGroups.size(), secretCount,
                    true, currentRoom, searching));
            for (WaypointGroup group : displayGroups) {
                rows.add(Row.group(roomZoneId, group, true, false));
            }
        }
        return rows;
    }

    void render(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2,
                int mouseX, int mouseY) {
        List<Row> rows = dragPreviewRows();
        graphics.fill(x1, y1, x2, y2, GuiTokens.panel(SURFACE_SUBTLE));
        int rowsTop = rowsTop(y1);
        screen.scrollOffset = MathUtil.clamp(screen.scrollOffset, 0,
                maxScroll(rows.size(), y2 - rowsTop));
        screen.renderMainNotice(graphics, x1, y1, x2);
        if (rows.isEmpty()) {
            renderEmptyState(graphics, x1, rowsTop, x2, y2);
            return;
        }

        graphics.enableScissor(x1, rowsTop, x2, y2);
        int rowRight = contentRight(x1, x2);
        int y = rowsTop - screen.scrollOffset;
        Map<String, Integer> routeIndices = RouteListPresentation.routeCommandIndices(
                screen.config.showRouteIndicesInGui() && screen.selectedZoneId != null
                        ? RouteFolderListModel.orderedRoutes(screen.manager, screen.selectedZoneId)
                        : List.of());
        for (int i = 0; i < rows.size(); i++, y += ROW_PITCH) {
            int rowTop = y;
            int rowBottom = y + ROW_H + 2;
            if (rowBottom < rowsTop || rowTop > y2) continue;

            boolean hovered = mouseX >= x1 + 2 && mouseX <= rowRight - 2
                    && mouseY >= rowTop && mouseY <= rowBottom;
            Row row = rows.get(i);
            if (row == null) {
                int previewLeft = dropTarget.folderId != null
                        ? RouteListPresentation.routeRowBandLeft(x1 + 2, true) : x1 + 2;
                graphics.fill(previewLeft, rowTop, rowRight - 2, rowBottom, 0x304FB3C4);
                drawDragOutline(graphics, previewLeft, rowTop, rowRight - 2, rowBottom,
                        ACCENT, true);
                continue;
            }
            if (hovered && RouteListPresentation.rowControlHit(row.group != null, row.folder != null,
                    mouseX, rowRight - 2)) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
            if (row.roomHeader) {
                renderRoomHeader(graphics, row, x1 + 2, rowTop, rowRight - 2, hovered);
            } else if (row.folder != null) {
                renderFolderHeader(graphics, row, x1 + 2, rowTop, rowRight - 2,
                        mouseX, hovered);
            } else if (row.emptyFolder) {
                renderEmptyFolderRow(graphics, x1 + 2, rowTop, rowRight - 2);
            } else if (row.roomRoute) {
                renderRoomRouteRow(graphics, row, x1 + 2, rowTop, rowRight - 2, hovered,
                        screen.selectedGroupIds.contains(row.group.id()));
            } else if (row.group != null) {
                boolean selected = screen.selectedGroupIds.contains(row.group.id());
                int routeIndex = routeIndices.getOrDefault(row.group.id(), -1);
                renderGroupRow(graphics, row.group, routeIndex,
                        x1 + 2, rowTop, rowRight - 2,
                        hovered, selected, row.indented, row.folderChild);
            }
        }
        renderDraggedRoute(graphics, x1 + 2, rowRight - 2, mouseX, mouseY, routeIndices);
        graphics.disableScissor();
        renderScrollbar(graphics, rowRight - 4, rowsTop, y2, rows.size(), screen.scrollOffset);
    }

    boolean mouseClicked(MouseButtonEvent event, boolean doubleClick,
                         int left, int top, int right, int bottom) {
        boolean leftClick = event.button() == MOUSE_BUTTON_LEFT;
        boolean rightClick = event.button() == MOUSE_BUTTON_RIGHT;
        boolean shiftRightClick = rightClick && WaypointerScreen.routeSelectionShiftDown();
        boolean plainRightClick = rightClick && !shiftRightClick;
        if (!leftClick && !rightClick) return false;
        if (leftClick) clearDrag();

        double mouseX = event.x();
        double mouseY = event.y();
        if (mouseX < left || mouseX > right || mouseY < top || mouseY > bottom) return false;

        List<Row> rows = rows();
        if (rows.isEmpty()) return false;
        int rowsTop = rowsTop(top);
        if (mouseY < rowsTop) return false;

        int index = (int) ((mouseY - rowsTop + screen.scrollOffset) / ROW_PITCH);
        if (index < 0 || index >= rows.size()) return false;
        int rowTop = rowsTop - screen.scrollOffset + index * ROW_PITCH;
        if (mouseY > rowTop + ROW_H + 2) return false;

        Row row = rows.get(index);
        if (navigation != null) navigation.setCursor(index);
        int rowRight = contentRight(left, right) - 2;
        if (row.emptyFolder) return true;
        if (row.roomHeader) {
            String selectedBefore = screen.selectedGroupId == null
                    ? "(none)" : screen.selectedGroupId;
            screen.selectedDungeonRoomZoneId = row.roomZoneId;
            screen.clearRouteSelection();
            screen.scrollOffset = MathUtil.clamp(screen.scrollOffset, 0,
                    maxScroll(rows().size(), bottom - rowsTop));
            screen.refreshActionButtons();
            DebugEventLog.record("WaypointerScreen", "room-header", row.roomZoneId,
                    index, selectedBefore, "(none)", doubleClick,
                    WaypointerScreen.routeSelectionShiftDown(),
                    WaypointerScreen.routeSelectionControlDown(),
                    "room-header", "select-room");
            return true;
        }

        if (row.folder != null) {
            if (plainRightClick) {
                screen.openFolderRowMenu(row.folder, mouseX, mouseY);
                return true;
            }
            switch (RouteListPresentation.folderHeaderAction(
                    mouseX, rowRight, doubleClick)) {
                case SELECT -> screen.selectFolderRoutes(row.folder);
                case EDIT -> {
                    if (!row.folder.runtimeOnly()) screen.openFolderEditor(row.folder, List.of());
                }
                case TOGGLE -> {
                    toggleFolderCollapsed(row.folder);
                    screen.scrollOffset = MathUtil.clamp(screen.scrollOffset, 0,
                            maxScroll(rows().size(), bottom - rowsTop));
                }
                case NONE -> {
                }
            }
            return true;
        }

        WaypointGroup group = row.group;
        if (group == null) return false;
        if (plainRightClick) {
            if (!group.runtimeOnly() && !screen.selectedGroupIds.contains(group.id())) {
                screen.selectOnlyGroupId(group.id());
                screen.refreshActionButtons();
            }
            if (row.roomZoneId != null) screen.selectedDungeonRoomZoneId = row.roomZoneId;
            screen.openRouteRowMenu(group, mouseX, mouseY);
            return true;
        }
        if (shiftRightClick) {
            if (group.runtimeOnly()) return true;
            screen.startZoneMove(group);
            return true;
        }
        if (group.runtimeOnly()) {
            if (mouseX >= RouteListPresentation.routeToggleHitLeft(rowRight) && mouseX <= rowRight) {
                screen.toggleRouteEnabled(group);
            } else {
                screen.openGroupEditor(group);
            }
            return true;
        }
        if (row.roomZoneId != null) screen.selectedDungeonRoomZoneId = row.roomZoneId;
        String selectedBefore = screen.selectedGroupId == null ? "(none)" : screen.selectedGroupId;
        boolean wasAlreadyPrimarySelected = group.id().equals(screen.selectedGroupId)
                && screen.selectedGroupIds.contains(group.id());
        boolean shiftDown = WaypointerScreen.routeSelectionShiftDown();
        boolean controlDown = WaypointerScreen.routeSelectionControlDown();
        screen.applyRouteRowSelection(group, visibleGroupIds(rows));
        screen.refreshActionButtons();
        String selectedAfter = screen.selectedGroupId == null ? "(none)" : screen.selectedGroupId;

        if (mouseX >= RouteListPresentation.routeToggleHitLeft(rowRight) && mouseX <= rowRight) {
            screen.toggleRouteEnabled(group);
            DebugEventLog.record("WaypointerScreen", "route", group.id(), index,
                    selectedBefore, selectedAfter, doubleClick, shiftDown, controlDown,
                    "toggle-chip", group.enabled() ? "show-route" : "hide-route");
            return true;
        }

        boolean openEditor = RouteListPresentation.shouldOpenEditor(
                doubleClick, wasAlreadyPrimarySelected, shiftDown, controlDown);
        if (openEditor && screen.publishDraft != null) {
            DebugEventLog.record("WaypointerScreen", "route", group.id(), index,
                    selectedBefore, selectedAfter, true, false, false,
                    "route-row", "toggle-publish-draft");
            screen.togglePublishDraft(group);
        } else if (openEditor) {
            DebugEventLog.record("WaypointerScreen", "route", group.id(), index,
                    selectedBefore, selectedAfter, true, false, false,
                    "route-row", "open-editor");
            screen.openGroupEditor(group);
        } else {
            if (leftClick && RouteListPresentation.canStartRouteDrag(
                    group, normalizedSearchQuery(), shiftDown, controlDown)) {
                beginDragCandidate(group.id(), mouseX, mouseY);
                dragRowOffsetY = mouseY - rowTop;
            }
            DebugEventLog.record("WaypointerScreen", "route", group.id(), index,
                    selectedBefore, selectedAfter, doubleClick, shiftDown, controlDown,
                    "route-row", doubleClick
                            ? "double-click ignored: route was not already primary selected"
                            : "select");
        }
        return true;
    }

    boolean mouseDragged(
            MouseButtonEvent event, int left, int top, int right, int bottom) {
        if (dragGroupId == null || event.button() != MOUSE_BUTTON_LEFT) return false;
        if (!normalizedSearchQuery().isEmpty()) {
            clearDrag();
            return false;
        }
        double dx = event.x() - dragStartX;
        double dy = event.y() - dragStartY;
        if (!dragging && dx * dx + dy * dy < DRAG_THRESHOLD_SQUARED) return false;
        dragging = true;
        dragMouseX = event.x();
        dragMouseY = event.y();
        dropTarget = dropTargetAt(event.x(), event.y(), left, top, right, bottom);
        return true;
    }

    boolean mouseReleased(MouseButtonEvent event) {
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
                movedGroupId, target.folderId, target.beforeGroupId)) {
            screen.selectOnlyGroupId(movedGroupId);
            screen.refreshActionButtons();
        }
        return consumed;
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

    private DropTarget dropTargetAt(
            double mouseX, double mouseY,
            int left, int top, int right, int bottom) {
        if (mouseX < left || mouseX > right || mouseY < top || mouseY > bottom) return null;
        List<Row> rows = dragPreviewRows();
        int rowsTop = rowsTop(top);
        if (mouseY < rowsTop) return null;
        int index = (int) ((mouseY - rowsTop + screen.scrollOffset) / ROW_PITCH);
        if (index < 0) return null;
        if (index >= rows.size()) {
            if (!screen.manager.canMoveGroupToContainer(dragGroupId, null, null)) return null;
            return new DropTarget(null, null);
        }
        int rowTop = rowsTop - screen.scrollOffset + index * ROW_PITCH;
        int rowBottom = rowTop + ROW_H + 2;
        if (mouseY > rowBottom) return null;

        Row row = rows.get(index);
        if (row == null) return dropTarget;
        String folderId;
        String beforeGroupId;
        if (row.folder != null) {
            folderId = row.folder.id();
            beforeGroupId = null;
        } else if (row.group != null && !row.group.temp() && !row.group.runtimeOnly()) {
            folderId = row.group.routeKind() == WaypointGroup.RouteKind.REGULAR
                    ? screen.manager.folderIdForGroup(row.group.id()) : null;
            if (mouseY < rowTop + (ROW_H + 2) / 2.0) {
                beforeGroupId = row.group.id();
            } else {
                beforeGroupId = nextGroupIdInContainer(rows, index, row.group, folderId);
            }
        } else {
            return null;
        }
        if (!screen.manager.canMoveGroupToContainer(
                dragGroupId, folderId, beforeGroupId)) return null;
        return new DropTarget(folderId, beforeGroupId);
    }

    private String nextGroupIdInContainer(
            List<Row> rows, int index, WaypointGroup target, String folderId) {
        for (int next = index + 1; next < rows.size(); next++) {
            Row candidateRow = rows.get(next);
            if (candidateRow == null) continue;
            WaypointGroup candidate = candidateRow.group;
            if (candidate == null || candidate.id().equals(dragGroupId)
                    || candidate.temp() || candidate.runtimeOnly()) continue;
            if (candidate.routeKind() != target.routeKind()
                    || !candidate.zoneId().equals(target.zoneId())) continue;
            if (candidate.routeKind() == WaypointGroup.RouteKind.REGULAR
                    && !Objects.equals(
                    folderId, screen.manager.folderIdForGroup(candidate.id()))) continue;
            return candidate.id();
        }
        return null;
    }

    private List<Row> dragPreviewRows() {
        return previewRows(rows(), screen.manager, dragGroupId, dragging ? dropTarget : null);
    }

    static List<Row> previewRows(List<Row> rows, ActiveGroupManager manager,
                                 String dragGroupId, DropTarget dropTarget) {
        List<Row> preview = new ArrayList<>(rows);
        if (dropTarget == null) return preview;
        WaypointGroup source = manager.get(dragGroupId);
        if (source == null) return preview;
        int sourceIndex = 0;
        for (int i = 0; i < preview.size(); i++) {
            if (preview.get(i).group == source) {
                sourceIndex = i;
                preview.remove(i);
                break;
            }
        }
        int insertion = -1;
        for (int i = 0; i < preview.size(); i++) {
            Row row = preview.get(i);
            if (dropTarget.beforeGroupId != null) {
                if (row.group != null && row.group.id().equals(dropTarget.beforeGroupId)) {
                    insertion = i;
                    break;
                }
            } else if (dropTarget.folderId != null && row.folder != null
                    && row.folder.id().equals(dropTarget.folderId)) {
                insertion = i + 1;
            } else if (row.group != null && !row.group.temp() && !row.group.runtimeOnly()
                    && row.group.routeKind() == source.routeKind()
                    && row.group.zoneId().equals(source.zoneId())
                    && Objects.equals(dropTarget.folderId,
                    manager.folderIdForGroup(row.group.id()))) {
                insertion = i + 1;
            }
        }

        if (insertion < 0) {
            insertion = source.routeKind() == WaypointGroup.RouteKind.REGULAR
                    && dropTarget.folderId == null ? preview.size()
                    : Math.min(sourceIndex, preview.size());
        }
        preview.add(insertion, null);
        return preview;
    }

    private void renderDraggedRoute(GuiGraphicsExtractor graphics, int left, int right,
                                    int mouseX, int mouseY, Map<String, Integer> routeIndices) {
        if (!dragging) return;
        WaypointGroup group = screen.manager.get(dragGroupId);
        if (group == null) return;
        graphics.requestCursor(CursorTypes.POINTING_HAND);
        int x = (int) (mouseX - dragStartX);
        int y = (int) (mouseY - dragRowOffsetY);
        graphics.fill(left + x, y, right + x, y + ROW_H + 2, OVERLAY);
        renderGroupRow(graphics, group, routeIndices.getOrDefault(group.id(), -1),
                left + x, y, right + x, false, true, false, false);
        drawDragOutline(graphics, left + x, y, right + x, y + ROW_H + 2, ACCENT, false);
    }

    void scroll(double wheelDelta, int panelTop, int bottom) {
        int listHeight = bottom - rowsTop(panelTop);
        int maxScroll = maxScroll(rows().size(), listHeight);
        double delta = wheelDelta * ROW_PITCH + scrollRemainder;
        int step = (int) delta;
        scrollRemainder = delta - step;
        screen.scrollOffset = MathUtil.clamp(screen.scrollOffset - step, 0, maxScroll);
        if (dragging) {
            WaypointerScreen.Layout layout = screen.layoutForRouteList();
            dropTarget = dropTargetAt(dragMouseX, dragMouseY,
                    layout.mainLeft(), panelTop, layout.mainRight(), bottom);
        }
    }

    static int contentRight(int mainLeft, int mainRight) {
        return mainRight;
    }

    static int rowsTop(int panelTop) {
        return panelTop + 4 + BTN_H + GAP;
    }

    private int initialNavigationIndex() {
        List<Row> rows = rows();
        int roomIndex = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.group != null && row.group.id().equals(screen.selectedGroupId)) return i;
            if ((row.roomHeader || row.roomRoute) && row.roomZoneId.equals(screen.selectedDungeonRoomZoneId)) {
                roomIndex = i;
            }
        }
        return roomIndex;
    }

    private Component narration(int index) {
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return Component.empty();
        Row row = rows.get(index);
        if (row.roomRoute) {
            return Component.literal(roomLabel(row.roomZoneId) + ". "
                    + RouteListPresentation.roomRouteSubtitle(row.group.name(), row.roomSecretCount,
                    row.currentRoom));
        }
        if (row.roomHeader) {
            return Component.literal(roomLabel(row.roomZoneId) + ". "
                    + RouteListPresentation.roomHeaderSubtitle(
                    row.roomRouteCount, row.roomSecretCount,
                    row.currentRoom, row.searchReveal && !row.expanded));
        }
        if (row.folder != null) {
            return Component.literal(row.folder.name() + ". ").append(
                    RouteListPresentation.folderSubtitle(row.folderRouteCount,
                            row.searchReveal));
        }
        if (row.emptyFolder) {
            return Component.translatable("waypointer.crystal.folder.empty");
        }
        if (row.group == null) return Component.empty();
        return Component.literal(RouteListPresentation.routeRowName(row.group, -1, false) + ". "
                + routeRowSubtitle(row.group) + ". "
                + RouteListPresentation.routeToggleLabel(row.group.enabled()));
    }

    private void renderFolderHeader(GuiGraphicsExtractor graphics, Row row,
                                    int x1, int y1, int x2, int mouseX, boolean hovered) {
        int rowBottom = y1 + ROW_H + 2;
        int folderTint = RouteListPresentation.folderBackgroundTint(row.folder);
        graphics.fill(x1, y1, x2, rowBottom, folderTint);
        if (hovered) graphics.fill(x1, y1, x2, rowBottom, HOVER);
        graphics.fill(x1, rowBottom - 1, x2, rowBottom, BORDER);
        boolean closed = row.folder.collapsed() && !row.searchReveal;
        Icons.draw(graphics, closed ? Icons.Icon.FOLDER : Icons.Icon.FOLDER_OPEN,
                x1 + GAP, y1 + 4, RouteListPresentation.folderIconTint(row.folder));
        int nameX = x1 + GAP + FOLDER_ICON_SIZE + GAP;
        int editX = RouteListPresentation.folderEditControlX(x2);
        int selectX = RouteListPresentation.folderSelectControlX(x2);
        int maxWidth = Math.max(16, (row.folder.runtimeOnly() ? selectX : editX) - nameX - GAP);
        graphics.text(font(), font().plainSubstrByWidth(row.folder.name(), maxWidth),
                nameX, y1 + 4, TEXT, false);
        Component subtitle = RouteListPresentation.folderSubtitle(row.folderRouteCount,
                row.searchReveal);
        graphics.text(font(), font().plainSubstrByWidth(subtitle.getString(), maxWidth),
                nameX, y1 + 14, TEXT_DIM, false);
        int chipY = y1 + 5;
        List<String> folderMembers = screen.manager.groupIdsInFolder(row.folder.id());
        renderCompactChip(graphics,
                Component.translatable("waypointer.screen.main.folder.select").getString(),
                selectX, chipY,
                !folderMembers.isEmpty() && screen.selectedGroupIds.containsAll(folderMembers),
                hovered && RouteListPresentation.isFolderSelectControlHit(mouseX, x2));
        if (!row.folder.runtimeOnly()) {
            renderCompactChip(graphics,
                    Component.translatable("waypointer.screen.main.folder.edit").getString(),
                    editX, chipY, false,
                    hovered && RouteListPresentation.isFolderEditControlHit(mouseX, x2));
        }
    }

    private void renderEmptyFolderRow(
            GuiGraphicsExtractor graphics, int x1, int y1, int x2) {
        String text = Component.translatable("waypointer.crystal.folder.empty").getString();
        int textX = RouteListPresentation.routeRowTextX(x1, true, true);
        graphics.text(font(), font().plainSubstrByWidth(text, Math.max(16, x2 - textX - GAP)),
                textX, y1 + 9, TEXT_MUTED, false);
    }

    private void spaceActivateRow(int index) {
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return;
        Row row = rows.get(index);
        if (row.group != null) {
            screen.toggleRouteEnabled(row.group);
        } else if (row.folder != null) {
            toggleFolderCollapsed(row.folder);
        } else if (row.roomHeader) {
            activateRow(index);
        }
    }

    int rowMenuAnchorY(int index) {
        WaypointerScreen.Layout layout = screen.layoutForRouteList();
        return rowsTop(layout.top()) - screen.scrollOffset + index * ROW_PITCH + ROW_H + 2;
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
        if (row.group != null) {
            if (!row.group.runtimeOnly() && !screen.selectedGroupIds.contains(row.group.id())) {
                screen.selectOnlyGroupId(row.group.id());
                screen.refreshActionButtons();
            }
            screen.openRouteRowMenu(row.group, anchorX, anchorY);
            return true;
        }
        if (row.folder != null) {
            screen.openFolderRowMenu(row.folder, anchorX, anchorY);
            return true;
        }
        return false;
    }

    private void activateRow(int index) {
        List<Row> rows = rows();
        if (index < 0 || index >= rows.size()) return;
        Row row = rows.get(index);
        if (row.roomHeader) {
            screen.selectedDungeonRoomZoneId = row.roomZoneId;
            screen.clearRouteSelection();
            screen.refreshActionButtons();
            return;
        }
        if (row.folder != null) {
            toggleFolderCollapsed(row.folder);
            return;
        }
        WaypointGroup group = row.group;
        if (group == null) return;
        if (group.runtimeOnly()) {
            screen.openGroupEditor(group);
            return;
        }
        if (row.roomZoneId != null) screen.selectedDungeonRoomZoneId = row.roomZoneId;
        boolean alreadySelected = group.id().equals(screen.selectedGroupId)
                && screen.selectedGroupIds.contains(group.id());
        if (alreadySelected) {
            screen.openGroupEditor(group);
            return;
        }
        screen.selectOnlyGroupId(group.id());
        screen.refreshActionButtons();
    }

    private List<String> dungeonRoomZoneIds(String currentRoomZoneId) {
        List<String> roomIds = new ArrayList<>();
        for (WaypointGroup group : screen.manager.allGroups()) {
            if (!group.temp() && !group.runtimeOnly()
                    && group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                    && !roomIds.contains(group.zoneId())) {
                roomIds.add(group.zoneId());
            }
        }
        if (isDungeonRoomZone(currentRoomZoneId) && !roomIds.contains(currentRoomZoneId)) {
            roomIds.add(0, currentRoomZoneId);
        }

        Set<String> active = new HashSet<>();
        for (String roomId : roomIds) {
            if (dungeonRoomHasActiveRoute(roomId)) active.add(roomId);
        }
        return orderedDungeonRoomIds(roomIds, active, currentRoomZoneId);
    }

    private boolean dungeonRoomHasActiveRoute(String roomZoneId) {
        return dungeonRoomGroupsForZone(roomZoneId).stream().anyMatch(WaypointGroup::enabled);
    }

    private List<WaypointGroup> dungeonRoomGroupsForZone(String roomZoneId) {
        List<WaypointGroup> out = new ArrayList<>();
        boolean hasStoredRoute = false;
        for (WaypointGroup group : screen.manager.allGroups()) {
            if (!group.temp() && group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                    && roomZoneId != null && roomZoneId.equals(group.zoneId())) {
                out.add(group);
                if (!group.runtimeOnly() && !group.isEmpty()) hasStoredRoute = true;
            }
        }
        if (hasStoredRoute) out.removeIf(DungeonRoomRouteProjection::isGeneratedGroup);
        return out;
    }

    private List<WaypointGroup> temporaryGroups() {
        List<WaypointGroup> out = new ArrayList<>();
        for (WaypointGroup group : screen.manager.allGroups()) {
            if (group.temp() && !group.isEmpty()) out.add(group);
        }
        return out;
    }

    private List<WaypointGroup> dungeonRoomGroups() {
        List<WaypointGroup> out = new ArrayList<>();
        for (WaypointGroup group : screen.manager.allGroups()) {
            if (!group.temp() && group.routeKind() == WaypointGroup.RouteKind.DUNGEON) out.add(group);
        }
        return out;
    }

    private String normalizedSearchQuery() {
        return screen.searchQuery == null
                ? "" : screen.searchQuery.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean containsSearch(String text, String query) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(query);
    }

    private int installedSecretCountForRoom(String roomZoneId) {
        int count = 0;
        for (WaypointGroup group : screen.manager.groupsForZone(roomZoneId)) {
            if (!group.temp() && !group.runtimeOnly()
                    && group.routeKind() == WaypointGroup.RouteKind.DUNGEON) {
                count = Math.max(count, group.mainWaypointCount());
            }
        }
        return count;
    }

    private boolean hasSelectedGroupInRoom(String roomZoneId) {
        if (roomZoneId == null || screen.selectedGroupIds.isEmpty()) return false;
        for (String selectedId : screen.selectedGroupIds) {
            WaypointGroup group = screen.manager.get(selectedId);
            if (group != null && roomZoneId.equals(group.zoneId())) return true;
        }
        return false;
    }

    private void renderEmptyState(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2) {
        String key;
        Icons.Icon icon;
        if (!normalizedSearchQuery().isEmpty()) {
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
        Component hint = key.endsWith(".search") ? Component.empty()
                : Component.translatable(key.endsWith(".zone")
                        ? "waypointer.screen.main.empty.zone_hint" : key + "_hint");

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

    private static final int EMPTY_ICON_SCALE = 2;

    private void drawCentered(GuiGraphicsExtractor graphics, Component text, int centerX, int y,
                              int left, int color) {
        int x = Math.max(left + GAP, centerX - font().width(text) / 2);
        graphics.text(font(), text, x, y, color, false);
    }

    private void renderRoomHeader(GuiGraphicsExtractor graphics, Row row,
                                  int x1, int y1, int x2, boolean hovered) {
        int rowBottom = y1 + ROW_H + 2;
        boolean selected = !hasSelectedGroupInRoom(row.roomZoneId)
                && (row.roomZoneId.equals(screen.selectedDungeonRoomZoneId)
                || screen.selectedDungeonRoomZoneId == null && row.currentRoom);
        int accent = RouteListPresentation.roomHeaderAccent(row.currentRoom);
        int background = RouteListPresentation.roomHeaderBackground(
                selected, hovered, row.currentRoom);
        if (background != 0) graphics.fill(x1, y1, x2, rowBottom, background);
        if (selected || row.currentRoom) graphics.fill(x1, y1, x1 + 2, rowBottom, accent);

        int labelX = x1 + GAP + 2;
        boolean hasRoutes = row.roomRouteCount > 0 || row.roomSecretCount > 0;
        int textColor = row.currentRoom ? accent : hasRoutes ? TEXT : TEXT_DIM;
        int labelMaxWidth = Math.max(24, x2 - GAP - labelX);
        String label = font().plainSubstrByWidth(roomLabel(row.roomZoneId), labelMaxWidth);
        graphics.text(font(), label, labelX, y1 + 4, textColor, false);

        String subtitle = RouteListPresentation.roomHeaderSubtitle(
                row.roomRouteCount, row.roomSecretCount,
                row.currentRoom, row.searchReveal && !row.expanded);
        graphics.text(font(), font().plainSubstrByWidth(subtitle, labelMaxWidth),
                labelX, y1 + 14, TEXT_MUTED, false);
    }

    private void renderRoomRouteRow(GuiGraphicsExtractor graphics, Row row,
                                    int x1, int y1, int x2, boolean hovered, boolean selected) {
        WaypointGroup group = row.group;
        int rowBottom = y1 + ROW_H + 2;
        int accent = RouteListPresentation.roomHeaderAccent(row.currentRoom);
        int background = selected ? SELECTED
                : RouteListPresentation.roomHeaderBackground(false, hovered, row.currentRoom);
        if (background != 0) graphics.fill(x1, y1, x2, rowBottom, background);
        if (selected || row.currentRoom) graphics.fill(x1, y1, x1 + 2, rowBottom, accent);

        int chipX = RouteListPresentation.routeToggleChipX(x2);
        int textX = RouteListPresentation.routeRowTextX(x1, false, false);
        RouteIcons.draw(graphics, RouteIcon.display(group.icon(), group.zoneId()), textX, y1 + 4, 16);
        textX += 16 + GAP_TIGHT + 2;
        int textMaxWidth = Math.max(12, chipX - GAP - textX);
        int titleColor = !group.enabled() ? TEXT_MUTED : row.currentRoom ? accent : TEXT;
        String title = roomLabel(row.roomZoneId);
        if (screen.publishDraft != null && screen.publishDraft.contains(group)) {
            title = "✓ " + title;
            titleColor = ACCENT;
        }
        graphics.text(font(), font().plainSubstrByWidth(title, textMaxWidth), textX, y1 + 4, titleColor, false);
        String subtitle = withRouteId(group, RouteListPresentation.roomRouteSubtitle(
                group.name(), row.roomSecretCount, row.currentRoom));
        graphics.text(font(), font().plainSubstrByWidth(subtitle, textMaxWidth),
                textX, y1 + 14, TEXT_DIM, false);
        renderRouteToggleChip(graphics, group.enabled(), x2, y1);
    }

    private static String roomLabel(String roomZoneId) {
        DungeonRoomCatalogEntry room = DungeonRoomData.entry(roomZoneId);
        return room != null ? room.displayName() : displayZoneLabel(roomZoneId);
    }

    private void renderGroupRow(GuiGraphicsExtractor graphics, WaypointGroup group, int index,
                                int x1, int y1, int x2,
                                boolean hovered, boolean selected,
                                boolean indented, boolean folderChild) {
        int rowBottom = y1 + ROW_H + 2;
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
            RouteIcons.draw(graphics, RouteIcon.display(group.icon(), group.zoneId()),
                    textX, y1 + 4, 16);
            textX += 16 + GAP_TIGHT + 2;
        }
        int textMaxWidth = Math.max(12, chipX - GAP - textX);
        int textColor = group.enabled() ? TEXT : TEXT_MUTED;
        String name = RouteListPresentation.routeRowName(
                group, index, screen.config.showRouteIndicesInGui());
        if (screen.publishDraft != null && screen.publishDraft.contains(group)) {
            name = "✓ " + name;
            textColor = ACCENT;
        }
        graphics.text(font(), font().plainSubstrByWidth(name, textMaxWidth), textX, y1 + 4, textColor, false);

        String subtitle = routeRowSubtitle(group);
        graphics.text(font(), font().plainSubstrByWidth(subtitle, textMaxWidth),
                textX, y1 + 14, TEXT_DIM, false);
        renderRouteToggleChip(graphics, group.enabled(), x2, y1);

        String zoneId = group.zoneId();
        if (!group.temp() && !zoneId.equals(screen.selectedZoneId)
                && !isDungeonRoomsZone(screen.selectedZoneId)) {
            String hint = "(" + displayZoneLabel(zoneId) + ")";
            String clippedHint = font().plainSubstrByWidth(
                    hint, Math.max(0, chipX - GAP - textX));
            graphics.text(font(), clippedHint, chipX - GAP - font().width(clippedHint),
                    y1 + 10, TEXT_MUTED, false);
        }
    }

    private void renderRouteToggleChip(GuiGraphicsExtractor graphics, boolean enabled,
                                       int rowRight, int rowY) {
        int chipX = RouteListPresentation.routeToggleChipX(rowRight);
        int chipY = rowY + 5;
        renderCompactChip(graphics, RouteListPresentation.routeToggleLabel(enabled),
                chipX, chipY, enabled, false);
    }

    private void renderCompactChip(
            GuiGraphicsExtractor graphics, String label,
            int chipX, int chipY, boolean selected, boolean hovered) {
        int chipRight = chipX + ROUTE_TOGGLE_CHIP_W;
        int chipBottom = chipY + ROUTE_TOGGLE_CHIP_H;
        graphics.fill(chipX, chipY, chipRight, chipBottom,
                selected ? ACCENT : hovered ? 0xB0FFFFFF : BORDER);
        graphics.fill(chipX + 1, chipY + 1, chipRight - 1, chipBottom - 1, 0xE0181D22);
        String clipped = font().plainSubstrByWidth(label, ROUTE_TOGGLE_CHIP_W - 6);
        graphics.text(font(), clipped,
                chipX + (ROUTE_TOGGLE_CHIP_W - font().width(clipped)) / 2,
                chipY + 3, selected ? TEXT : hovered ? ACCENT : TEXT_DIM, false);
    }

    private void renderScrollbar(GuiGraphicsExtractor graphics, int x, int y1, int y2,
                                 int rowCount, int currentScrollOffset) {
        int viewportHeight = y2 - y1;
        int contentHeight = rowCount * ROW_PITCH;
        if (viewportHeight <= 0 || contentHeight <= viewportHeight) return;
        int thumbHeight = Math.max(12, viewportHeight * viewportHeight / contentHeight);
        int maxScroll = maxScroll(rowCount, viewportHeight);
        int travel = viewportHeight - thumbHeight;
        if (maxScroll <= 0 || travel <= 0) return;
        int thumbY = y1 + currentScrollOffset * travel / maxScroll;
        graphics.fill(x, y1, x + 2, y2, BORDER);
        graphics.fill(x, thumbY, x + 2, thumbY + thumbHeight, TEXT_MUTED);
    }

    private String routeRowSubtitle(WaypointGroup group) {
        if (group.isEmpty() && !group.temp()) {
            return withRouteId(group, Component.translatable("waypointer.screen.main.route.subtitle.empty").getString());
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
        String progress = progressSummary(group);
        if (!progress.isEmpty()) parts.add(progress);
        return withRouteId(group, RouteListPresentation.joinParts(parts));
    }

    private String withRouteId(WaypointGroup group, String subtitle) {
        String id = screen.config.showRouteIdsInMenus()
                ? RouteIds.routeId(DungeonRoomRouteLibrary.durableEditTarget(screen.manager, group)) : null;
        if (id == null) return subtitle;
        return subtitle == null || subtitle.isEmpty() ? id : RouteListPresentation.joinParts(List.of(id, subtitle));
    }

    private static String progressSummary(WaypointGroup group) {
        if (group.loadMode() != WaypointGroup.LoadMode.SEQUENCE) return "";
        RouteProgress.Snapshot snapshot = RouteProgress.snapshot(group);
        if (snapshot.total == 0 || snapshot.completed == 0 && !snapshot.complete) return "";
        if (snapshot.complete) {
            return Component.translatable("waypointer.screen.main.route.progress.complete").getString();
        }
        return Component.translatable("waypointer.screen.main.route.progress",
                snapshot.completed, snapshot.total).getString();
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

    private static int maxScroll(int rowCount, int listHeight) {
        int contentHeight = rowCount * ROW_PITCH;
        return Math.max(0, contentHeight - Math.max(0, listHeight) + 8);
    }

    private static List<String> visibleGroupIds(List<Row> rows) {
        List<String> ids = new ArrayList<>();
        if (rows == null) return ids;
        for (Row row : rows) {
            if (row == null || row.roomHeader || row.folder != null || row.group == null) continue;
            ids.add(row.group.id());
        }
        return ids;
    }

    record DropTarget(String folderId, String beforeGroupId) {
    }

    record Row(boolean roomHeader,
                       String roomZoneId, WaypointGroup group,
                       RouteFolder folder, int roomRouteCount, int roomSecretCount,
                       int folderRouteCount, boolean expanded, boolean currentRoom,
                       boolean searchReveal, boolean indented, boolean folderChild,
                       boolean emptyFolder, boolean roomRoute) {
        static Row group(
                String roomZoneId, WaypointGroup group,
                boolean indented, boolean folderChild) {
            return new Row(false, roomZoneId, group, null, 0, 0, 0,
                    false, false, false, indented, folderChild, false, false);
        }

        static Row room(String roomZoneId, int routeCount, int secretCount,
                        boolean expanded, boolean currentRoom, boolean searchReveal) {
            return new Row(true, roomZoneId, null, null,
                    routeCount, secretCount, 0,
                    expanded, currentRoom, searchReveal, false, false, false, false);
        }

        static Row roomRoute(String roomZoneId, WaypointGroup group, int secretCount, boolean currentRoom) {
            return new Row(false, roomZoneId, group, null, 1, secretCount, 0,
                    false, currentRoom, false, false, false, false, true);
        }

        static Row folder(RouteFolder folder, int routeCount, boolean searchReveal) {
            return new Row(false, null, null, folder, 0, 0, routeCount,
                    !folder.collapsed(), false, searchReveal, false, false, false, false);
        }

        static Row emptyFolderRow() {
            return new Row(false, null, null, null, 0, 0, 0,
                    false, false, false, true, true, true, false);
        }
    }
}
