package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRoutes;
import com.babbur.waypointer.dungeon.DungeonWaypointType;
import com.babbur.waypointer.render.LabelText;
import com.babbur.waypointer.screen.GroupEditPolicy.ConnectorSegment;
import com.babbur.waypointer.screen.GroupEditPolicy.SubwaypointStyle;
import com.babbur.waypointer.screen.GroupEditPolicy.WaypointControl;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.ScrollState;
import com.babbur.waypointer.screen.ui.Tooltips;
import com.babbur.waypointer.screen.ui.Surfaces;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

import static com.babbur.waypointer.screen.GroupEditGeometry.ROW_PITCH;
import static com.babbur.waypointer.screen.GroupEditGeometry.ROW_TEXT_Y;
import static com.babbur.waypointer.screen.GroupEditGeometry.SUBWAYPOINT_INDENT;
import static com.babbur.waypointer.screen.GroupEditGeometry.SWATCH_SIZE;
import static com.babbur.waypointer.screen.GroupEditGeometry.ordinalLeft;
import static com.babbur.waypointer.screen.GroupEditGeometry.swatchCenterX;
import static com.babbur.waypointer.screen.GroupEditGeometry.swatchLeft;
import static com.babbur.waypointer.screen.GroupEditGeometry.swatchTop;
import static com.babbur.waypointer.screen.GroupEditPolicy.connectorSegments;
import static com.babbur.waypointer.screen.GroupEditPolicy.isWaypointRowVisuallyActive;
import static com.babbur.waypointer.screen.GroupEditPolicy.waypointControlSummary;
import static com.babbur.waypointer.screen.ui.Theme.ACCENT;
import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.BORDER_STRONG;
import static com.babbur.waypointer.screen.ui.Theme.DANGER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.HOVER;
import static com.babbur.waypointer.screen.ui.Theme.LINE_H;
import static com.babbur.waypointer.screen.ui.Theme.OVERLAY;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;
import static com.babbur.waypointer.screen.ui.Theme.SELECTED;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_DIM;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_HIGHLIGHT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

/** Draws the route editor's waypoint list, its row controls and the dungeon type picker. */
final class GroupEditRowRenderer {

    static final int SUBWAYPOINT_ACCENT = 0xFF58C878;
    private static final int LIST_BG = 0xB0101216;
    private static final int CONTROL_IDLE = 0xFF20242A;
    private static final int CONTROL_HOVER = 0xFF303844;
    /** A waypoint control that is switched on (skip triggers, depth check, an open type picker). */
    private static final int CONTROL_ON = 0xFF315F8F;
    /** A subwaypoint look or dungeon type that is switched on. */
    private static final int STYLE_ON = 0xFF2D6B3E;
    private static final int LOCKED_SWATCH_BORDER = 0xFFFFFFFF;
    private static final int CONNECTOR_ALPHA = 0xCC000000;
    private static final int EMPTY_TEXT_INSET = 8;

    private final Font font;
    private final WaypointGroup group;
    private final WaypointRowText text;

    /** A row block being dragged, and the slot it would land in (-1 for none). */
    record RowDrag(int index, int blockSize, int dropSlot) {
        int landingIndex() {
            if (dropSlot < 0) return index;
            return dropSlot > index ? Math.max(index, dropSlot - blockSize) : dropSlot;
        }
    }

    GroupEditRowRenderer(Font font, WaypointGroup group, WaypointRowText text) {
        this.font = font;
        this.group = group;
        this.text = text;
    }

