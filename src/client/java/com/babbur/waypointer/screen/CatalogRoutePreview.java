package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogRoutePreviewData;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.render.RenderHelpers;
import com.babbur.waypointer.screen.ui.Rect;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

import static com.babbur.waypointer.screen.ui.Theme.BORDER;
import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static com.babbur.waypointer.screen.ui.Theme.TEXT;
import static com.babbur.waypointer.screen.ui.Theme.TEXT_MUTED;

final class CatalogRoutePreview {

    private static final double LINE_WIDTH = 1.25;
    private static final int MAP_PAD = 8;

    record Point(int x, int y, int z, int color, boolean subwaypoint, String label, String name) {}

    private final List<List<Point>> paths;
    private final boolean roomPack;
    private final int roomCount;
    private final int waypointCount;
    private final int minX, maxX, minY, maxY, minZ, maxZ;

    private Projection projection;

    private CatalogRoutePreview(List<List<Point>> paths, boolean roomPack, int roomCount) {
        this.paths = paths;
        this.roomPack = roomPack;
        this.roomCount = roomCount;
        int count = 0;
        int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE;
        int z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
        for (List<Point> path : paths) {
            for (Point point : path) {
                count++;
                x0 = Math.min(x0, point.x());
                x1 = Math.max(x1, point.x());
                y0 = Math.min(y0, point.y());
                y1 = Math.max(y1, point.y());
                z0 = Math.min(z0, point.z());
                z1 = Math.max(z1, point.z());
            }
        }
        this.waypointCount = count;
        this.minX = x0;
        this.maxX = x1;
        this.minY = y0;
        this.maxY = y1;
        this.minZ = z0;
        this.maxZ = z1;
    }

    static CatalogRoutePreview of(List<WaypointGroup> groups) {
        List<List<Point>> paths = new ArrayList<>();
        boolean roomPack = false;
        for (WaypointGroup group : groups) {
            roomPack |= group.routeKind() == WaypointGroup.RouteKind.DUNGEON;
            List<Point> path = new ArrayList<>(group.size());
            for (int i = 0; i < group.size(); i++) {
                Waypoint waypoint = group.get(i);
                path.add(new Point(waypoint.x(), waypoint.y(), waypoint.z(),
                        0xFF000000 | waypoint.color(), group.isSubwaypoint(i),
                        group.displayIndexLabel(i), waypoint.name()));
            }
            if (!path.isEmpty()) paths.add(List.copyOf(path));
        }
        return new CatalogRoutePreview(List.copyOf(paths), roomPack && groups.size() > 1, groups.size());
    }

    static CatalogRoutePreview of(CatalogRoutePreviewData data) {
        List<List<Point>> paths = new ArrayList<>();
        boolean roomPack = false;
        for (var group : data.groups()) {
            roomPack |= group.dungeon();
            List<Point> path = new ArrayList<>(group.points().size());
            int main = 0;
            int child = 0;
            for (var point : group.points()) {
                if (point.subwaypoint() && main > 0) child++;
                else {
                    main++;
                    child = 0;
                }
                String label = data.truncated() ? "" : "#" + main + (child > 0 ? "." + child : "");
                path.add(new Point(point.x(), point.y(), point.z(), 0xFF000000 | point.rgb(),
                        point.subwaypoint(), label, ""));
            }
            if (!path.isEmpty()) paths.add(List.copyOf(path));
        }
        return new CatalogRoutePreview(List.copyOf(paths), roomPack && data.groups().size() > 1, data.groups().size());
    }

    boolean isEmpty() {
        return waypointCount == 0;
    }

    int spanX() { return isEmpty() ? 0 : maxX - minX + 1; }

    int spanZ() { return isEmpty() ? 0 : maxZ - minZ + 1; }

    /** Screen-space geometry for one map size and GUI scale, so a frame only draws. */
    private record Projection(int x1, int y1, int x2, int y2, double guiScale,
                              double[][] xs, double[][] ys, int[][] segmentEnds, int[][] dots, String extent) {
        boolean matches(int x1, int y1, int x2, int y2, double guiScale) {
            return this.x1 == x1 && this.y1 == y1 && this.x2 == x2 && this.y2 == y2 && this.guiScale == guiScale;
        }
    }

