package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.GroupEditPolicy.SubwaypointStyle;
import com.babbur.waypointer.screen.GroupEditPolicy.WaypointControl;
import com.mojang.blaze3d.platform.InputConstants;

/** Decides what a click in the route editor's list does, before and after the widgets see it. */
final class GroupEditInputRouter {
    static final int MOUSE_BUTTON_LEFT = InputConstants.MOUSE_BUTTON_LEFT;
    static final int MOUSE_BUTTON_RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    static final int MOUSE_BUTTON_MIDDLE = InputConstants.MOUSE_BUTTON_MIDDLE;

    private GroupEditInputRouter() {
    }

    enum ActionType {
        NONE,
        CONSUME,
        SELECT_DUNGEON_TYPE,
        CLOSE_DUNGEON_PICKER_WITH_SOUND,
        CLOSE_DUNGEON_PICKER,
        BEGIN_ROUTE_SCROLLBAR_DRAG,
        TOGGLE_DISABLED,
        TOGGLE_SUBWAYPOINT,
        OPEN_CONTEXT_MENU,
        OPEN_DUNGEON_TYPE_PICKER,
        TOGGLE_WAYPOINT_CONTROL,
        TOGGLE_SUBWAYPOINT_STYLE,
        REPOSITION,
        UNLOCK_COLOR,
        EDIT_COLOR,
        SELECT,
        RENAME
    }

    /**
     * What to do. {@code typeIndex} is the dungeon type for {@link ActionType#SELECT_DUNGEON_TYPE};
     * {@code control} and {@code style} name the toggle for the two toggle actions.
     */
    record Action(ActionType type, int rowIndex, int typeIndex, WaypointControl control, SubwaypointStyle style) {
        private static final Action NONE = of(ActionType.NONE);

        Action {
            if (type == null) throw new IllegalArgumentException("action type cannot be null");
        }

        static Action of(ActionType type) {
            return new Action(type, -1, -1, null, null);
        }

        static Action row(ActionType type, int rowIndex) {
            return new Action(type, rowIndex, -1, null, null);
        }

        static Action dungeonType(int typeIndex) {
            return new Action(ActionType.SELECT_DUNGEON_TYPE, -1, typeIndex, null, null);
        }

        static Action control(int rowIndex, WaypointControl control) {
            return new Action(ActionType.TOGGLE_WAYPOINT_CONTROL, rowIndex, -1, control, null);
        }

        static Action style(int rowIndex, SubwaypointStyle style) {
            return new Action(ActionType.TOGGLE_SUBWAYPOINT_STYLE, rowIndex, -1, null, style);
        }

        boolean handledBeforeWidgets() {
            return type != ActionType.NONE;
        }
    }

    record Pointer(double x, double y, int button, boolean shiftDown, boolean doubleClick) {
    }

    record State(boolean dungeonPickerOpen, int selectedIndex) {
    }

    interface Geometry {
        int dungeonPickerTypeAt(double x, double y);

        boolean dungeonPickerAnchorAt(double x, double y);

        boolean insideDungeonPicker(double x, double y);

        boolean overRouteScrollbar(double x, double y);

        int rowIndexAt(double x, double y);

        int dungeonTypeButtonIndexAt(double x, double y);

        /** The selected row's toggle under the point, or null. */
        WaypointControl waypointControlAt(double x, double y);

        /** The selected subwaypoint's look toggle under the point, or null. */
        SubwaypointStyle subwaypointStyleAt(double x, double y);

        int swatchIndexAt(double x, double y);

        boolean lockedColorAt(int rowIndex);
    }

    static Action beforeWidgets(Pointer pointer, State state, Geometry geometry) {
        if (pointer == null || state == null || geometry == null) return Action.NONE;

        if (state.dungeonPickerOpen()) {
            return dungeonPickerAction(pointer, geometry);
        }
        if (pointer.button() == MOUSE_BUTTON_LEFT
                && geometry.overRouteScrollbar(pointer.x(), pointer.y())) {
            return Action.of(ActionType.BEGIN_ROUTE_SCROLLBAR_DRAG);
        }

        int rowIndex = geometry.rowIndexAt(pointer.x(), pointer.y());
        if (rowIndex >= 0 && pointer.button() == MOUSE_BUTTON_MIDDLE) {
            return Action.row(ActionType.TOGGLE_DISABLED, rowIndex);
        }
        if (rowIndex >= 0 && pointer.button() == MOUSE_BUTTON_RIGHT) {
            return Action.row(pointer.shiftDown()
                    ? ActionType.TOGGLE_SUBWAYPOINT : ActionType.OPEN_CONTEXT_MENU, rowIndex);
        }
        if (pointer.button() != MOUSE_BUTTON_LEFT) return Action.NONE;

        int dungeonTypeIndex = geometry.dungeonTypeButtonIndexAt(pointer.x(), pointer.y());
        if (dungeonTypeIndex >= 0) {
            return Action.row(ActionType.OPEN_DUNGEON_TYPE_PICKER, dungeonTypeIndex);
        }

        WaypointControl control = geometry.waypointControlAt(pointer.x(), pointer.y());
        if (control != null) return Action.control(rowIndex, control);

        SubwaypointStyle style = geometry.subwaypointStyleAt(pointer.x(), pointer.y());
        if (style != null) return Action.style(rowIndex, style);

        int swatchIndex = geometry.swatchIndexAt(pointer.x(), pointer.y());
        if (pointer.shiftDown() && rowIndex >= 0 && swatchIndex < 0) {
            return Action.row(ActionType.REPOSITION, rowIndex);
        }
        if (swatchIndex >= 0) {
            return Action.row(pointer.shiftDown() && geometry.lockedColorAt(swatchIndex)
                    ? ActionType.UNLOCK_COLOR : ActionType.EDIT_COLOR, swatchIndex);
        }
        return Action.NONE;
    }

    static Action afterWidgets(Pointer pointer, State state, Geometry geometry) {
        if (pointer == null || state == null || geometry == null
                || pointer.button() != MOUSE_BUTTON_LEFT) {
            return Action.NONE;
        }
        int rowIndex = geometry.rowIndexAt(pointer.x(), pointer.y());
        if (rowIndex < 0) return Action.NONE;
        boolean rename = pointer.doubleClick() && rowIndex == state.selectedIndex();
        return Action.row(rename ? ActionType.RENAME : ActionType.SELECT, rowIndex);
    }

    private static Action dungeonPickerAction(Pointer pointer, Geometry geometry) {
        if (pointer.button() == MOUSE_BUTTON_LEFT) {
            int typeIndex = geometry.dungeonPickerTypeAt(pointer.x(), pointer.y());
            if (typeIndex >= 0) return Action.dungeonType(typeIndex);
            if (geometry.dungeonPickerAnchorAt(pointer.x(), pointer.y())) {
                return Action.of(ActionType.CLOSE_DUNGEON_PICKER_WITH_SOUND);
            }
        }
        return geometry.insideDungeonPicker(pointer.x(), pointer.y())
                ? Action.of(ActionType.CONSUME)
                : Action.of(ActionType.CLOSE_DUNGEON_PICKER);
    }
}