    /** The whole list panel. {@code editor} is the open name editor's area, or null. */
    void renderList(GuiGraphicsExtractor g, GroupEditRows rows, ScrollState scroll, int editingIndex,
                    Rect editor, RowDrag drag, int mouseX, int mouseY) {
        GroupEditLayout layout = rows.layout();
        int x1 = layout.mainLeft();
        int y1 = layout.top();
        int x2 = layout.mainRight();
        int y2 = layout.bottom();
        g.fill(x1, y1, x2, y2, Surfaces.translucent(LIST_BG));
        if (group.isEmpty()) {
            renderEmpty(g, x1, y1);
            return;
        }

        g.enableScissor(x1, y1, x2, y2);
        boolean hasSubwaypoints = group.hasSubwaypoints();
        int rowLeft = layout.rowLeft();
        int rowRight = layout.rowRight();
        // Without a drag a row's slot is its index, so only the rows in view are visited.
        int first = 0;
        int last = group.size() - 1;
        if (drag == null) {
            int listOrigin = rows.rowTopAtSlot(0);
            first = Math.max(first, Math.floorDiv(y1 - ROW_H - listOrigin, ROW_PITCH));
            last = Math.min(last, Math.floorDiv(y2 - listOrigin, ROW_PITCH));
            renderConnectors(g, rows, first, last, y1, y2);
        }
        int landing = drag == null ? -1 : drag.landingIndex();
        for (int i = first; i <= last; i++) {
            int slot = i;
            if (drag != null) {
                if (i >= drag.index() && i < drag.index() + drag.blockSize()) continue;
                if (i > drag.index()) slot -= drag.blockSize();
                if (slot >= landing) slot += drag.blockSize();
            }
            int rowTop = rows.rowTopAtSlot(slot);
            if (rowTop + ROW_H < y1 || rowTop > y2) continue;
            renderRow(g, rows, i, rowLeft, rowTop, rowRight, editingIndex, editor, mouseX, mouseY, hasSubwaypoints);
        }
        if (drag != null) renderDraggedBlock(g, rows, drag, rowLeft, rowRight, editingIndex, mouseY, hasSubwaypoints);
        g.disableScissor();

        boolean barHot = rows.overRouteScrollbar(mouseX, mouseY);
        if (barHot) g.requestCursor(CursorTypes.POINTING_HAND);
        scroll.drawBar(g, layout.rowRight(), layout.listTop(), layout.listHeight(), barHot);
    }

    private void renderEmpty(GuiGraphicsExtractor g, int x1, int y1) {
        g.text(font, Component.translatable("waypointer.screen.group_edit.empty"),
                x1 + GAP, y1 + EMPTY_TEXT_INSET, TEXT, false);
        Component hint = CrystalHollowsStructureRoutes.isStructureRoute(group)
                ? Component.translatable("waypointer.screen.group_edit.empty.structure_hint")
                : Component.translatable("waypointer.screen.group_edit.empty.hint");
        g.text(font, hint, x1 + GAP, y1 + EMPTY_TEXT_INSET + LINE_H + 4, TEXT_DIM, false);
    }

    private void renderDraggedBlock(GuiGraphicsExtractor g, GroupEditRows rows, RowDrag drag,
                                    int rowLeft, int rowRight, int editingIndex, int mouseY,
                                    boolean hasSubwaypoints) {
        int sourceTop = mouseY - ROW_H / 2;
        int sourceBottom = sourceTop + (drag.blockSize() - 1) * ROW_PITCH + ROW_H;
        g.fill(rowLeft, sourceTop, rowRight, sourceBottom, OVERLAY);
        for (int i = 0; i < drag.blockSize(); i++) {
            renderRow(g, rows, drag.index() + i, rowLeft, sourceTop + i * ROW_PITCH, rowRight,
                    editingIndex, null, -1, -1, hasSubwaypoints);
        }
        GuiTokens.drawDragOutline(g, rowLeft, sourceTop, rowRight, sourceBottom, ACCENT, false);
        if (drag.dropSlot() >= 0) {
            int targetTop = rows.rowTopAtSlot(drag.landingIndex());
            GuiTokens.drawDragOutline(g, rowLeft, targetTop, rowRight,
                    targetTop + (drag.blockSize() - 1) * ROW_PITCH + ROW_H, ACCENT, true);
        }
        g.requestCursor(CursorTypes.POINTING_HAND);
    }

    private void renderConnectors(GuiGraphicsExtractor g, GroupEditRows rows, int firstRow, int lastRow,
                                  int clipTop, int clipBottom) {
        int mainCenterX = swatchCenterX(rows.layout().rowLeft());
        int childCenterX = mainCenterX + SUBWAYPOINT_INDENT;
        for (ConnectorSegment segment : connectorSegments(group, firstRow, lastRow)) {
            if (segment.horizontal()) {
                int centerY = rows.rowTop(segment.toIndex()) + ROW_H / 2;
                drawHorizontalGradientLine(g, mainCenterX + 1, childCenterX, centerY,
                        segment.color1(), segment.color2(), clipTop, clipBottom);
            } else {
                int fromY = rows.rowTop(segment.fromIndex()) + ROW_H / 2;
                int toY = rows.rowTop(segment.toIndex()) + ROW_H / 2;
                drawVerticalGradientLine(g, mainCenterX, fromY, toY,
                        segment.color1(), segment.color2(), clipTop, clipBottom);
            }
        }
    }