    private Projection project(int x1, int y1, int x2, int y2, double guiScale) {
        Projection cached = projection;
        if (cached != null && cached.matches(x1, y1, x2, y2, guiScale)) return cached;
        double spanX = Math.max(1, maxX - minX);
        double spanZ = Math.max(1, maxZ - minZ);
        double scale = Math.min((x2 - x1 - MAP_PAD * 2) / spanX, (y2 - y1 - MAP_PAD * 2 - 10) / spanZ);
        scale = Math.min(scale, 6.0);
        double centerX = (x1 + x2) / 2.0;
        double centerY = (y1 + y2 - 10) / 2.0;
        double midX = (minX + maxX) / 2.0;
        double midZ = (minZ + maxZ) / 2.0;
        int count = paths.size();
        double[][] xs = new double[count][];
        double[][] ys = new double[count][];
        int[][] segmentEnds = new int[count][];
        int[][] dots = new int[count][];
        for (int p = 0; p < count; p++) {
            List<Point> path = paths.get(p);
            double[] px = new double[path.size()];
            double[] py = new double[path.size()];
            for (int i = 0; i < path.size(); i++) {
                px[i] = centerX + (path.get(i).x() - midX) * scale;
                py[i] = centerY + (path.get(i).z() - midZ) * scale;
            }
            // A segment is drawn from the last drawn point; sub-pixel moves are skipped except the last.
            IntArrayList ends = new IntArrayList();
            int from = 0;
            for (int i = 1; i < path.size(); i++) {
                boolean last = i == path.size() - 1;
                double moved = Math.max(Math.abs(px[i] - px[from]), Math.abs(py[i] - py[from])) * guiScale;
                if (moved < 1.0 && !last) continue;
                ends.add(i);
                from = i;
            }
            // One dot per device pixel; drawn back to front so the first point stays on top.
            LongOpenHashSet seen = new LongOpenHashSet();
            IntArrayList shown = new IntArrayList();
            for (int i = 0; i < path.size(); i++) {
                long pixel = (Math.round(px[i] * guiScale) << 32) ^ (Math.round(py[i] * guiScale) & 0xFFFFFFFFL);
                if (seen.add(pixel)) shown.add(i);
            }
            xs[p] = px;
            ys[p] = py;
            segmentEnds[p] = ends.toIntArray();
            dots[p] = shown.toIntArray();
        }
        String extent = Component.translatable("waypointer.screen.route_catalog.preview.extent",
                spanX(), spanZ()).getString();
        if (maxY > minY) {
            extent += "  ·  " + Component.translatable("waypointer.screen.route_catalog.preview.height",
                    minY, maxY).getString();
        }
        projection = new Projection(x1, y1, x2, y2, guiScale, xs, ys, segmentEnds, dots, extent);
        return projection;
    }

    Point render(GuiGraphicsExtractor g, Font font, int x1, int y1, int x2, int y2, int mouseX, int mouseY) {
        g.nextStratum();
        int[] elements = {0};
        g.fill(x1, y1, x2, y2, 0x40000000);
        outline(g, x1, y1, x2, y2, BORDER);
        if (roomPack || isEmpty()) {
            Component summary = roomPack
                    ? Component.translatable("waypointer.screen.route_catalog.preview.rooms",
                            roomCount, waypointCount)
                    : Component.translatable("waypointer.screen.route_catalog.preview.empty");
            String text = font.plainSubstrByWidth(summary.getString(), Math.max(10, x2 - x1 - GAP * 2));
            g.text(font, text, (x1 + x2 - font.width(text)) / 2, (y1 + y2) / 2 - 4, TEXT_MUTED, false);
            return null;
        }
        drawGrid(g, x1, y1, x2, y2);

        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        Projection geometry = project(x1, y1, x2, y2, guiScale);
        Point hovered = null;
        double hoveredDistance = 26;
        double hoveredX = 0, hoveredY = 0;
        // Points are clipped to the map, so only a pointer on the map can be near one.
        boolean pointerOnMap = Rect.containsEdges(x1 + 1, y1 + 1, x2 - 1, y2 - 1, mouseX, mouseY);
        g.enableScissor(x1 + 1, y1 + 1, x2 - 1, y2 - 1);
        for (int p = 0; p < paths.size(); p++) {
            List<Point> path = paths.get(p);
            double[] xs = geometry.xs()[p];
            double[] ys = geometry.ys()[p];
            int from = 0;
            for (int end : geometry.segmentEnds()[p]) {
                RenderHelpers.drawScreenLine(g, xs[from], ys[from], xs[end], ys[end],
                        (path.get(from).color() & 0xFFFFFF) | 0xB0000000, LINE_WIDTH * guiScale, true);
                countElement(g, elements);
                from = end;
            }
            for (int i = 0; pointerOnMap && i < xs.length; i++) {
                double dx = mouseX - xs[i];
                double dy = mouseY - ys[i];
                if (dx * dx + dy * dy < hoveredDistance) {
                    hoveredDistance = dx * dx + dy * dy;
                    hovered = path.get(i);
                    hoveredX = xs[i];
                    hoveredY = ys[i];
                }
            }
            int[] dots = geometry.dots()[p];
            for (int k = dots.length - 1; k >= 0; k--) {
                int i = dots[k];
                dot(g, xs[i], ys[i], path.get(i), i == 0, guiScale);
                countElement(g, elements);
            }
        }
        if (hovered != null) {
            square(g, hoveredX, hoveredY, 7, TEXT, guiScale);
            square(g, hoveredX, hoveredY, 5, hovered.color(), guiScale);
        }
        g.disableScissor();

        g.text(font, font.plainSubstrByWidth(geometry.extent(), x2 - x1 - MAP_PAD), x1 + 4, y2 - 11, TEXT_MUTED, false);
        String north = "N";
        g.text(font, north, x2 - 4 - font.width(north), y1 + 4, TEXT_MUTED, false);
        return hovered;
    }

