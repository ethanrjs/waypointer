package com.babbur.waypointer.render;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldTracerEndTest {
    private static final Vector3f FORWARD = new Vector3f(0, 0, 1);
    private static final Vector3f UP = new Vector3f(0, 1, 0);
    private final Vector3f end = new Vector3f();

    @Test
    void targetsInFrontKeepTheirPlaceOnScreen() {
        TracerRenderer.worldTracerEnd(30, -15, 900, FORWARD, UP, end);
        assertEquals(30.0 / 900.0, end.x / end.z, 1.0e-6);
        assertEquals(-15.0 / 900.0, end.y / end.z, 1.0e-6);
        assertEquals(32.0, end.z, 1.0e-4);
    }

    @Test
    void targetsBehindPointOffTheScreenTowardsThem() {
        TracerRenderer.worldTracerEnd(-40, 0, -100, FORWARD, UP, end);
        assertEquals(1.0, end.z, 1.0e-6);
        assertEquals(-8.0, end.x, 1.0e-5);
        TracerRenderer.worldTracerEnd(0, 0, -100, FORWARD, UP, end);
        assertTrue(end.y < -7.9f && end.z == 1.0f);
    }

    @Test
    void labelsKeepTheirPixelSize() {
        assertEquals(2.0, WaypointRenderer.hudPixelSize(20, 70, 360) / WaypointRenderer.hudPixelSize(10, 70, 360), 1.0e-5);
        assertEquals(2.0 / 360.0, WaypointRenderer.hudPixelSize(1, 90, 360), 1.0e-6);
    }
}
