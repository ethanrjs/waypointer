package com.babbur.waypointer.crystal;

import com.babbur.waypointer.crystal.compass.Vec3d;
import com.babbur.waypointer.crystal.compass.WishingCompassSolver.SolveResult;
import com.babbur.waypointer.crystal.compass.WishingCompassTarget;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GoblinCompassTest {
    @Test
    void missingScentDoesNotRedirectQueenSolutionToDistantKing() {
        var targets = Set.of(WishingCompassTarget.GOBLIN_KING);
        var solved = new SolveResult(new Vec3d(288.49, 134.50, 703.52), 0.00016, targets, null, null);
        var king = new StructureSighting(CrystalHollowsStructure.KING_YOLKAR,
                514, 92, 686, SightingConfidence.ENTITY, "entity", 0);
        assertEquals(Set.of(WishingCompassTarget.GOBLIN_QUEEN),
                WishingCompassController.reconcileGoblinTarget(solved, List.of(king)).targets());
        assertSame(solved, WishingCompassController.reconcileGoblinTarget(solved, List.of()));
        var nearby = new SolveResult(new Vec3d(514, 130, 686), 0, targets, null, null);
        assertSame(nearby, WishingCompassController.reconcileGoblinTarget(nearby, List.of(king)));
        var low = new SolveResult(new Vec3d(288, 90, 703), 0, targets, null, null);
        assertSame(low, WishingCompassController.reconcileGoblinTarget(low, List.of(king)));
    }
}