    private static void countElement(GuiGraphicsExtractor g, int[] elements) {
        if (++elements[0] % 32 == 0) g.nextStratum();
    }

    private static void dot(GuiGraphicsExtractor g, double x, double y, Point point, boolean first, double guiScale) {
        if (point.subwaypoint()) {
            square(g, x, y, 3, 0xE0101216, guiScale);
            square(g, x, y, 1.5, point.color(), guiScale);
            return;
        }
        square(g, x, y, 5, first ? TEXT : 0xE0101216, guiScale);
        square(g, x, y, 3, point.color(), guiScale);
    }

    private static void square(GuiGraphicsExtractor g, double x, double y, double side, int argb, double guiScale) {
        int pixels = Math.max(1, (int) Math.round(side * guiScale));
        double left = Math.round(x * guiScale - pixels / 2.0) / guiScale;
        double top = Math.round(y * guiScale - pixels / 2.0) / guiScale;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) left, (float) top);
        pose.scale((float) (1 / guiScale), (float) (1 / guiScale));
        g.fill(0, 0, pixels, pixels, argb);
        pose.popMatrix();
    }

    /**
     * The map's frame and grid with an icon and one line in place of the route, while it loads
     * or when the catalog has no preview for it.
     */
    static void drawPlaceholder(GuiGraphicsExtractor g, Font font, int x1, int y1, int x2, int y2, boolean failed) {
        GuiTokens.drawPlaceholder(g, font, x1, y1, x2, y2, failed ? Icons.Icon.EYE_OFF : Icons.Icon.CLOCK,
                Component.translatable(failed
                        ? "waypointer.screen.route_catalog.preview.unavailable"
                        : "waypointer.screen.route_catalog.preview.loading"), TEXT_MUTED);
        drawGrid(g, x1, y1, x2, y2);
    }

    private static void drawGrid(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        int step = 16;
        for (int x = x1 + step; x < x2 - 1; x += step) g.fill(x, y1 + 1, x + 1, y2 - 1, 0x0CFFFFFF);
        for (int y = y1 + step; y < y2 - 1; y += step) g.fill(x1 + 1, y, x2 - 1, y + 1, 0x0CFFFFFF);
    }

    private static void outline(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1, y1, x2, y1 + 1, color);
        g.fill(x1, y2 - 1, x2, y2, color);
        g.fill(x1, y1, x1 + 1, y2, color);
        g.fill(x2 - 1, y1, x2, y2, color);
    }

    static List<Component> tooltip(Point point) {
        List<Component> lines = new ArrayList<>();
        String heading = (point.label() + "  " + (point.name() == null ? "" : point.name())).trim();
        if (!heading.isEmpty()) lines.add(Component.literal(heading));
        lines.add(Component.literal(Waypoint.coordinatesText(point.x(), point.y(), point.z())).withStyle(
                heading.isEmpty() ? ChatFormatting.WHITE : ChatFormatting.GRAY));
        return lines;
    }
}
