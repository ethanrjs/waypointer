package com.babbur.waypointer.screen;

import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.dungeon.DungeonWaypointType;
import com.babbur.waypointer.screen.GroupEditPolicy.SubwaypointStyle;
import com.babbur.waypointer.screen.GroupEditPolicy.WaypointControl;
import com.babbur.waypointer.screen.ui.Rect;
import com.babbur.waypointer.screen.ui.ScrollState;

import static com.babbur.waypointer.screen.GroupEditGeometry.CONTROL_BUTTON_SIZE;
import static com.babbur.waypointer.screen.GroupEditGeometry.ROUTE_LIST_INSET;
import static com.babbur.waypointer.screen.GroupEditGeometry.ROW_PITCH;
import static com.babbur.waypointer.screen.GroupEditGeometry.SWATCH_SIZE;
import static com.babbur.waypointer.screen.GroupEditGeometry.controlButtonTop;
import static com.babbur.waypointer.screen.GroupEditGeometry.swatchLeft;
import static com.babbur.waypointer.screen.GroupEditGeometry.swatchTop;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP_TIGHT;
import static com.babbur.waypointer.screen.ui.Theme.ROW_H;

/**
 * The waypoint list as it stands this frame: where each row and each row control is, and what is
 * under a point. Every hit-test is half-open, like the fills that draw the same shapes.
 */
final class GroupEditRows implements GroupEditInputRouter.Geometry {

    /** The dungeon type button sits left of the four dungeon controls. */
    static final int DUNGEON_TYPE_SLOT = 4;

    static final int PICKER_COLUMNS = 4;
    static final int PICKER_ROWS = 2;
    static final int PICKER_PAD = 4;
    static final int PICKER_GAP = 4;
    static final int PICKER_TITLE_H = 14;
    static final int PICKER_W = PICKER_PAD * 2
            + PICKER_COLUMNS * CONTROL_BUTTON_SIZE + (PICKER_COLUMNS - 1) * PICKER_GAP;
    static final int PICKER_H = PICKER_PAD * 2 + PICKER_TITLE_H
            + PICKER_ROWS * CONTROL_BUTTON_SIZE + (PICKER_ROWS - 1) * PICKER_GAP;

    private final WaypointGroup group;
    private final GroupEditLayout layout;
    private final ScrollState scroll;
    private final int selectedIndex;
    private final int pickerIndex;
    private final boolean dungeonControls;

    GroupEditRows(WaypointGroup group, GroupEditLayout layout, ScrollState scroll,
                  int selectedIndex, int pickerIndex) {
        this.group = group;
        this.layout = layout;
        this.scroll = scroll;
        this.selectedIndex = selectedIndex;
        this.pickerIndex = pickerIndex;
        this.dungeonControls = group.usesDungeonSteps();
    }

    /** The dungeon type picker's frame. */
    record PickerBounds(int left, int top, int right, int bottom) {
        boolean contains(double x, double y) {
            return Rect.containsEdges(left, top, right, bottom, x, y);
        }
    }

    /** One type cell inside the picker. */
    record PickerCell(int left, int top, int right, int bottom, int typeIndex) {
        boolean contains(double x, double y) {
            return Rect.containsEdges(left, top, right, bottom, x, y);
        }
    }

    WaypointGroup group() {
        return group;
    }

    GroupEditLayout layout() {
        return layout;
    }

    int selectedIndex() {
        return selectedIndex;
    }

    int pickerIndex() {
        return pickerIndex;
    }

    boolean dungeonControls() {
        return dungeonControls;
    }

    int scrollOffset() {
        return scroll.offset();
    }

    /** Top edge of a row at its list position. */
    int rowTop(int index) {
        return rowTopAtSlot(index);
    }

    /** Top edge of a list slot, which differs from the row index while a drag reorders rows. */
    int rowTopAtSlot(int slot) {
        return layout.listTop() - scroll.offset() + slot * ROW_PITCH;
    }

    boolean controlsShown(int index) {
        return GroupEditPolicy.shouldShowWaypointControls(index, selectedIndex);
    }

