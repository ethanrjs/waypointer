package com.babbur.waypointer.render;

import com.babbur.waypointer.core.Waypoint;
import net.minecraft.client.multiplayer.ClientLevel;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Line-of-sight results, each worth up to nine raycasts. They are kept for the rest of a game tick
 * while the camera stays within a small distance of where they were taken, so a moving camera
 * raycasts at most about once per tick instead of every frame.
 */
final class WaypointVisibilityCache {

    /** How far the camera may move (blocks) before cached results are taken again. */
    static final double CAMERA_TOLERANCE = 0.1;

    private final Map<Waypoint, Boolean> values = new IdentityHashMap<>();
    private ClientLevel level;
    private long gameTime = Long.MIN_VALUE;
    private double cameraX = Double.NaN;
    private double cameraY = Double.NaN;
    private double cameraZ = Double.NaN;

    void beginFrame(ClientLevel nextLevel, long nextGameTime,
                    double nextCameraX, double nextCameraY, double nextCameraZ) {
        double dx = nextCameraX - cameraX;
        double dy = nextCameraY - cameraY;
        double dz = nextCameraZ - cameraZ;
        if (nextLevel == level
                && nextGameTime == gameTime
                && dx * dx + dy * dy + dz * dz <= CAMERA_TOLERANCE * CAMERA_TOLERANCE) {
            return;
        }
        values.clear();
        level = nextLevel;
        gameTime = nextGameTime;
        cameraX = nextCameraX;
        cameraY = nextCameraY;
        cameraZ = nextCameraZ;
    }

    boolean getOrCompute(Waypoint waypoint, BooleanSupplier visibilityCheck) {
        Boolean cached = values.get(waypoint);
        if (cached != null) return cached;
        boolean visible = visibilityCheck.getAsBoolean();
        values.put(waypoint, visible);
        return visible;
    }
}
