package com.babbur.waypointer.render;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * One waypoint per distinct per-point style of a route, in route order; {@code null} stands for
 * the points without a style of their own, which resolve to the route's style. A point resolves
 * the same as any other point with the same style override, so a question about every point's
 * style ("does any point draw a beam?") only needs these. Rebuilt when the route's points change.
 */
public final class PointStyleIndex {

    private record Entry(long content, List<Waypoint> all, List<Waypoint> withoutDepthCheck) {}

    private static final Map<WaypointGroup, Entry> ENTRIES = new WeakHashMap<>();

    private PointStyleIndex() {}

    /** A representative of each distinct point style ({@code null}: the route's own style). */
    public static List<Waypoint> representatives(WaypointGroup group) {
        return entry(group).all();
    }

    /** As {@link #representatives}, among points without the depth-checked flag only. */
    static List<Waypoint> representativesWithoutDepthCheck(WaypointGroup group) {
        return entry(group).withoutDepthCheck();
    }

    private static Entry entry(WaypointGroup group) {
        long content = group.contentVersion();
        Entry cached = ENTRIES.get(group);
        if (cached != null && cached.content() == content) return cached;
        List<Waypoint> all = new ArrayList<>(2);
        List<Waypoint> withoutDepthCheck = new ArrayList<>(2);
        Set<WaypointStyle> seen = new HashSet<>();
        Set<WaypointStyle> seenWithoutDepthCheck = new HashSet<>();
        for (Waypoint waypoint : group.waypoints()) {
            WaypointStyle style = waypoint.styleOverride();
            Waypoint representative = style.isEmpty() ? null : waypoint;
            if (seen.add(style)) all.add(representative);
            if (!waypoint.hasFlag(Waypoint.FLAG_DEPTH_CHECKED) && seenWithoutDepthCheck.add(style)) {
                withoutDepthCheck.add(representative);
            }
        }
        Entry entry = new Entry(content, Collections.unmodifiableList(all),
                Collections.unmodifiableList(withoutDepthCheck));
        ENTRIES.put(group, entry);
        return entry;
    }
}