    @Override
    public boolean overRouteScrollbar(double x, double y) {
        return scroll.isOverBar(x, y, layout.rowRight(), layout.listTop(), layout.listHeight());
    }

    @Override
    public int rowIndexAt(double x, double y) {
        if (!Rect.containsEdges(layout.mainLeft(), layout.listTop(), layout.mainRight(), layout.listBottom(), x, y)) {
            return -1;
        }
        if (overRouteScrollbar(x, y)) return -1;
        int index = (int) Math.floor((y - layout.listTop() + scroll.offset()) / ROW_PITCH);
        return index >= 0 && index < group.size() ? index : -1;
    }

    /** The insertion slot (0..size) nearest a pointer, or -1 outside the list. */
    int dropSlotAt(double x, double y) {
        if (!layout.inMain(x, y)) return -1;
        int slot = (int) Math.floor((y - layout.listTop() + scroll.offset() + ROW_PITCH / 2.0) / ROW_PITCH);
        return MathUtil.clampLowWins(slot, 0, group.size());
    }

    @Override
    public int swatchIndexAt(double x, double y) {
        int index = rowIndexAt(x, y);
        if (index < 0) return -1;
        return Rect.contains(swatchLeft(layout.rowLeft(), group.isSubwaypoint(index)),
                swatchTop(rowTop(index)), SWATCH_SIZE, SWATCH_SIZE, x, y) ? index : -1;
    }

    @Override
    public int dungeonTypeButtonIndexAt(double x, double y) {
        int index = rowIndexAt(x, y);
        if (!dungeonControls || !controlsShown(index)) return -1;
        return controlButton(dungeonTypeButtonX(layout.rowRight()), index).contains(x, y) ? index : -1;
    }

    @Override
    public WaypointControl waypointControlAt(double x, double y) {
        int index = rowIndexAt(x, y);
        if (!controlsShown(index)) return null;
        for (WaypointControl control : WaypointControl.values()) {
            if (!control.availableFor(dungeonControls)) continue;
            if (controlButton(waypointControlButtonX(layout.rowRight(), control.slotFromRight), index)
                    .contains(x, y)) return control;
        }
        return null;
    }

    @Override
    public SubwaypointStyle subwaypointStyleAt(double x, double y) {
        int index = rowIndexAt(x, y);
        if (!controlsShown(index) || !group.isSubwaypoint(index)) return null;
        for (SubwaypointStyle style : SubwaypointStyle.values()) {
            if (controlButton(subwaypointStyleButtonX(layout.rowRight(), style, dungeonControls), index)
                    .contains(x, y)) return style;
        }
        return null;
    }

    @Override
    public boolean lockedColorAt(int rowIndex) {
        return rowIndex >= 0 && rowIndex < group.size()
                && group.get(rowIndex).hasFlag(Waypoint.FLAG_LOCKED_COLOR);
    }

    @Override
    public int dungeonPickerTypeAt(double x, double y) {
        PickerBounds bounds = pickerBounds();
        if (bounds == null || !bounds.contains(x, y)) return -1;
        for (int i = 0; i < DungeonWaypointType.values().length; i++) {
            PickerCell cell = pickerCell(bounds, i);
            if (cell != null && cell.contains(x, y)) return i;
        }
        return -1;
    }

    @Override
    public boolean dungeonPickerAnchorAt(double x, double y) {
        return pickerIndex >= 0 && dungeonTypeButtonIndexAt(x, y) == pickerIndex;
    }

    @Override
    public boolean insideDungeonPicker(double x, double y) {
        PickerBounds bounds = pickerBounds();
        return bounds != null && bounds.contains(x, y);
    }

    Rect controlButton(int x, int index) {
        return new Rect(x, controlButtonTop(rowTop(index)), CONTROL_BUTTON_SIZE, CONTROL_BUTTON_SIZE);
    }

    /** The open dungeon type picker under the selected row, or null when none is shown. */
    PickerBounds pickerBounds() {
        if (!dungeonControls || pickerIndex < 0 || pickerIndex >= group.size()
                || pickerIndex != selectedIndex) return null;
        int rowY = rowTop(pickerIndex);
        if (rowY + ROW_H < layout.top() || rowY > layout.bottom()) return null;
        return pickerBounds(dungeonTypeButtonX(layout.rowRight()), rowY,
                layout.mainLeft(), layout.mainRight(), layout.top(), layout.bottom());
    }

