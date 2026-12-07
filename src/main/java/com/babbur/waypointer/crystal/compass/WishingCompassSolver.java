package com.babbur.waypointer.crystal.compass;

import com.babbur.waypointer.crystal.CrystalHollowsGeometry;
import com.babbur.waypointer.crystal.CrystalHollowsZone;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;

public final class WishingCompassSolver {

    public static final double MIN_USE_DISTANCE = 8.0;
    public static final double MIN_PAIR_ANGLE_DEGREES = 3.0;
    public static final double MAX_SOLUTION_GAP = 25.0;
    /** A nearly parallel pair is trusted only while its two rays pass this close. */
    public static final double PARALLEL_PAIR_MAX_GAP = 8.0;
    public static final int MAX_RAYS = 4;

    public enum State {
        IDLE,
        WAITING_PARTICLES,
        NEED_SECOND_USE,
        SOLVED,
        FAILED
    }

    public enum SolverEvent {
        USE_RECORDED,
        TOO_CLOSE,
        RAY_CAPTURED,
        NEED_SECOND_USE,
        NEARLY_PARALLEL,
        INVALID_BEHIND_RAY,
        INVALID_OUTSIDE_HOLLOWS,
        INVALID_LARGE_GAP,
        NO_PARTICLES,
        TIMEOUT,
        TOO_SHORT,
        NO_TARGET,
        SOLVED
    }

    public record SolveResult(
            Vec3d solution,
            double gap,
            Set<WishingCompassTarget> targets,
            CompassRay firstRay,
            CompassRay secondRay) {

        public SolveResult {
            targets = targets.isEmpty()
                    ? Set.of()
                    : Set.copyOf(EnumSet.copyOf(targets));
        }

        public CrystalHollowsZone searchZone() {
            return effectiveZone(firstRay == null ? null : firstRay.zone(),
                    secondRay == null ? null : secondRay.zone());
        }
    }

    public record Outcome(SolverEvent event, CompassRay ray, SolveResult result) {
        public Outcome {
            Objects.requireNonNull(event, "event");
        }
    }

    private record CapturedRay(CompassRay ray, Set<WishingCompassTarget> candidates,
                               Map<Crystal, CrystalState> crystals) {}
    /** {@code angle} is the pair's crossing angle, 0 to 90 degrees. */
    private record Pair(CapturedRay first, CapturedRay second, double angle) {}
    private record Attempt(SolverEvent failure, SolveResult result) {
        static Attempt failed(SolverEvent failure) {
            return new Attempt(failure, null);
        }
    }

    private final LongSupplier clock;
    private final List<CapturedRay> rays = new ArrayList<>();
    private final ArrayDeque<Outcome> outcomes = new ArrayDeque<>();
    private final EnumMap<Crystal, CrystalState> targetCrystals = new EnumMap<>(Crystal.class);
    private EnumSet<WishingCompassTarget> targetCandidates =
            EnumSet.allOf(WishingCompassTarget.class);
    private CompassTrail pending;
    private Set<WishingCompassTarget> pendingCandidates = Set.of();
    private Map<Crystal, CrystalState> pendingCrystals = Map.of();
    private State state = State.IDLE;
    private SolveResult lastResult;

