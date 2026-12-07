package com.babbur.waypointer.render;

import com.babbur.waypointer.core.Waypoint;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

final class GroundPathfinder {

    private static final int DEFAULT_MAX_DISTANCE = 128;
    private static final int DEFAULT_MAX_EXPANSIONS = 2_000;
    static final int NO_DISTANCE_LIMIT = Integer.MAX_VALUE;
    private static final int SEARCH_PADDING = 12;
    private static final int SEARCH_VERTICAL_PADDING = 32;
    private static final int TARGET_SEARCH_RADIUS = 4;
    private static final double LINE_Y_OFFSET = 0.12D;
    private static final double LINE_SAMPLE_STEP = 0.45D;
    private static final int[][] NEIGHBORS = buildNeighbors();
    private static final double[] NEIGHBOR_COSTS = buildNeighborCosts();
    private static final byte UNKNOWN = 0;
    private static final byte WALKABLE = 1;
    private static final byte BLOCKED = 2;

    private GroundPathfinder() {
    }

    interface Grid {
        boolean walkable(int x, int y, int z);
    }

    enum FailureReason {
        NONE("path found"),
        INVALID_START_OR_GOAL("invalid start or goal"),
        INVALID_SEARCH_LIMITS("invalid pathfinding limits"),
        NO_PASSABLE_START("no passable start"),
        NO_PASSABLE_GOAL("no passable goal"),
        OUTSIDE_DISTANCE_LIMIT("outside pathfinding distance limit"),
        EXPANSION_LIMIT_EXHAUSTED("expansion limit exhausted"),
        NO_ROUTE_WITHIN_BOUNDS("no route within search bounds"),
        CALCULATION_FAILED("path calculation failed");

        private final String description;

        FailureReason(String description) {
            this.description = description;
        }

        String description() {
            return description;
        }
    }

    record Diagnostics(BlockPos rawStart, BlockPos rawGoal,
                       BlockPos resolvedStart, BlockPos resolvedGoal,
                       FailureReason reason, int expansions, int expansionLimit,
                       long computeTimeNanos) {
        boolean success() {
            return reason == FailureReason.NONE;
        }
    }

    record PathResult(List<Vec3> points, Diagnostics diagnostics) {
    }

    record GridPathResult(List<BlockPos> cells, Diagnostics diagnostics) {
    }

    static BlockPos floorPos(Vec3 pos) {
        if (pos == null) return null;
        return floorPos(pos.x, pos.y, pos.z);
    }

    static BlockPos floorPos(double x, double y, double z) {
        return new BlockPos(blockCoordinate(x), blockCoordinate(y), blockCoordinate(z));
    }

    static BlockPos targetBlock(Waypoint target) {
        return target == null ? null : new BlockPos(target.x(), target.y(), target.z());
    }

    static void moveLineStart(List<Vec3> points, Vec3 playerPos) {
        if (points == null || points.isEmpty() || playerPos == null) return;
        points.set(0, lineStart(playerPos));
    }

    static List<Vec3> findPath(ClientLevel level, Vec3 playerPos, Waypoint target) {
        return findPath(level, playerPos, target, DEFAULT_MAX_DISTANCE, DEFAULT_MAX_EXPANSIONS);
    }

    static List<Vec3> findPath(ClientLevel level, Vec3 playerPos, Waypoint target,
                               int maxDistance, int maxExpansions) {
        return findPath(level, playerPos, target, maxDistance, maxExpansions,
                SEARCH_PADDING, SEARCH_VERTICAL_PADDING);
    }

    static List<Vec3> findPath(ClientLevel level, Vec3 playerPos, Waypoint target,
                               int maxDistance, int maxExpansions,
                               int searchPadding, int searchVerticalPadding) {
        return findPathResult(level, playerPos, target, maxDistance, maxExpansions,
                searchPadding, searchVerticalPadding).points();
    }

