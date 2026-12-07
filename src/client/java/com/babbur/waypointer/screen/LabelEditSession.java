package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;

import java.util.List;

/**
 * Which waypoint the inline name editor is renaming. It remembers the waypoint itself, not just
 * its row, so removing or moving rows while the editor is open can never rename a neighbour.
 */
record LabelEditSession(int startIndex, Waypoint target) {

    static LabelEditSession begin(WaypointGroup group, int index) {
        if (group == null || index < 0 || index >= group.size()) return null;
        return new LabelEditSession(index, group.get(index));
    }

    /**
     * The row the edited waypoint is on now, or -1 when it is gone. A waypoint rewritten in place
     * (recoloured, flags toggled) keeps its row as long as it still stands on the same block.
     */
    int indexIn(WaypointGroup group) {
        if (group == null) return -1;
        if (startIndex >= 0 && startIndex < group.size() && group.get(startIndex) == target) return startIndex;
        List<Waypoint> waypoints = group.waypoints();
        for (int i = 0; i < waypoints.size(); i++) {
            if (waypoints.get(i) == target) return i;
        }
        if (startIndex >= 0 && startIndex < group.size()) {
            Waypoint now = group.get(startIndex);
            if (now.x() == target.x() && now.y() == target.y() && now.z() == target.z()) return startIndex;
        }
        return -1;
    }
}