    public WishingCompassSolver(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public State state() { return state; }
    public Optional<SolveResult> lastResult() { return Optional.ofNullable(lastResult); }
    public List<CompassRay> completedRays() {
        return rays.stream().map(CapturedRay::ray).toList();
    }

    public void setTargetContext(Map<Crystal, CrystalState> crystals,
                                 boolean hasJungleKey, boolean hasKingsScent) {
        targetCrystals.clear();
        if (crystals != null) targetCrystals.putAll(crystals);
        targetCandidates = CompassTargetResolver.candidates(
                targetCrystals, hasJungleKey, hasKingsScent);
    }

    public Outcome onUse(double x, double y, double z, CrystalHollowsZone zone) {
        return onUse(x, y, z, zone, clock.getAsLong());
    }

    public Outcome onUse(double x, double y, double z, CrystalHollowsZone zone, long nowMillis) {
        if (lastResult != null) reset();
        if (!rays.isEmpty()) {
            CapturedRay previous = rays.getLast();
            if (!previous.candidates().equals(targetCandidates)
                    || !previous.crystals().equals(targetCrystals)) {
                reset();
            } else {
                rays.removeIf(captured -> !zonesCompatible(captured.ray().zone(), zone));
            }
        }
        Vec3d use = new Vec3d(x, y, z);
        pending = new CompassTrail(use, nowMillis, zone);
        pendingCandidates = Set.copyOf(targetCandidates);
        pendingCrystals = Map.copyOf(targetCrystals);
        state = State.WAITING_PARTICLES;
        SolverEvent event;
        if (!rays.isEmpty()
                && rays.getLast().ray().usePosition().distanceTo(use) < MIN_USE_DISTANCE) {
            event = SolverEvent.TOO_CLOSE;
        } else {
            event = SolverEvent.USE_RECORDED;
        }
        return emit(event, null, null);
    }

    public void onParticle(double x, double y, double z, long nowMillis) {
        if (pending == null) return;
        CompassTrail.State before = pending.state();
        pending.onParticle(new Vec3d(x, y, z), nowMillis);
        finishPendingIfTerminal(before);
    }

    public void onParticle(double x, double y, double z) {
        onParticle(x, y, z, clock.getAsLong());
    }

    public void tick(long nowMillis) {
        if (pending == null) return;
        CompassTrail.State before = pending.state();
        pending.tick(nowMillis);
        finishPendingIfTerminal(before);
    }

    public void tick() {
        tick(clock.getAsLong());
    }

    public Outcome serverNoTarget() {
        reset();
        state = State.FAILED;
        return emit(SolverEvent.NO_TARGET, null, null);
    }

    public List<Outcome> drainOutcomes() {
        List<Outcome> drained = new ArrayList<>(outcomes);
        outcomes.clear();
        return List.copyOf(drained);
    }

    public void reset() {
        pending = null;
        pendingCandidates = Set.of();
        pendingCrystals = Map.of();
        rays.clear();
        outcomes.clear();
        lastResult = null;
        state = State.IDLE;
    }

    private void finishPendingIfTerminal(CompassTrail.State before) {
        if (pending == null || before == pending.state()) return;
        if (pending.state() == CompassTrail.State.FAILED) {
            SolverEvent event = switch (pending.failure()) {
                case NO_PARTICLES -> SolverEvent.NO_PARTICLES;
                case TIMEOUT -> SolverEvent.TIMEOUT;
                case TOO_SHORT -> SolverEvent.TOO_SHORT;
                case NONE -> throw new IllegalStateException("failed trail has no failure reason");
            };
            pending = null;
            state = State.FAILED;
            emit(event, null, null);
            return;
        }
        if (pending.state() != CompassTrail.State.COMPLETE) return;

        CompassRay ray = pending.ray().orElseThrow();
        pending = null;
        emit(SolverEvent.RAY_CAPTURED, ray, null);
        CapturedRay captured = new CapturedRay(ray, pendingCandidates, pendingCrystals);
        rays.add(captured);
        if (rays.size() > MAX_RAYS) rays.removeFirst();
        solveBestPair();
    }

    private void solveBestPair() {
        List<Pair> pairs = new ArrayList<>();
        for (int firstIndex = 0; firstIndex < rays.size(); firstIndex++) {
            CapturedRay first = rays.get(firstIndex);
            for (int secondIndex = firstIndex + 1; secondIndex < rays.size(); secondIndex++) {
                CapturedRay second = rays.get(secondIndex);
                if (!pairEligible(first, second)) continue;
                pairs.add(new Pair(first, second,
                        crossingAngle(CompassMath.angleDegrees(first.ray(), second.ray()))));
            }
        }
        if (pairs.isEmpty()) {
            state = State.NEED_SECOND_USE;
            emit(SolverEvent.NEED_SECOND_USE, rays.getLast().ray(), null);
            return;
        }
        // Best conditioned pair first; a pair that fails its checks gives way to the next one.
        pairs.sort(Comparator.<Pair>comparingDouble(Pair::angle).reversed());
        SolverEvent failure = null;
        for (Pair pair : pairs) {
            Attempt attempt = solve(pair);
            if (attempt.result() != null) {
                lastResult = attempt.result();
                state = State.SOLVED;
                emit(SolverEvent.SOLVED, rays.getLast().ray(), lastResult);
                return;
            }
            if (failure == null) failure = attempt.failure();
        }
        state = failure == SolverEvent.NEARLY_PARALLEL ? State.NEED_SECOND_USE : State.FAILED;
        emit(failure, rays.getLast().ray(), null);
    }

    /**
     * The angle two lines cross at, 0 to 90 degrees. Rays that point at each other are as badly
     * conditioned as rays that run side by side, so 179 degrees counts as 1.
     */
    static double crossingAngle(double angleDegrees) {
        return Math.min(angleDegrees, 180.0 - angleDegrees);
    }

    private static Attempt solve(Pair pair) {
        CompassRay first = pair.first().ray();
        CompassRay second = pair.second().ray();
        Optional<CompassMath.ClosestPoints> closest = CompassMath.closestPoints(first, second);
        if (closest.isEmpty()) return Attempt.failed(SolverEvent.NEARLY_PARALLEL);
        CompassMath.ClosestPoints points = closest.orElseThrow();
        double gap = points.gap();
        if (pair.angle() < MIN_PAIR_ANGLE_DEGREES && gap > PARALLEL_PAIR_MAX_GAP) {
            return Attempt.failed(SolverEvent.NEARLY_PARALLEL);
        }
        Vec3d solution = points.midpoint();
        if (first.direction().dot(solution.subtract(first.origin())) <= 0.0
                || second.direction().dot(solution.subtract(second.origin())) <= 0.0) {
            return Attempt.failed(SolverEvent.INVALID_BEHIND_RAY);
        }
        if (!CrystalHollowsGeometry.insideHollows(solution.x(), solution.y(), solution.z())) {
            return Attempt.failed(SolverEvent.INVALID_OUTSIDE_HOLLOWS);
        }
        if (gap > MAX_SOLUTION_GAP) return Attempt.failed(SolverEvent.INVALID_LARGE_GAP);
        EnumSet<WishingCompassTarget> resolved = CompassTargetResolver.resolve(
                solution, effectiveZone(first.zone(), second.zone()),
                pair.second().crystals(), pair.second().candidates());
        return new Attempt(null, new SolveResult(solution, gap, resolved, first, second));
    }

    public static boolean zonesCompatible(CrystalHollowsZone first, CrystalHollowsZone second) {
        return first == second
                || first == CrystalHollowsZone.CRYSTAL_NUCLEUS
                || second == CrystalHollowsZone.CRYSTAL_NUCLEUS;
    }

    static CrystalHollowsZone effectiveZone(CrystalHollowsZone first, CrystalHollowsZone second) {
        if (first != null && first != CrystalHollowsZone.CRYSTAL_NUCLEUS) return first;
        if (second != null && second != CrystalHollowsZone.CRYSTAL_NUCLEUS) return second;
        return first != null ? first : second;
    }

    private static boolean pairEligible(CapturedRay first, CapturedRay second) {
        return zonesCompatible(first.ray().zone(), second.ray().zone())
                && first.candidates().equals(second.candidates())
                && first.crystals().equals(second.crystals())
                && first.ray().usePosition().distanceTo(second.ray().usePosition())
                        >= MIN_USE_DISTANCE;
    }

    private Outcome emit(SolverEvent event, CompassRay ray, SolveResult result) {
        Outcome outcome = new Outcome(event, ray, result);
        outcomes.add(outcome);
        return outcome;
    }
}