    static PathResult findPathResult(ClientLevel level, Vec3 playerPos, Waypoint target,
                                     int maxDistance, int maxExpansions,
                                     int searchPadding, int searchVerticalPadding) {
        long startedAtNanos = System.nanoTime();
        BlockPos rawStart = floorPos(playerPos);
        BlockPos rawGoal = targetBlock(target);
        if (level == null || rawStart == null || rawGoal == null) {
            return emptyPathResult(rawStart, rawGoal, null, null,
                    FailureReason.INVALID_START_OR_GOAL, 0, maxExpansions, startedAtNanos);
        }
        if (maxDistance < 0 || maxExpansions <= 0) {
            return emptyPathResult(rawStart, rawGoal, null, null,
                    FailureReason.INVALID_SEARCH_LIMITS, 0, maxExpansions, startedAtNanos);
        }

        Grid grid = memoized(new LevelGrid(level));
        BlockPos start = nearestPassable(grid, rawStart, 1, 2);
        BlockPos goal = nearestPassable(grid, rawGoal, TARGET_SEARCH_RADIUS, TARGET_SEARCH_RADIUS);
        if (start == null) {
            return emptyPathResult(rawStart, rawGoal, null, goal,
                    FailureReason.NO_PASSABLE_START, 0, maxExpansions, startedAtNanos);
        }
        if (goal == null) {
            return emptyPathResult(rawStart, rawGoal, start, null,
                    FailureReason.NO_PASSABLE_GOAL, 0, maxExpansions, startedAtNanos);
        }

        GridPathResult search = findPathResult(grid, start, goal, maxDistance, maxExpansions,
                searchPadding, searchVerticalPadding);
        Diagnostics searchDiagnostics = search.diagnostics();
        Diagnostics diagnostics = diagnostics(
                rawStart,
                rawGoal,
                start,
                goal,
                searchDiagnostics.reason(),
                searchDiagnostics.expansions(),
                maxExpansions,
                startedAtNanos);
        if (search.cells().isEmpty()) return new PathResult(List.of(), diagnostics);
        return new PathResult(toLinePoints(playerPos, target, search.cells()), diagnostics);
    }

    static List<BlockPos> findPath(Grid grid, BlockPos start, BlockPos goal,
                                   int maxDistance, int maxExpansions) {
        return findPath(grid, start, goal, maxDistance, maxExpansions,
                SEARCH_PADDING, SEARCH_VERTICAL_PADDING);
    }

    static List<BlockPos> findPath(Grid grid, BlockPos start, BlockPos goal,
                                   int maxDistance, int maxExpansions,
                                   int searchPadding, int searchVerticalPadding) {
        return findPathResult(grid, start, goal, maxDistance, maxExpansions,
                searchPadding, searchVerticalPadding).cells();
    }