    /** Opens below the row when it fits, otherwise above it. */
    static PickerBounds pickerBounds(int anchorX, int rowY, int panelLeft, int panelRight,
                                     int panelTop, int panelBottom) {
        int x = MathUtil.clampLowWins(anchorX + CONTROL_BUTTON_SIZE - PICKER_W,
                panelLeft + ROUTE_LIST_INSET, panelRight - ROUTE_LIST_INSET - PICKER_W);
        int below = rowY + ROW_H + PICKER_GAP;
        int above = rowY - PICKER_GAP - PICKER_H;
        int y = below + PICKER_H <= panelBottom - ROUTE_LIST_INSET
                ? below : Math.max(panelTop + ROUTE_LIST_INSET, above);
        return new PickerBounds(x, y, x + PICKER_W, y + PICKER_H);
    }

    static PickerCell pickerCell(PickerBounds bounds, int index) {
        if (bounds == null || index < 0 || index >= DungeonWaypointType.values().length) return null;
        int column = index % PICKER_COLUMNS;
        int row = index / PICKER_COLUMNS;
        int left = bounds.left() + PICKER_PAD + column * (CONTROL_BUTTON_SIZE + PICKER_GAP);
        int top = bounds.top() + PICKER_PAD + PICKER_TITLE_H + row * (CONTROL_BUTTON_SIZE + PICKER_GAP);
        return new PickerCell(left, top, left + CONTROL_BUTTON_SIZE, top + CONTROL_BUTTON_SIZE, index);
    }

    /** Left edge of a control button counted from the row's right edge (0 is rightmost). */
    static int waypointControlButtonX(int rowRight, int slotFromRight) {
        return rowRight - GAP - CONTROL_BUTTON_SIZE - slotFromRight * (CONTROL_BUTTON_SIZE + GAP_TIGHT);
    }

    static int dungeonTypeButtonX(int rowRight) {
        return waypointControlButtonX(rowRight, DUNGEON_TYPE_SLOT);
    }

    static int waypointControlButtonsLeft(int rowRight, boolean dungeonControls) {
        return dungeonControls ? dungeonTypeButtonX(rowRight)
                : waypointControlButtonX(rowRight, WaypointControl.DEPTH_CHECK.slotFromRight);
    }

    /** The look toggles sit left of the waypoint controls. */
    static int subwaypointStyleButtonsLeft(int rowRight, boolean dungeonControls) {
        int controlSlots = dungeonControls ? DUNGEON_TYPE_SLOT + 1 : 1;
        return waypointControlButtonX(rowRight, controlSlots + SubwaypointStyle.values().length - 1);
    }

    static int subwaypointStyleButtonX(int rowRight, SubwaypointStyle style, boolean dungeonControls) {
        return subwaypointStyleButtonsLeft(rowRight, dungeonControls)
                + style.ordinal() * (CONTROL_BUTTON_SIZE + GAP_TIGHT);
    }

    /** Right edge for a row's text, leaving room for inline controls and right-aligned metadata. */
    static int textRightEdge(int rowRight, boolean subwaypoint, boolean dungeonControls,
                             boolean showInlineControls, int rightMetadataWidth) {
        int right = rowRight - GAP;
        if (showInlineControls) {
            right = (subwaypoint
                    ? subwaypointStyleButtonsLeft(rowRight, dungeonControls)
                    : waypointControlButtonsLeft(rowRight, dungeonControls)) - GAP;
        }
        if (rightMetadataWidth > 0) right -= rightMetadataWidth + GAP;
        return right;
    }

    static int textWidth(int textLeft, int rowRight, boolean subwaypoint, boolean dungeonControls,
                         boolean showInlineControls, int rightMetadataWidth) {
        return Math.max(0, textRightEdge(rowRight, subwaypoint, dungeonControls,
                showInlineControls, rightMetadataWidth) - textLeft);
    }
}
