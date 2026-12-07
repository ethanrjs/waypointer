package com.babbur.waypointer.screen;

import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.dungeon.DungeonWaypointType;
import com.babbur.waypointer.i18n.LocalizedNumberFormatter;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class GroupEditPolicy {

    /** Separator between the parts of a row's control summary. */
    static final String SUMMARY_SEPARATOR = " \u00b7 ";

    /**
     * The per-waypoint toggles shown on the selected row, numbered right to left from the
     * depth check. Skip triggers only exist on dungeon-step routes.
     */
    enum WaypointControl {
        DEPTH_CHECK(Waypoint.FLAG_DEPTH_CHECKED, false, 0, Icons.Icon.DEPTH_CHECK,
                "waypointer.screen.group_edit.control.los.tooltip"),
        MINE_SKIP(Waypoint.FLAG_SKIP_ON_MINE, true, 1, Icons.Icon.SKIP_MINE,
                "waypointer.screen.group_edit.control.mine.tooltip"),
        INTERACT_SKIP(Waypoint.FLAG_SKIP_ON_INTERACT, true, 2, Icons.Icon.SKIP_INTERACT,
                "waypointer.screen.group_edit.control.interact.tooltip"),
        STAND_SKIP(Waypoint.FLAG_SKIP_ON_STAND, true, 3, Icons.Icon.SKIP_STAND,
                "waypointer.screen.group_edit.control.stand.tooltip");

        final int flag;
        final boolean dungeonOnly;
        final int slotFromRight;
        final Icons.Icon icon;
        final String tooltipKey;

        WaypointControl(int flag, boolean dungeonOnly, int slotFromRight, Icons.Icon icon, String tooltipKey) {
            this.flag = flag;
            this.dungeonOnly = dungeonOnly;
            this.slotFromRight = slotFromRight;
            this.icon = icon;
            this.tooltipKey = tooltipKey;
        }

        boolean availableFor(boolean dungeonControls) {
            return dungeonControls || !dungeonOnly;
        }

        /** The flag this control toggles, or 0 when it does not apply to the route. */
        int flagFor(boolean dungeonControls) {
            return availableFor(dungeonControls) ? flag : 0;
        }
    }

    /** The subwaypoint look toggles, left to right. */
    enum SubwaypointStyle {
        SMALL(Waypoint.FLAG_SMALL_SUBWAYPOINT, Icons.Icon.SUB_SMALL,
                "waypointer.screen.group_edit.control.subwaypoint.tiny"),
        FILLED(Waypoint.FLAG_FILLED_SUBWAYPOINT, Icons.Icon.SUB_FILLED,
                "waypointer.screen.group_edit.control.subwaypoint.filled"),
        HIDE_AFTER_PARENT(Waypoint.FLAG_HIDE_SUBWAYPOINT_WHEN_PARENT_REACHED, Icons.Icon.SUB_HIDE_AFTER_PARENT,
                "waypointer.screen.group_edit.control.subwaypoint.hide_after_parent");

        final int flag;
        final Icons.Icon icon;
        final String tooltipKey;

        SubwaypointStyle(int flag, Icons.Icon icon, String tooltipKey) {
            this.flag = flag;
            this.icon = icon;
            this.tooltipKey = tooltipKey;
        }
    }

    private static final List<Component> ROUTE_INFO_LABELS = List.of(
            Component.translatable(
                    "waypointer.screen.group_edit.info.click.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.double_click_selected.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.right_click.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.middle_click.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.shift_left_click.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.shift_right_click.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.color_swatch.label"),
            Component.literal("{distance}"),
            Component.literal("{index}"),
            Component.literal("{total}"),
            Component.literal("{route}"));
    private static final List<Component> ROUTE_INFO_DESCRIPTIONS = List.of(
            Component.translatable(
                    "waypointer.screen.group_edit.info.click.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.double_click_selected.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.right_click.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.middle_click.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.shift_left_click.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.shift_right_click.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.color_swatch.description"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.placeholder.distance"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.placeholder.index"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.placeholder.total"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.placeholder.route"));
    private static final List<Component> DUNGEON_ROUTE_INFO_LABELS = List.of(
            Component.translatable(
                    "waypointer.screen.group_edit.info.dungeon.types.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.dungeon.no_trigger.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.dungeon.stand.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.dungeon.interact.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.dungeon.mine.label"),
            Component.translatable(
                    "waypointer.screen.group_edit.info.dungeon.skip_ahead.label"));
    private GroupEditPolicy() {}

    static RouteColorMode routeColorMode(WaypointGroup.GradientMode mode, boolean paintActive) {
        if (paintActive) return RouteColorMode.PAINT;
        if (mode == WaypointGroup.GradientMode.AUTO) return RouteColorMode.GRADIENT;
        if (mode == WaypointGroup.GradientMode.STATIC) return RouteColorMode.ONE;
        return RouteColorMode.COLOR;
    }

    static RouteColorMode nextColorMode(RouteColorMode mode) {
        return switch (mode == null ? RouteColorMode.COLOR : mode) {
            case COLOR -> RouteColorMode.GRADIENT;
            case GRADIENT -> RouteColorMode.ONE;
            case ONE -> RouteColorMode.PAINT;
            case PAINT -> RouteColorMode.COLOR;
        };
    }

    static String colorModeName(RouteColorMode mode) {
        String name = (mode == null ? RouteColorMode.COLOR : mode).name();
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    static List<String> routeInfoLabels(boolean dungeonRoomGroup) {
        return localizedInfo(ROUTE_INFO_LABELS, DUNGEON_ROUTE_INFO_LABELS, dungeonRoomGroup);
    }

    static List<String> routeInfoDescriptions(boolean dungeonRoomGroup) {
        return localizedInfo(
                ROUTE_INFO_DESCRIPTIONS, dungeonRouteInfoDescriptions(), dungeonRoomGroup);
    }

    private static List<Component> dungeonRouteInfoDescriptions() {
        return List.of(
                Component.translatable(
                        "waypointer.screen.group_edit.info.dungeon.types.description"),
                Component.translatable(
                        "waypointer.screen.group_edit.info.dungeon.no_trigger.description"),
                Component.translatable(
                        "waypointer.screen.group_edit.info.dungeon.stand.description",
                        LocalizedNumberFormatter.active().oneDecimal(0.5)),
                Component.translatable(
                        "waypointer.screen.group_edit.info.dungeon.interact.description"),
                Component.translatable(
                        "waypointer.screen.group_edit.info.dungeon.mine.description"),
                Component.translatable(
                        "waypointer.screen.group_edit.info.dungeon.skip_ahead.description"));
    }

    static List<ConnectorSegment> connectorSegments(WaypointGroup group) {
        return group == null ? List.of() : connectorSegments(group, 0, group.size() - 1);
    }

    /**
     * The segments that touch rows {@code firstRow..lastRow}, in the order of the whole list: the
     * spine first, then the branches. The list draws from this, so a long route costs what is on
     * screen, not its length.
     */
    static List<ConnectorSegment> connectorSegments(WaypointGroup group, int firstRow, int lastRow) {
        if (group == null || group.size() < 2) return List.of();
        int lastIndex = group.size() - 1;
        int from = Math.max(0, firstRow);
        int to = Math.min(lastIndex, lastRow);
        if (from > to) return List.of();
        // The spine piece that arrives at the first row starts at the main waypoint above it.
        int start = Math.max(0, from - 1);
        while (start > 0 && group.isSubwaypoint(start)) start--;
        List<ConnectorSegment> segments = new ArrayList<>();
        List<ConnectorSegment> branches = new ArrayList<>();
        int previousMain = -1;
        boolean reachedEnd = true;
        for (int i = start; i <= lastIndex; i++) {
            if (group.isSubwaypoint(i)) continue;
            if (previousMain >= 0) {
                int previousColor = group.get(previousMain).color();
                int nextColor = group.get(i).color();
                segments.add(new ConnectorSegment(false, previousMain, i,
                        previousColor, nextColor));
                int span = i - previousMain;
                for (int child = previousMain + 1; child < i; child++) {
                    double t = (child - previousMain) / (double) span;
                    branches.add(new ConnectorSegment(true, child, child,
                            interpolateRgb(previousColor, nextColor, t),
                            group.get(child).color()));
                }
            }
            previousMain = i;
            if (i > to) {
                // Every later piece starts below the last row.
                reachedEnd = false;
                break;
            }
        }
        if (reachedEnd && previousMain >= 0 && previousMain < lastIndex) {
            int spineColor = group.get(previousMain).color();
            segments.add(new ConnectorSegment(false, previousMain, lastIndex,
                    spineColor, spineColor));
            for (int child = previousMain + 1; child <= lastIndex; child++) {
                branches.add(new ConnectorSegment(true, child, child,
                        spineColor, group.get(child).color()));
            }
        }
        segments.addAll(branches);
        return List.copyOf(segments);
    }

    static int interpolateRgb(int color1, int color2, double t) {
        int r1 = (color1 >> 16) & 0xFF;
        int g1 = (color1 >> 8) & 0xFF;
        int b1 = color1 & 0xFF;
        int r2 = (color2 >> 16) & 0xFF;
        int g2 = (color2 >> 8) & 0xFF;
        int b2 = color2 & 0xFF;
        int r = (int) Math.round(r1 + (r2 - r1) * t);
        int green = (int) Math.round(g1 + (g2 - g1) * t);
        int b = (int) Math.round(b1 + (b2 - b1) * t);
        return (r << 16) | (green << 8) | b;
    }

    static boolean isWaypointRowVisuallyActive(WaypointGroup group, int index) {
        if (group == null || index < 0 || index >= group.size()) return false;
        if (group.isWaypointDisabled(index)) return false;
        if (group.loadMode() == WaypointGroup.LoadMode.STATIC) return true;
        int currentIndex = group.currentIndex();
        int activeParent = group.activeSubwaypointParentIndex();
        if (group.isSubwaypoint(index)) {
            if (index == currentIndex) return true;
            int parent = group.parentMainIndex(index);
            return parent == activeParent || parent == currentIndex;
        }
        return index == currentIndex || index == activeParent;
    }

    static String waypointControlSummary(
            Waypoint waypoint, boolean subwaypoint, boolean dungeonRoomGroup) {
        if (waypoint == null) return "";
        List<String> active = new ArrayList<>();
        if (dungeonRoomGroup) {
            active.addAll(DungeonWaypointType.activeTypes(waypoint).stream()
                    .map(GroupEditPolicy::dungeonWaypointTypeLabel)
                    .toList());
        }
        if (subwaypoint && waypoint.hasFlag(Waypoint.FLAG_SMALL_SUBWAYPOINT)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.subwaypoint.tiny").getString());
        }
        if (subwaypoint && waypoint.hasFlag(Waypoint.FLAG_FILLED_SUBWAYPOINT)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.subwaypoint.filled").getString());
        }
        if (subwaypoint && waypoint.hasFlag(Waypoint.FLAG_HIDE_SUBWAYPOINT_WHEN_PARENT_REACHED)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.subwaypoint.hide").getString());
        }
        if (dungeonRoomGroup && waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_STAND)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.stand.label").getString());
        }
        if (dungeonRoomGroup && waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_INTERACT)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.interact.label").getString());
        }
        if (dungeonRoomGroup && waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_MINE)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.mine.label").getString());
        }
        if (waypoint.hasFlag(Waypoint.FLAG_DEPTH_CHECKED)) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.los.label").getString());
        }
        if (WaypointStyles.setCount(waypoint.styleOverride()) > 0) {
            active.add(Component.translatable(
                    "waypointer.screen.group_edit.control.own_look").getString());
        }
        return String.join(SUMMARY_SEPARATOR, active);
    }

    static boolean shouldShowWaypointControls(int rowIndex, int selectedIndex) {
        return rowIndex >= 0 && rowIndex == selectedIndex;
    }

    static String dungeonWaypointTypeLabel(DungeonWaypointType type) {
        if (type == null) return "";
        return switch (type) {
            case SECRET -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.secret").getString();
            case ETHERWARP -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.etherwarp").getString();
            case DUNGEONBREAKER -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.dungeonbreaker").getString();
            case SUPERBOOM -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.superboom").getString();
            case PEARL -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.pearl").getString();
            case PEARL_TARGET -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.pearl_target").getString();
            case ITEM -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.item").getString();
            case BAT -> Component.translatable(
                    "waypointer.dungeon.waypoint_type.bat").getString();
        };
    }

    static int selectedIndexAfterRemoval(int removedIndex, int sizeAfterRemoval) {
        if (removedIndex < 0 || sizeAfterRemoval <= 0) return -1;
        return Math.min(removedIndex, sizeAfterRemoval - 1);
    }

    static int moveWaypointSelection(WaypointGroup group, int selectedIndex, int delta) {
        if (group == null || selectedIndex < 0 || selectedIndex >= group.size()) {
            return selectedIndex;
        }
        return group.moveBy(selectedIndex, delta);
    }

    static int waypointDropSlot(WaypointGroup group, int from, int slot) {
        if (group == null || from < 0 || from >= group.size() || slot < 0 || slot > group.size()) return -1;
        if (group.isSubwaypoint(from)) {
            int parent = group.parentMainIndex(from);
            return slot > parent && slot <= group.childEndExclusive(parent) ? slot : -1;
        }
        if (slot < group.size() && group.isSubwaypoint(slot)) {
            int parent = group.parentMainIndex(slot);
            int end = group.childEndExclusive(parent);
            return slot - parent < end - slot ? parent : end;
        }
        return slot;
    }

    static int dropWaypointSelection(WaypointGroup group, int from, int slot) {
        slot = waypointDropSlot(group, from, slot);
        if (slot < 0) return from;
        int end = group.isSubwaypoint(from) ? from + 1 : group.childEndExclusive(from);
        if (slot >= from && slot <= end) return from;
        group.move(from, slot < from ? slot : slot - 1);
        return slot < from ? slot : slot - (end - from);
    }

    static String publishNameChangeIfNeeded(
            ActiveGroupManager manager, WaypointGroup group, String lastPublishedName) {
        String currentName = group.name();
        if (!currentName.equals(lastPublishedName)) manager.fireDataChanged();
        return currentName;
    }

    private static List<String> localizedInfo(
            List<Component> base, List<Component> dungeon, boolean dungeonRoomGroup) {
        List<String> result = new ArrayList<>(base.size() + (dungeonRoomGroup ? dungeon.size() : 0));
        base.stream().map(Component::getString).forEach(result::add);
        if (dungeonRoomGroup) dungeon.stream().map(Component::getString).forEach(result::add);
        return List.copyOf(result);
    }

    enum RouteColorMode { COLOR, GRADIENT, ONE, PAINT }

    record ConnectorSegment(boolean horizontal, int fromIndex, int toIndex,
                            int color1, int color2) {}
}