    private static void drawVerticalGradientLine(GuiGraphicsExtractor g, int centerX, int y1, int y2,
                                                 int color1, int color2, int clipTop, int clipBottom) {
        if (y1 == y2) return;
        int top = Math.min(y1, y2);
        int bottom = Math.max(y1, y2);
        int clippedTop = Math.max(top, clipTop);
        int clippedBottom = Math.min(bottom, clipBottom);
        if (clippedTop > clippedBottom) return;
        if (sameRgb(color1, color2)) {
            g.fill(centerX - 1, clippedTop, centerX + 1, clippedBottom + 1, connectorColor(color1, color2, 0));
            return;
        }
        // One quad for the whole piece. The gradient is sampled at pixel centres, so the end colours
        // are the ones half a pixel outside the first and last row: each row then gets the colour
        // of its own position along the piece.
        double denom = Math.max(1, bottom - top);
        g.fillGradient(centerX - 1, clippedTop, centerX + 1, clippedBottom + 1,
                connectorColor(color1, color2, (clippedTop - 0.5 - top) / denom),
                connectorColor(color1, color2, (clippedBottom + 0.5 - top) / denom));
    }

    private static void drawHorizontalGradientLine(GuiGraphicsExtractor g, int x1, int x2, int centerY,
                                                   int color1, int color2, int clipTop, int clipBottom) {
        if (centerY < clipTop || centerY > clipBottom) return;
        int left = Math.min(x1, x2);
        int right = Math.max(x1, x2);
        if (sameRgb(color1, color2)) {
            g.fill(left, centerY - 1, right + 1, centerY + 1, connectorColor(color1, color2, 0));
            return;
        }
        // A branch is one indent long, and fills only shade top to bottom, so it is drawn per pixel.
        int denom = Math.max(1, right - left);
        for (int x = left; x <= right; x++) {
            double t = (x - left) / (double) denom;
            g.fill(x, centerY - 1, x + 1, centerY + 1, connectorColor(color1, color2, t));
        }
    }

    private static boolean sameRgb(int color1, int color2) {
        return ((color1 ^ color2) & 0xFFFFFF) == 0;
    }

    /** The connector colour {@code t} of the way from {@code color1} to {@code color2}; {@code t} may overshoot. */
    static int connectorColor(int color1, int color2, double t) {
        return CONNECTOR_ALPHA
                | connectorChannel(color1, color2, 16, t) << 16
                | connectorChannel(color1, color2, 8, t) << 8
                | connectorChannel(color1, color2, 0, t);
    }

    private static int connectorChannel(int color1, int color2, int shift, double t) {
        int from = (color1 >> shift) & 0xFF;
        int to = (color2 >> shift) & 0xFF;
        return Math.clamp(Math.round(from + (to - from) * t), 0, 255);
    }