    static GridPathResult findPathResult(Grid grid, BlockPos start, BlockPos goal,
                                         int maxDistance, int maxExpansions,
                                         int searchPadding, int searchVerticalPadding) {
        long startedAtNanos = System.nanoTime();
        if (grid == null || start == null || goal == null) {
            return emptyGridResult(start, goal, FailureReason.INVALID_START_OR_GOAL,
                    0, maxExpansions, startedAtNanos);
        }
        if (maxDistance < 0 || maxExpansions <= 0) {
            return emptyGridResult(start, goal, FailureReason.INVALID_SEARCH_LIMITS,
                    0, maxExpansions, startedAtNanos);
        }
        if (!grid.walkable(start.getX(), start.getY(), start.getZ())) {
            return emptyGridResult(start, goal, FailureReason.NO_PASSABLE_START,
                    0, maxExpansions, startedAtNanos);
        }
        if (!grid.walkable(goal.getX(), goal.getY(), goal.getZ())) {
            return emptyGridResult(start, goal, FailureReason.NO_PASSABLE_GOAL,
                    0, maxExpansions, startedAtNanos);
        }

        int startX = start.getX(), startY = start.getY(), startZ = start.getZ();
        int goalX = goal.getX(), goalY = goal.getY(), goalZ = goal.getZ();
        if (startX == goalX && startY == goalY && startZ == goalZ) {
            return successfulGridResult(List.of(start), start, goal, 0,
                    maxExpansions, startedAtNanos);
        }
        double maxDistanceSq = (double) maxDistance * maxDistance;
        if (distanceSquared(startX, startY, startZ, goalX, goalY, goalZ) > maxDistanceSq) {
            return emptyGridResult(start, goal, FailureReason.OUTSIDE_DISTANCE_LIMIT,
                    0, maxExpansions, startedAtNanos);
        }
        if (lineClear(grid, startX, startY, startZ, goalX, goalY, goalZ)) {
            return successfulGridResult(List.of(start, goal), start, goal, 0,
                    maxExpansions, startedAtNanos);
        }

        int horizontalPadding = Math.max(0, searchPadding);
        int verticalPadding = Math.max(0, searchVerticalPadding);
        int minX = Math.min(startX, goalX) - horizontalPadding;
        int maxX = Math.max(startX, goalX) + horizontalPadding;
        int minY = Math.min(startY, goalY) - verticalPadding;
        int maxY = Math.max(startY, goalY) + verticalPadding;
        int minZ = Math.min(startZ, goalZ) - horizontalPadding;
        int maxZ = Math.max(startZ, goalZ) + horizontalPadding;

        // A search visits thousands of cells, so cells are plain coordinates and the cost table
        // is keyed by packed position: no object per neighbour, no boxed keys or costs.
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Long2DoubleOpenHashMap best = new Long2DoubleOpenHashMap();
        // NaN: no cost recorded for the cell yet.
        best.defaultReturnValue(Double.NaN);
        open.add(new Node(startX, startY, startZ, null, 0.0D,
                distance(startX, startY, startZ, goalX, goalY, goalZ)));
        best.put(BlockPos.asLong(startX, startY, startZ), 0.0D);

        int expansions = 0;
        while (!open.isEmpty() && expansions < maxExpansions) {
            Node current = open.poll();
            double knownBest = best.get(BlockPos.asLong(current.x, current.y, current.z));
            // A cheaper way to this cell was found after it was queued (or, were it NaN, none).
            if (!(current.cost <= knownBest + 1.0E-6D)) continue;
            expansions++;
            if (current.x == goalX && current.y == goalY && current.z == goalZ) {
                return successfulGridResult(simplifyBySight(grid, reconstruct(current)),
                        start, goal, expansions, maxExpansions, startedAtNanos);
            }

            for (int n = 0; n < NEIGHBORS.length; n++) {
                int[] neighbor = NEIGHBORS[n];
                int nextX = current.x + neighbor[0];
                int nextY = current.y + neighbor[1];
                int nextZ = current.z + neighbor[2];
                if (nextX < minX || nextX > maxX || nextY < minY || nextY > maxY
                        || nextZ < minZ || nextZ > maxZ) continue;
                if (distanceSquared(startX, startY, startZ, nextX, nextY, nextZ) > maxDistanceSq) continue;
                if (!canTraverse(grid, current.x, current.y, current.z, nextX, nextY, nextZ)) continue;

                double nextCost = current.cost + NEIGHBOR_COSTS[n];
                long nextKey = BlockPos.asLong(nextX, nextY, nextZ);
                // False for NaN, so a cell without a cost is always taken.
                if (best.get(nextKey) <= nextCost) continue;
                best.put(nextKey, nextCost);
                open.add(new Node(nextX, nextY, nextZ, current, nextCost,
                        nextCost + distance(nextX, nextY, nextZ, goalX, goalY, goalZ)));
            }
        }
        FailureReason reason = open.isEmpty()
                ? FailureReason.NO_ROUTE_WITHIN_BOUNDS
                : FailureReason.EXPANSION_LIMIT_EXHAUSTED;
        return emptyGridResult(start, goal, reason, expansions, maxExpansions, startedAtNanos);
    }

    private static PathResult emptyPathResult(BlockPos rawStart, BlockPos rawGoal,
                                              BlockPos resolvedStart, BlockPos resolvedGoal,
                                              FailureReason reason, int expansions,
                                              int expansionLimit, long startedAtNanos) {
        return new PathResult(List.of(), diagnostics(
                rawStart, rawGoal, resolvedStart, resolvedGoal,
                reason, expansions, expansionLimit, startedAtNanos));
    }

