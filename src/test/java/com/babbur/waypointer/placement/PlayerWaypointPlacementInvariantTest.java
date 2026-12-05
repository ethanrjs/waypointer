package com.babbur.waypointer.placement;

import com.babbur.waypointer.config.WaypointerConfig;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Invariants of {@link PlayerWaypointPlacement#fromPlayer}. */
class PlayerWaypointPlacementInvariantTest {

    // x and z are always floor(x), floor(z) in both modes (the player's column), for coordinates
    // up to the +/-30,000,000 border. Seeded: 200,000 positions incl. exact block edges.
    @Test
    void horizontalAxesAreThePlayersColumn() {
        Random random = new Random(0xC01);
        WaypointerConfig below = new WaypointerConfig();
        WaypointerConfig feet = new WaypointerConfig();
        feet.setPlaceNewWaypointsBelowPlayer(false);
        for (int i = 0; i < 200_000; i++) {
            double x = position(random, 30_000_000), z = position(random, 30_000_000), y = position(random, 2048);
            for (WaypointerConfig config : new WaypointerConfig[] { below, feet }) {
                PlayerWaypointPlacement.BlockPosition pos = PlayerWaypointPlacement.fromPlayer(x, y, z, config);
                assertEquals((int) Math.floor(x), pos.x());
                assertEquals((int) Math.floor(z), pos.z());
            }
        }
    }

    // Vertical: "feet" mode is floor(y); "below" mode is the block under the feet when the player
    // stands on a block top (y within 1e-5 above an integer) and the feet block otherwise, so the
    // two modes differ by at most one block. Exhaustive over y = k + j/1024 for k in [-2048, 2048).
    @Test
    void belowModeTargetsTheSupportingBlock() {
        WaypointerConfig below = new WaypointerConfig();
        WaypointerConfig feet = new WaypointerConfig();
        feet.setPlaceNewWaypointsBelowPlayer(false);
        for (int k = -2048; k < 2048; k++) {
            for (int j = 0; j < 1024; j++) {
                double y = k + j / 1024.0;
                int feetY = PlayerWaypointPlacement.fromPlayer(0.5, y, 0.5, feet).y();
                int belowY = PlayerWaypointPlacement.fromPlayer(0.5, y, 0.5, below).y();
                assertEquals(k, feetY);
                assertEquals(j == 0 ? k - 1 : k, belowY, Double.toString(y));
                assertTrue(feetY - belowY == 0 || feetY - belowY == 1);
            }
        }
    }

    // A config is required.
    @Test
    void nullConfigIsRejected() {
        assertThrows(NullPointerException.class, () -> PlayerWaypointPlacement.fromPlayer(0, 0, 0, null));
    }

    private static double position(Random random, int limit) {
        return switch (random.nextInt(3)) {
            case 0 -> random.nextInt(2 * limit + 1) - limit; // exact block edge
            case 1 -> (random.nextDouble() * 2 - 1) * limit;
            default -> random.nextInt(2 * limit) - limit + Math.nextDown(1.0);
        };
    }
}