    private void renderRow(GuiGraphicsExtractor g, GroupEditRows rows, int index,
                           int x1, int y1, int x2, int editingIndex, Rect editor,
                           int mouseX, int mouseY, boolean hasSubwaypoints) {
        Waypoint w = group.get(index);
        boolean selected = index == rows.selectedIndex();
        boolean subwaypoint = group.isSubwaypoint(index);
        boolean isCurrent = index == group.currentIndex();
        boolean hovered = Rect.containsEdges(x1, y1, x2, y1 + ROW_H, mouseX, mouseY);
        if (hovered && !(index == editingIndex && editor != null && editor.contains(mouseX, mouseY))) {
            var cursor = GroupEditScreen.rowCursor(GroupEditInputRouter.beforeWidgets(
                    new GroupEditInputRouter.Pointer(mouseX, mouseY, GroupEditInputRouter.MOUSE_BUTTON_LEFT,
                            false, false),
                    new GroupEditInputRouter.State(rows.pickerIndex() >= 0, rows.selectedIndex()),
                    rows).type(), isOverLabelText(rows, index, mouseX));
            if (cursor != null) g.requestCursor(cursor);
        }

        int bg = selected ? SELECTED : hovered ? HOVER : 0;
        if (bg != 0) g.fill(x1, y1, x2, y1 + ROW_H, bg);
        if (selected) g.fill(x1, y1, x1 + 2, y1 + ROW_H, subwaypoint ? SUBWAYPOINT_ACCENT : ACCENT);

        int sx = swatchLeft(x1, subwaypoint);
        int sy = swatchTop(y1);
        g.fill(sx, sy, sx + SWATCH_SIZE, sy + SWATCH_SIZE, 0xFF000000 | (w.color() & 0xFFFFFF));
        if (w.hasFlag(Waypoint.FLAG_LOCKED_COLOR)) {
            Surfaces.outline(g, sx - 1, sy - 1, sx + SWATCH_SIZE + 1, sy + SWATCH_SIZE + 1,
                    LOCKED_SWATCH_BORDER);
        }

        String ordinal = text.ordinal(index);
        String coordinates = text.coordinates(index);
        int textColor = w.isDisabled() ? TEXT_MUTED
                : isWaypointRowVisuallyActive(group, index) ? TEXT_HIGHLIGHT
                : index < group.currentIndex() ? TEXT_MUTED
                : subwaypoint ? TEXT_DIM
                : TEXT;
        boolean dungeonControls = rows.dungeonControls();
        boolean showInlineControls = rows.controlsShown(index);
        String controlSummary = showInlineControls ? "" : waypointControlSummary(w, subwaypoint, dungeonControls);
        int coordinateX = x1 + text.coordinateColumnOffset();
        int textRightX = GroupEditRows.textRightEdge(x2, subwaypoint, dungeonControls, showInlineControls,
                rightMetadataWidth(w, subwaypoint, isCurrent, controlSummary));
        boolean showMetadata = textRightX >= coordinateX + font.width(coordinates);
        if (!showMetadata) {
            controlSummary = "";
            textRightX = GroupEditRows.textRightEdge(x2, subwaypoint, dungeonControls, showInlineControls, 0);
        }
        renderLabelAndName(g, ordinal, coordinates, w, index == editingIndex,
                ordinalLeft(x1, subwaypoint), coordinateX, textRightX, y1, textColor);

        int rightTextX = x2 - GAP;
        if (showInlineControls) {
            renderControlButtons(g, rows, index, w, x2, mouseX, mouseY);
            rightTextX = GroupEditRows.waypointControlButtonsLeft(x2, dungeonControls) - GAP;
            if (subwaypoint) {
                renderStyleButtons(g, rows, index, w, x2, mouseX, mouseY);
                rightTextX = GroupEditRows.subwaypointStyleButtonsLeft(x2, dungeonControls) - GAP;
            }
        }
        int textY = y1 + ROW_TEXT_Y;
        if (!controlSummary.isEmpty()) {
            int summaryW = font.width(controlSummary);
            g.text(font, controlSummary, rightTextX - summaryW, textY, TEXT_MUTED, false);
            rightTextX -= summaryW + GAP;
        }
        if (!showMetadata) return;
        if (subwaypoint) {
            String tag = subwaypointTagText();
            int tagW = font.width(tag);
            g.text(font, tag, rightTextX - tagW, textY, SUBWAYPOINT_ACCENT, false);
            rightTextX -= tagW + GAP;
        }
        String trailing = trailingMetadata(w, isCurrent);
        if (!trailing.isEmpty()) {
            int color = w.isDisabled() ? DANGER : w.customRadius() > 0 ? TEXT_DIM : TEXT_HIGHLIGHT;
            g.text(font, trailing, rightTextX - font.width(trailing), textY, color, false);
        }
    }

    private void renderLabelAndName(GuiGraphicsExtractor g, String ordinal, String coordinates,
                                    Waypoint waypoint, boolean editing, int textX, int coordinateX,
                                    int textRightX, int rowY, int labelColor) {
        if (textRightX - textX <= 0) return;
        int textY = rowY + ROW_TEXT_Y;
        String clippedOrdinal = font.plainSubstrByWidth(ordinal, Math.max(0, textRightX - textX));
        if (!clippedOrdinal.isEmpty()) g.text(font, clippedOrdinal, textX, textY, labelColor, false);
        String clippedCoordinates = font.plainSubstrByWidth(coordinates, Math.max(0, textRightX - coordinateX));
        if (!clippedCoordinates.isEmpty()) g.text(font, clippedCoordinates, coordinateX, textY, labelColor, false);

        if (!waypoint.hasName() || editing) return;
        int nameX = coordinateX + font.width(clippedCoordinates) + GAP;
        int nameWidth = Math.max(0, textRightX - nameX);
        if (nameWidth <= 0) return;
        g.text(font, Language.getInstance().getVisualOrder(
                        font.substrByWidth(LabelText.styled(waypoint.name()), nameWidth)),
                nameX, textY, TEXT_DIM, false);
    }