    private static GridPathResult emptyGridResult(BlockPos start, BlockPos goal,
                                                  FailureReason reason, int expansions,
                                                  int expansionLimit, long startedAtNanos) {
        return new GridPathResult(List.of(), diagnostics(
                start, goal, start, goal, reason, expansions, expansionLimit, startedAtNanos));
    }

    private static GridPathResult successfulGridResult(List<BlockPos> cells,
                                                       BlockPos start, BlockPos goal,
                                                       int expansions, int expansionLimit,
                                                       long startedAtNanos) {
        return new GridPathResult(cells, diagnostics(
                start, goal, start, goal, FailureReason.NONE,
                expansions, expansionLimit, startedAtNanos));
    }

    private static Diagnostics diagnostics(BlockPos rawStart, BlockPos rawGoal,
                                           BlockPos resolvedStart, BlockPos resolvedGoal,
                                           FailureReason reason, int expansions,
                                           int expansionLimit, long startedAtNanos) {
        return new Diagnostics(
                rawStart,
                rawGoal,
                resolvedStart,
                resolvedGoal,
                reason,
                Math.max(0, expansions),
                Math.max(0, expansionLimit),
                Math.max(0L, System.nanoTime() - startedAtNanos));
    }

    private static BlockPos nearestPassable(Grid grid, BlockPos center,
                                            int horizontalRadius, int verticalRadius) {
        if (center == null) return null;

        BlockPos best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int radius = 0; radius <= horizontalRadius; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
                        int x = center.getX() + dx;
                        int y = center.getY() + dy;
                        int z = center.getZ() + dz;
                        if (!grid.walkable(x, y, z)) continue;

                        int score = Math.abs(dx) + Math.abs(dz) + Math.abs(dy);
                        if (score >= bestScore) continue;
                        bestScore = score;
                        best = new BlockPos(x, y, z);
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    /**
     * A search asks about the same cell many times (every neighbour of every expanded cell, plus
     * the line-of-sight checks), and each answer costs three block reads: remember them for the
     * length of one search.
     */
    static Grid memoized(Grid grid) {
        Long2ByteOpenHashMap known = new Long2ByteOpenHashMap();
        known.defaultReturnValue(UNKNOWN);
        return (x, y, z) -> {
            long key = BlockPos.asLong(x, y, z);
            byte walkable = known.get(key);
            if (walkable == UNKNOWN) {
                walkable = grid.walkable(x, y, z) ? WALKABLE : BLOCKED;
                known.put(key, walkable);
            }
            return walkable == WALKABLE;
        };
    }

    /** Where a player can stand: feet and head free, something solid underneath. */
    private static final class LevelGrid implements Grid {
        private final ClientLevel level;
        private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

        LevelGrid(ClientLevel level) {
            this.level = level;
        }

        @Override
        public boolean walkable(int x, int y, int z) {
            return passable(x, y, z) && passable(x, y + 1, z) && !passable(x, y - 1, z);
        }

        private boolean passable(int x, int y, int z) {
            BlockState state = level.getBlockState(position.set(x, y, z));
            return state.isAir() || state.getCollisionShape(level, position).isEmpty();
        }
    }

    private static List<Vec3> toLinePoints(Vec3 playerPos, Waypoint target, List<BlockPos> cells) {
        if (cells.isEmpty()) return List.of();

        List<Vec3> points = new ArrayList<>(cells.size() + 1);
        points.add(lineStart(playerPos));
        for (int i = 1; i < cells.size(); i++) {
            points.add(center(cells.get(i)));
        }

        Vec3 targetPoint = new Vec3(target.centerX(), target.centerY(), target.centerZ());
        Vec3 currentLast = points.get(points.size() - 1);
        if (currentLast.distanceToSqr(targetPoint) > 1.0E-6D) {
            points.add(targetPoint);
        }
        return points;
    }

    private static Vec3 center(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    private static Vec3 lineStart(Vec3 playerPos) {
        return new Vec3(playerPos.x, playerPos.y + LINE_Y_OFFSET, playerPos.z);
    }

    private static List<BlockPos> reconstruct(Node end) {
        ArrayList<BlockPos> path = new ArrayList<>();
        for (Node node = end; node != null; node = node.previous) {
            path.add(new BlockPos(node.x, node.y, node.z));
        }
        Collections.reverse(path);
        return path;
    }

    private static List<BlockPos> simplifyBySight(Grid grid, List<BlockPos> path) {
        if (path.size() <= 2) return path;

        ArrayList<BlockPos> out = new ArrayList<>();
        int cursor = 0;
        out.add(path.get(cursor));
        while (cursor < path.size() - 1) {
            int next = path.size() - 1;
            BlockPos from = path.get(cursor);
            while (next > cursor + 1 && !lineClear(grid, from.getX(), from.getY(), from.getZ(),
                    path.get(next).getX(), path.get(next).getY(), path.get(next).getZ())) {
                next--;
            }
            out.add(path.get(next));
            cursor = next;
        }
        return out;
    }

    private static boolean lineClear(Grid grid, int fromX, int fromY, int fromZ,
                                     int toX, int toY, int toZ) {
        double dx = toX - fromX;
        double dy = toY - fromY;
        double dz = toZ - fromZ;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int samples = Math.max(1, (int) Math.ceil(length / LINE_SAMPLE_STEP));
        int previousX = fromX;
        int previousY = fromY;
        int previousZ = fromZ;
        for (int i = 0; i <= samples; i++) {
            double t = i / (double) samples;
            int x = blockCoordinate(fromX + dx * t);
            int y = blockCoordinate(fromY + dy * t);
            int z = blockCoordinate(fromZ + dz * t);
            if ((x != previousX || y != previousY || z != previousZ)
                    && !canTraverse(grid, previousX, previousY, previousZ, x, y, z)) return false;
            previousX = x;
            previousY = y;
            previousZ = z;
        }
        return true;
    }

    private static boolean canTraverse(Grid grid, int fromX, int fromY, int fromZ,
                                       int toX, int toY, int toZ) {
        int dx = Integer.compare(toX, fromX);
        int dz = Integer.compare(toZ, fromZ);
        if (Math.abs(toX - fromX) > 1
                || Math.abs(toY - fromY) > 1
                || Math.abs(toZ - fromZ) > 1) return false;
        if (!grid.walkable(toX, toY, toZ)) return false;

        if (dx == 0 || dz == 0) return true;

        int cornerY = Math.max(fromY, toY);
        return grid.walkable(fromX + dx, cornerY, fromZ)
                && grid.walkable(fromX, cornerY, fromZ + dz);
    }

    private static double distance(int ax, int ay, int az, int bx, int by, int bz) {
        return Math.sqrt(distanceSquared(ax, ay, az, bx, by, bz));
    }

    private static double distanceSquared(int ax, int ay, int az, int bx, int by, int bz) {
        double dx = ax - bx;
        double dy = ay - by;
        double dz = az - bz;
        return dx * dx + dy * dy + dz * dz;
    }

    private static int blockCoordinate(double value) {
        return (int) Math.floor(value);
    }

    private static int[][] buildNeighbors() {
        int[][] neighbors = new int[26][3];
        int index = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    neighbors[index++] = new int[] { dx, dy, dz };
                }
            }
        }
        return neighbors;
    }

    private static double[] buildNeighborCosts() {
        double[] costs = new double[NEIGHBORS.length];
        for (int i = 0; i < costs.length; i++) {
            int[] neighbor = NEIGHBORS[i];
            costs[i] = Math.sqrt(neighbor[0] * neighbor[0]
                    + neighbor[1] * neighbor[1]
                    + neighbor[2] * neighbor[2]);
        }
        return costs;
    }

    private record Node(int x, int y, int z, Node previous, double cost, double score) {
    }
}
