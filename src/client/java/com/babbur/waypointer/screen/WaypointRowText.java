package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import net.minecraft.client.gui.Font;

import static com.babbur.waypointer.screen.GroupEditGeometry.SUBWAYPOINT_INDENT;
import static com.babbur.waypointer.screen.GroupEditGeometry.SWATCH_LEFT;
import static com.babbur.waypointer.screen.GroupEditGeometry.SWATCH_SIZE;
import static com.babbur.waypointer.screen.GroupEditGeometry.SWATCH_TEXT_GAP;
import static com.babbur.waypointer.screen.ui.Theme.GAP;

/**
 * The route editor's per-row text (ordinal, "(x, y, z)") and the width of the ordinal column.
 * Formatting numbers builds a {@code NumberFormat} each time, so the strings are kept until the
 * route's content or the game language changes instead of being rebuilt for every row every frame.
 */
final class WaypointRowText {

    private final WaypointGroup group;
    private final Font font;
    private boolean valid;
    private long version;
    private LocalizedNumberFormatter numbers;
    private String[] coordinates = new String[0];
    private String[] ordinals = new String[0];
    private int coordinateColumnOffset;

    WaypointRowText(WaypointGroup group, Font font) {
        this.group = group;
        this.font = font;
    }

    LocalizedNumberFormatter numbers() {
        refresh();
        return numbers;
    }

    /** "(x, y, z)" in the game language's digits. */
    String coordinates(int index) {
        refresh();
        if (index < 0 || index >= coordinates.length) return "";
        if (coordinates[index] == null) coordinates[index] = coordinateLabel(group.get(index), numbers);
        return coordinates[index];
    }

    /** "#3" or "#3.2" in the game language's digits. */
    String ordinal(int index) {
        refresh();
        if (index < 0 || index >= ordinals.length) return "";
        if (ordinals[index] == null) ordinals[index] = numbers.waypointOrdinal(group.displayIndexLabel(index));
        return ordinals[index];
    }

    /** Distance from a row's left edge to its coordinate column, wide enough for every ordinal. */
    int coordinateColumnOffset() {
        refresh();
        return coordinateColumnOffset;
    }

    static String coordinateLabel(Waypoint waypoint, LocalizedNumberFormatter numbers) {
        return "(" + numbers.integer(waypoint.x()) + ", "
                + numbers.integer(waypoint.y()) + ", "
                + numbers.integer(waypoint.z()) + ")";
    }

    private void refresh() {
        LocalizedNumberFormatter active = LocalizedNumberFormatter.active();
        long current = group.contentVersion();
        if (valid && current == version && active == numbers && coordinates.length == group.size()) return;
        valid = true;
        version = current;
        numbers = active;
        coordinates = new String[group.size()];
        ordinals = new String[group.size()];
        coordinateColumnOffset = measureCoordinateColumnOffset();
    }

    private int measureCoordinateColumnOffset() {
        int widest = 0;
        int main = 0;
        int child = 0;
        for (int i = 0; i < group.size(); i++) {
            boolean subwaypoint = group.isSubwaypoint(i);
            if (subwaypoint) {
                child++;
            } else {
                main++;
                child = 0;
            }
            String label = "#" + main + (subwaypoint ? "." + child : "");
            int indent = subwaypoint ? SUBWAYPOINT_INDENT : 0;
            widest = Math.max(widest, indent + font.width(numbers.waypointOrdinal(label)));
        }
        return SWATCH_LEFT + SWATCH_SIZE + SWATCH_TEXT_GAP + widest + GAP;
    }
}