    /** Where the name sits in a row: {@code [left, right]}, the span the name editor covers. */
    int[] labelTextSpan(GroupEditRows rows, int index) {
        GroupEditLayout layout = rows.layout();
        Waypoint w = group.get(index);
        boolean subwaypoint = group.isSubwaypoint(index);
        boolean isCurrent = !subwaypoint && index == group.currentIndex();
        int textRightX = GroupEditRows.textRightEdge(layout.rowRight(), subwaypoint, rows.dungeonControls(),
                rows.controlsShown(index), rightMetadataWidth(w, subwaypoint, isCurrent, ""));
        int coordinateX = layout.rowLeft() + text.coordinateColumnOffset();
        int editorX = Math.min(coordinateX + font.width(text.coordinates(index)) + GAP, textRightX);
        return new int[]{editorX, textRightX};
    }

    boolean isOverLabelText(GroupEditRows rows, int index, double mouseX) {
        int[] span = labelTextSpan(rows, index);
        return mouseX >= span[0] && mouseX < span[1];
    }

    private int rightMetadataWidth(Waypoint waypoint, boolean subwaypoint, boolean isCurrent, String controlSummary) {
        int width = subwaypoint ? font.width(subwaypointTagText()) : 0;
        String trailing = trailingMetadata(waypoint, isCurrent);
        if (!trailing.isEmpty()) {
            if (width > 0) width += GAP;
            width += font.width(trailing);
        }
        if (controlSummary != null && !controlSummary.isEmpty()) {
            if (width > 0) width += GAP;
            width += font.width(controlSummary);
        }
        return width;
    }

    private String trailingMetadata(Waypoint waypoint, boolean isCurrent) {
        if (waypoint.isDisabled()) return Component.translatable("waypointer.screen.group_edit.row.disabled").getString();
        if (waypoint.customRadius() > 0) {
            return Component.translatable("waypointer.screen.group_edit.row.radius",
                    text.numbers().oneDecimal(waypoint.customRadius())).getString();
        }
        return isCurrent ? Component.translatable("waypointer.screen.group_edit.row.current").getString() : "";
    }

    private static String subwaypointTagText() {
        return Component.translatable("waypointer.screen.group_edit.row.subwaypoint").getString();
    }

    private void renderControlButtons(GuiGraphicsExtractor g, GroupEditRows rows, int index, Waypoint waypoint,
                                      int rowRight, int mouseX, int mouseY) {
        if (rows.dungeonControls()) {
            Rect type = rows.controlButton(GroupEditRows.dungeonTypeButtonX(rowRight), index);
            renderDungeonTypeButton(g, rows, waypoint, type, type.contains(mouseX, mouseY));
        }
        for (WaypointControl control : WaypointControl.values()) {
            if (!control.availableFor(rows.dungeonControls())) continue;
            Rect button = rows.controlButton(GroupEditRows.waypointControlButtonX(rowRight, control.slotFromRight), index);
            renderToggle(g, button, waypoint.hasFlag(control.flag), button.contains(mouseX, mouseY),
                    CONTROL_ON, control.icon);
        }
    }

    private void renderStyleButtons(GuiGraphicsExtractor g, GroupEditRows rows, int index, Waypoint waypoint,
                                    int rowRight, int mouseX, int mouseY) {
        for (SubwaypointStyle style : SubwaypointStyle.values()) {
            Rect button = rows.controlButton(
                    GroupEditRows.subwaypointStyleButtonX(rowRight, style, rows.dungeonControls()), index);
            renderToggle(g, button, waypoint.hasFlag(style.flag), button.contains(mouseX, mouseY),
                    STYLE_ON, style.icon);
        }
    }

    private static void renderToggle(GuiGraphicsExtractor g, Rect r, boolean on, boolean hovered,
                                     int onColor, Icons.Icon icon) {
        drawControlFrame(g, r, hovered, on ? onColor : hovered ? CONTROL_HOVER : CONTROL_IDLE);
        Icons.drawCentered(g, icon, r.x(), r.y(), r.width(), r.height(), on || hovered ? TEXT : TEXT_DIM);
    }

    private static void drawControlFrame(GuiGraphicsExtractor g, Rect r, boolean highlighted, int fill) {
        g.fill(r.x(), r.y(), r.right(), r.bottom(), highlighted ? BORDER_STRONG : BORDER);
        g.fill(r.x() + 1, r.y() + 1, r.right() - 1, r.bottom() - 1, fill);
    }

    private void renderDungeonTypeButton(GuiGraphicsExtractor g, GroupEditRows rows, Waypoint waypoint,
                                         Rect r, boolean hovered) {
        boolean open = rows.pickerIndex() == rows.selectedIndex();
        drawControlFrame(g, r, hovered || open, open ? CONTROL_ON : hovered ? CONTROL_HOVER : CONTROL_IDLE);
        List<DungeonWaypointType> active = DungeonWaypointType.activeTypes(waypoint);
        if (active.isEmpty()) {
            Icons.drawCentered(g, Icons.Icon.TAG, r.x(), r.y(), r.width(), r.height(),
                    hovered || open ? TEXT : TEXT_MUTED);
            return;
        }
        Icons.drawCentered(g, Icons.forDungeonType(active.getFirst()), r.x(), r.y(), r.width(), r.height(), TEXT);
        if (active.size() > 1) {
            String count = text.numbers().integer(active.size());
            g.text(font, count, r.right() - font.width(count) - 1, r.bottom() - font.lineHeight, ACCENT, false);
        }
    }

    /** The open type picker, drawn above everything in the list. */
    void renderPicker(GuiGraphicsExtractor g, GroupEditRows rows, int mouseX, int mouseY) {
        GroupEditRows.PickerBounds bounds = rows.pickerBounds();
        if (bounds == null) return;
        Tooltips.drawPanel(g, bounds.left(), bounds.top(), bounds.right(), bounds.bottom());
        g.text(font, Component.translatable("waypointer.screen.group_edit.control.types.title"),
                bounds.left() + GroupEditRows.PICKER_PAD, bounds.top() + GroupEditRows.PICKER_PAD, TEXT, false);

        Waypoint waypoint = group.get(rows.pickerIndex());
        DungeonWaypointType[] types = DungeonWaypointType.values();
        DungeonWaypointType hoveredType = null;
        for (int i = 0; i < types.length; i++) {
            GroupEditRows.PickerCell cell = GroupEditRows.pickerCell(bounds, i);
            Rect r = Rect.ofEdges(cell.left(), cell.top(), cell.right(), cell.bottom());
            boolean active = types[i].isSet(waypoint);
            boolean hovered = cell.contains(mouseX, mouseY);
            if (hovered) hoveredType = types[i];
            drawControlFrame(g, r, hovered, active ? STYLE_ON : hovered ? CONTROL_HOVER : CONTROL_IDLE);
            Icons.drawCentered(g, Icons.forDungeonType(types[i]), r.x(), r.y(), r.width(), r.height(),
                    active ? TEXT : TEXT_DIM);
        }
        if (hoveredType != null) {
            Tooltips.show(g, font, Component.translatable(
                    "waypointer.dungeon.waypoint_type." + hoveredType.name().toLowerCase(Locale.ROOT)),
                    mouseX, mouseY);
        }
    }

    /** Hover text for the selected row's control under the pointer, or null. */
    Component tooltipAt(GroupEditRows rows, double x, double y) {
        int row = rows.dungeonTypeButtonIndexAt(x, y);
        if (row >= 0) {
            String summary = String.join(GroupEditPolicy.SUMMARY_SEPARATOR,
                    DungeonWaypointType.activeTypes(group.get(row)).stream()
                            .map(GroupEditPolicy::dungeonWaypointTypeLabel).toList());
            return summary.isEmpty()
                    ? Component.translatable("waypointer.screen.group_edit.control.types.none")
                    : Component.translatable("waypointer.screen.group_edit.control.types.summary", summary);
        }
        WaypointControl control = rows.waypointControlAt(x, y);
        if (control != null) return Component.translatable(control.tooltipKey);
        SubwaypointStyle style = rows.subwaypointStyleAt(x, y);
        return style == null ? null : Component.translatable(style.tooltipKey);
    }
}
