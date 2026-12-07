package com.babbur.waypointer.progression;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.crystal.MetalDetectorController;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.GroupAttachment;
import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.SequenceVisibility;
import com.babbur.waypointer.dungeon.DungeonChestInteractionGuard;
import com.babbur.waypointer.dungeon.DungeonItemIdentity;
import com.babbur.waypointer.dungeon.DungeonSecretCompletionSound;
import com.babbur.waypointer.dungeon.DungeonStepProgress;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.mineshaft.FrozenCorpseController;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class ProximityTracker {

    private static final double STAND_SKIP_SCAN_RADIUS = 1.75D;
    static final long STAND_SKIP_HOLD_MS = 500L;
    static final int MINE_BLOCK_UNKNOWN = 0;
    static final int MINE_BLOCK_PRESENT = 1;
    static final int MINE_BLOCK_AIR = 2;

    /** Which reach-once temporary waypoints of a temporary route still wait for the player to leave. */
    private static final GroupAttachment<ReachOnceTemps> REACH_ONCE_TEMPS =
            new GroupAttachment<>(ReachOnceTemps.class);

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final DungeonChestInteractionGuard chestInteractionGuard;
    private final DungeonConfig dungeonConfig;
    private final Set<MineTarget> observedMineTargets = new HashSet<>();

    public ProximityTracker(ActiveGroupManager manager, WaypointerConfig config,
                            DungeonChestInteractionGuard chestInteractionGuard,
                            DungeonConfig dungeonConfig) {
        this.manager = manager;
        this.config = config;
        this.chestInteractionGuard = Objects.requireNonNull(chestInteractionGuard, "chestInteractionGuard");
        this.dungeonConfig = dungeonConfig;
    }

    public void install() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        UseBlockCallback.EVENT.register(this::onUseBlock);
        UseItemCallback.EVENT.register(this::onUseItem);
    }

    private InteractionResult onUseBlock(Player player, Level world, InteractionHand hand,
                                         BlockHitResult hit) {
        if (!world.isClientSide()) return InteractionResult.PASS;
        BlockPos pos = hit.getBlockPos();
        boolean superboomHeld = DungeonItemIdentity.isSuperboom(player.getItemInHand(hand));
        ProgressRules rules = ProgressRules.of(config);
        ClientLevel clientLevel = world instanceof ClientLevel level ? level : null;
        boolean deferChest = clientLevel != null
                && isChest(world.getBlockState(pos));
        for (WaypointGroup group : manager.activeGroups()) {
            if (DungeonStepProgress.appliesTo(group)) {
                int reached = stepInteractedIndex(
                        group, pos.getX(), pos.getY(), pos.getZ(), superboomHeld);
                if (reached < 0) continue;
                if (deferChest) {
                    String groupId = group.id();
                    chestInteractionGuard.defer(clientLevel, () -> {
                        WaypointGroup current = manager.get(groupId);
                        if (!DungeonStepProgress.appliesTo(current)) return;
                        int index = stepInteractedIndex(
                                current, pos.getX(), pos.getY(), pos.getZ(), superboomHeld);
                        if (index >= 0) completeStepAction(current, index);
                    });
                } else {
                    completeStepAction(group, reached);
                }
                continue;
            }
            if (deferChest) {
                int from = group.currentIndex();
                int reachedIndex = interactedWaypointIndex(
                        group, pos.getX(), pos.getY(), pos.getZ(), from, superboomHeld);
                if (reachedIndex < 0) continue;
                boolean completesSecret =
                        group.get(reachedIndex).hasFlag(Waypoint.FLAG_DUNGEON_SECRET);
                String groupId = group.id();
                chestInteractionGuard.defer(clientLevel, () -> {
                    boolean advanced = advanceDeferredInteraction(
                            manager, groupId, from, pos.getX(), pos.getY(), pos.getZ(),
                            superboomHeld, rules);
                    WaypointGroup current = manager.get(groupId);
                    if (advanced && completesSecret) {
                        DungeonSecretCompletionSound.play(dungeonConfig);
                    }
                    if (advanced && shouldHideCompletedDungeonRoomRoute(current)) {
                        manager.fireTransientDataChanged();
                    }
                });
                continue;
            }
            Waypoint reached = advanceIfInteractedWithBlock(
                    group, pos.getX(), pos.getY(), pos.getZ(), superboomHeld, rules);
            if (reached == null) continue;
            if (reached.hasFlag(Waypoint.FLAG_DUNGEON_SECRET)) {
                DungeonSecretCompletionSound.play(dungeonConfig);
            }
            if (shouldHideCompletedDungeonRoomRoute(group)) {
                manager.fireTransientDataChanged();
            }
        }
        return InteractionResult.PASS;
    }

    private void completeStepAction(WaypointGroup group, int index) {
        boolean secret = group.get(index).hasFlag(Waypoint.FLAG_DUNGEON_SECRET);
        if (!DungeonStepProgress.complete(group, index)) return;
        if (secret) DungeonSecretCompletionSound.play(dungeonConfig);
        if (shouldHideCompletedDungeonRoomRoute(group)) manager.fireTransientDataChanged();
    }

    static int stepInteractedIndex(WaypointGroup group, int blockX, int blockY, int blockZ,
                                   boolean superboomHeld) {
        return DungeonStepProgress.findCandidate(group, true, i -> {
            Waypoint waypoint = group.get(i);
            if (!waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_INTERACT)) return false;
            if (waypoint.hasFlag(Waypoint.FLAG_DUNGEON_SUPERBOOM) && !superboomHeld) return false;
            return waypointMatchesBlock(waypoint, blockX, blockY, blockZ);
        });
    }

    private InteractionResult onUseItem(Player player, Level world, InteractionHand hand) {
        if (!world.isClientSide() || !player.getItemInHand(hand).is(Items.ENDER_PEARL)) {
            return InteractionResult.PASS;
        }
        // A pearl moves a route on but never wraps it round.
        ProgressRules rules = ProgressRules.of(config).withRestartWhenComplete(false);
        for (WaypointGroup group : manager.activeGroups()) {
            if (DungeonStepProgress.appliesTo(group)) {
                int pearl = DungeonStepProgress.findCandidate(group, false, i -> {
                    Waypoint waypoint = group.get(i);
                    return waypoint.hasFlag(Waypoint.FLAG_DUNGEON_PEARL)
                            && isWithinReach(group, waypoint,
                            player.getX(), player.getY(), player.getZ());
                });
                if (pearl >= 0) completeStepAction(group, pearl);
                continue;
            }
            int current = group.currentIndex();
            if (current < 0 || current >= group.size()) continue;
            Waypoint waypoint = group.get(current);
            if (waypoint.isDisabled()
                    || !waypoint.hasFlag(Waypoint.FLAG_DUNGEON_PEARL)
                    || !isWithinReach(group, waypoint,
                    player.getX(), player.getY(), player.getZ())) {
                continue;
            }
            advancePastReachedIndex(group, current, current, rules);
            if (waypoint.hasFlag(Waypoint.FLAG_DUNGEON_SECRET)) {
                DungeonSecretCompletionSound.play(dungeonConfig);
            }
            if (shouldHideCompletedDungeonRoomRoute(group)) {
                manager.fireTransientDataChanged();
            }
        }
        return InteractionResult.PASS;
    }

    private void onTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        ClientLevel level = mc.level;
        if (p == null || level == null) {
            observedMineTargets.clear();
            return;
        }

        double px = p.getX();
        double py = p.getY();
        double pz = p.getZ();
        long now = System.currentTimeMillis();
        ProgressRules rules = ProgressRules.of(config);
        Set<MineTarget> liveMineTargets = new HashSet<>();
        for (WaypointGroup group : manager.activeGroups()) {
            int secretsBefore = secretsPassed(group);
            boolean mined = updateMinedWaypointProgress(group, (x, y, z) -> {
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return MINE_BLOCK_UNKNOWN;
                return level.getBlockState(pos).isAir() ? MINE_BLOCK_AIR : MINE_BLOCK_PRESENT;
            }, observedMineTargets, liveMineTargets, rules);
            boolean changed = updateGroupProgress(group, px, py, pz, rules, now);
            if ((mined || changed) && secretsPassed(group) > secretsBefore) {
                DungeonSecretCompletionSound.play(dungeonConfig);
            }
            if ((mined || changed) && shouldHideCompletedDungeonRoomRoute(group)) {
                manager.fireTransientDataChanged();
            } else if (changed && group.temp()) {
                // A reach-once temporary waypoint went: menus and the temp focus must hear of it.
                manager.fireTransientDataChanged();
            }
        }
        observedMineTargets.retainAll(liveMineTargets);
    }

    static int secretsPassed(WaypointGroup group) {
        if (group == null || group.routeKind() != WaypointGroup.RouteKind.DUNGEON) return 0;
        int passed = 0;
        int cursor = Math.min(group.currentIndex(), group.size());
        for (int i = 0; i < group.size(); i++) {
            if (!group.get(i).hasFlag(Waypoint.FLAG_DUNGEON_SECRET)) continue;
            if (i < cursor || group.isStepMemberDone(i)) passed++;
        }
        return passed;
    }

    /** Moves a route on for where the player stands, under {@code rules}. */
    public static boolean updateGroupProgress(WaypointGroup group, double px, double py, double pz,
                                              ProgressRules rules) {
        return updateGroupProgress(group, px, py, pz, rules, System.currentTimeMillis());
    }

    static boolean updateGroupProgress(WaypointGroup group, double px, double py, double pz,
                                       ProgressRules rules, long nowMillis) {
        if (MetalDetectorController.isDetectorGroup(group)
                || FrozenCorpseController.isCorpseGroup(group)) return false;
        // Temporary routes never progress; their reach-once waypoints only go once reached.
        if (group.temp()) return removeReachedTemporaryWaypoints(group, px, py, pz);
        boolean releasedSubwaypointParentHold =
                releaseCompletionWrappedSubwaypointParentHoldIfOutsideReach(group, px, py, pz);

        if (rules.hideReachedStatic() && group.loadMode() == WaypointGroup.LoadMode.STATIC) {
            boolean markedStatic = markReachedStaticWaypoints(group, px, py, pz, nowMillis);
            return releasedSubwaypointParentHold || markedStatic;
        }

        boolean advanced = advanceIfReached(group, px, py, pz,
                rules.withSkipAhead(rules.skipAhead() && group.skipAheadEnabled()), nowMillis);
        return releasedSubwaypointParentHold || advanced;
    }

    /**
     * Removes the reach-once temporary waypoints of a temporary route that the player has reached.
     * One the player already stood in when it appeared (added at the player's feet, or shared by
     * someone standing next to them) waits until the player has left it once, or it would vanish
     * on the next tick. While one temporary waypoint is focused, the hidden others stay.
     */
    static boolean removeReachedTemporaryWaypoints(WaypointGroup group,
                                                   double px, double py, double pz) {
        ReachOnceTemps temps = REACH_ONCE_TEMPS.get(group);
        long version = group.storedWaypointsVersion();
        if (temps == null || temps.version != version) {
            temps = ReachOnceTemps.scan(group, temps, version, px, py, pz);
            REACH_ONCE_TEMPS.set(group, temps);
        }
        if (temps.seen.isEmpty()) return false;
        temps.awaitingExit.removeIf(waypoint -> !isWithinReach(group, waypoint, px, py, pz));

        Set<Waypoint> awaitingExit = temps.awaitingExit;
        int focused = group.focusedVisibleIndex();
        List<Integer> reached = new ArrayList<>();
        group.forEachNearbyIndex(px, py, pz, group.maxEffectiveRadius(), i -> {
            Waypoint waypoint = group.get(i);
            if (waypoint.tempMode() == TempMode.UNTIL_REACHED
                    && (focused < 0 || focused == i)
                    && !awaitingExit.contains(waypoint)
                    && isWithinReach(group, waypoint, px, py, pz)) {
                reached.add(i);
            }
            return true;
        });
        if (reached.isEmpty()) return false;
        reached.sort(Collections.reverseOrder());
        for (int index : reached) group.remove(index);
        return true;
    }

    /** The reach-once temporary waypoints of one temporary route, as of {@code version} of its list. */
    private static final class ReachOnceTemps {
        final long version;
        /** Every reach-once waypoint of the route, by identity. */
        final Set<Waypoint> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        /** Those the player stood in when they were first seen and has not left since. */
        final Set<Waypoint> awaitingExit = Collections.newSetFromMap(new IdentityHashMap<>());

        private ReachOnceTemps(long version) {
            this.version = version;
        }

        static ReachOnceTemps scan(WaypointGroup group, ReachOnceTemps previous, long version,
                                   double px, double py, double pz) {
            ReachOnceTemps next = new ReachOnceTemps(version);
            for (int i = 0; i < group.size(); i++) {
                Waypoint waypoint = group.get(i);
                if (waypoint.tempMode() != TempMode.UNTIL_REACHED) continue;
                next.seen.add(waypoint);
                boolean known = previous != null && previous.seen.contains(waypoint);
                if (known ? previous.awaitingExit.contains(waypoint)
                        : isWithinReach(group, waypoint, px, py, pz)) {
                    next.awaitingExit.add(waypoint);
                }
            }
            return next;
        }
    }

    private static boolean releaseCompletionWrappedSubwaypointParentHoldIfOutsideReach(WaypointGroup group,
                                                                                       double px,
                                                                                       double py,
                                                                                       double pz) {
        int activeParent = group.activeSubwaypointParentIndex();
        if (activeParent < 0) return false;
        if (group.nextMainIndexAfter(activeParent) >= 0) return false;

        Waypoint parent = group.get(activeParent);
        if (isWithinReach(group, parent, px, py, pz)) return false;
        return group.clearActiveSubwaypointParent();
    }

    static boolean markReachedStaticWaypoints(WaypointGroup group,
                                             double px, double py, double pz,
                                             long nowMillis) {
        updateProximitySuppression(group, px, py, pz);
        resetStandSkipHoldIfNotStanding(group, px, py, pz);
        boolean[] changed = { false };
        double scanRadius = Math.max(group.maxEffectiveRadius(), STAND_SKIP_SCAN_RADIUS);
        group.forEachNearbyIndex(px, py, pz, scanRadius, i -> {
            if (group.isSubwaypoint(i)) return true;
            if (group.isWaypointDisabled(i)) return true;
            if (group.isStaticWaypointReached(i)) return true;
            if (group.isProximitySuppressed(i)) return true;

            Waypoint w = group.get(i);
            if (isReachedByRadiusOrStand(group, i, w, px, py, pz, nowMillis)) {
                if (group.markStaticWaypointReached(i)) {
                    changed[0] = true;
                    if (group.consumeStaticCycleJustCompleted()) {
                        return false;
                    }
                }
            }
            return true;
        });
        return changed[0];
    }

    /** Moves a sequence route past the waypoint the player reached, if any; {@code rules.skipAhead()} is final here. */
    public static boolean advanceIfReached(WaypointGroup group, double px, double py, double pz,
                                           ProgressRules rules) {
        return advanceIfReached(group, px, py, pz, rules, System.currentTimeMillis());
    }

    static boolean advanceIfReached(WaypointGroup group, double px, double py, double pz,
                                    ProgressRules rules, long nowMillis) {
        if (group.isComplete() && !rules.allowBackwardProgress()) return false;
        updateProximitySuppression(group, px, py, pz);
        resetStandSkipHoldIfNotStanding(group, px, py, pz);
        // Suppression only blocks re-reaching the waypoint just left (and stepping back, which
        // checks it itself): a next waypoint inside its radius must still be reachable. After a
        // loop wraps, though, nothing moves until the player leaves the waypoint it wrapped at.
        if (group.progressHeldUntilExit()) return false;

        int from = group.currentIndex();

        int reachedIndex;
        if (rules.skipAhead()) {
            reachedIndex = group.isSubwaypoint(from)
                    ? currentReachedIndex(group, from, px, py, pz, nowMillis)
                    : -1;
            if (reachedIndex < 0) {
                reachedIndex = highestNearbyReachedIndex(group, from, px, py, pz,
                        rules.skipOnlyVisible(), rules.visibility(), nowMillis);
            }
        } else {
            reachedIndex = currentReachedIndex(group, from, px, py, pz, nowMillis);
            if (reachedIndex < 0 && DungeonStepProgress.appliesTo(group)) {
                int stepReached = stepStandReachedIndex(group, from, px, py, pz, nowMillis);
                if (stepReached >= 0 && group.isAnyOrderStepMember(stepReached)) {
                    return DungeonStepProgress.complete(group, stepReached);
                }
                reachedIndex = stepReached;
            }
        }
        if (reachedIndex < 0) {
            return BackwardProgressionPolicy.retreatIfReached(
                    group, rules.allowBackwardProgress(), px, py, pz);
        }

        return advancePastReachedIndex(group, from, reachedIndex, rules);
    }

    private static int stepStandReachedIndex(WaypointGroup group, int cursor,
                                             double px, double py, double pz, long nowMillis) {
        return DungeonStepProgress.findCandidate(group, false, i -> {
            if (i == cursor || group.isProximitySuppressed(i)) return false;
            Waypoint waypoint = group.get(i);
            if (isDungeonPickupOrKillWaypoint(group, waypoint)) return false;
            return waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_STAND)
                    && isStandSkipReached(group, i, waypoint, px, py, pz, nowMillis, true);
        });
    }

    /**
     * Moves a route past a mine-to-skip waypoint whose block went from present to air while the
     * player watched; a block that was already air when first seen does not count, since the
     * route may just have loaded far from it. Dungeon step routes are the exception: see
     * {@link #updateMinedStepProgress}.
     */
    static boolean updateMinedWaypointProgress(WaypointGroup group,
                                               MineBlockLookup blocks,
                                               Set<MineTarget> observed,
                                               Set<MineTarget> live,
                                               ProgressRules rules) {
        if (!isEligibleDungeonTriggerGroup(group) || blocks == null
                || observed == null || live == null) {
            return false;
        }
        if (DungeonStepProgress.appliesTo(group)) {
            return updateMinedStepProgress(group, blocks, live);
        }

        boolean skippingEnabled = rules.skipAhead() && group.skipAheadEnabled();
        int from = group.currentIndex();
        int to = group.loadMode() == WaypointGroup.LoadMode.STATIC || skippingEnabled
                ? group.size() - 1
                : from;
        int highestMined = -1;
        boolean staticChanged = false;
        for (int i = Math.max(0, from); i <= to; i++) {
            if (group.isWaypointDisabled(i)) continue;
            if (group.isSubwaypoint(i) && i != from) continue;
            Waypoint waypoint = group.get(i);
            if (!waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_MINE)) continue;

            MineTarget target = new MineTarget(
                    group.id(), i, waypoint.x(), waypoint.y(), waypoint.z());
            live.add(target);
            int state = blocks.stateAt(waypoint.x(), waypoint.y(), waypoint.z());
            if (state == MINE_BLOCK_PRESENT) {
                observed.add(target);
            } else if (state == MINE_BLOCK_AIR && observed.remove(target)) {
                if (group.loadMode() == WaypointGroup.LoadMode.STATIC) {
                    staticChanged |= group.markStaticWaypointReached(i);
                } else {
                    highestMined = i;
                }
            }
        }

        if (group.loadMode() == WaypointGroup.LoadMode.STATIC) return staticChanged;
        return highestMined >= 0 && advancePastReachedIndex(group, from, highestMined, rules);
    }

    /**
     * Mining in the current dungeon step: every remaining mine action is watched, and a block
     * already gone counts as mined, so a step never waits on a block that is not there (unlike
     * {@link #updateMinedWaypointProgress}; DungeonStepTriggerTest pins it). Any-order members are
     * ticked off; the furthest ordered one mined moves the step past it.
     */
    static boolean updateMinedStepProgress(WaypointGroup group, MineBlockLookup blocks,
                                           Set<MineTarget> live) {
        List<Integer> mined = new ArrayList<>();
        DungeonStepProgress.forEachCandidate(group, false, i -> {
            Waypoint waypoint = group.get(i);
            if (!waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_MINE)) return true;
            live.add(new MineTarget(group.id(), i, waypoint.x(), waypoint.y(), waypoint.z()));
            if (blocks.stateAt(waypoint.x(), waypoint.y(), waypoint.z()) == MINE_BLOCK_AIR) {
                mined.add(i);
            }
            return true;
        });
        if (mined.isEmpty()) return false;
        int furthestOrdered = -1;
        boolean changed = false;
        for (int index : mined) {
            if (group.isAnyOrderStepMember(index)) {
                changed |= DungeonStepProgress.complete(group, index);
            } else {
                furthestOrdered = Math.max(furthestOrdered, index);
            }
        }
        if (furthestOrdered >= 0) changed |= DungeonStepProgress.complete(group, furthestOrdered);
        return changed;
    }

    /**
     * Moves a route past the interact-to-skip waypoint on the used block; returns that waypoint,
     * or null when the block is none of the route's.
     */
    static Waypoint advanceIfInteractedWithBlock(WaypointGroup group,
                                                 int blockX, int blockY, int blockZ,
                                                 boolean superboomHeld, ProgressRules rules) {
        int from = group.currentIndex();
        int reachedIndex = interactedWaypointIndex(group, blockX, blockY, blockZ, from, superboomHeld);
        if (reachedIndex < 0) return null;
        Waypoint reached = group.get(reachedIndex);
        advancePastReachedIndex(group, from, reachedIndex, rules);
        return reached;
    }

    private static int interactedWaypointIndex(WaypointGroup group,
                                               int blockX, int blockY, int blockZ,
                                               int from, boolean superboomHeld) {
        if (!isEligibleDungeonTriggerGroup(group)) return -1;
        int end = group.visibleStepCount() > 0
                ? Math.min(group.size() - 1, from)
                : group.size() - 1;
        for (int i = end; i >= from; i--) {
            Waypoint waypoint = group.get(i);
            if (waypoint.isDisabled()) continue;
            if (waypoint.hasFlag(Waypoint.FLAG_DUNGEON_SUPERBOOM) && !superboomHeld) {
                continue;
            }
            if (waypoint.hasFlag(Waypoint.FLAG_SKIP_ON_INTERACT)
                    && waypointMatchesBlock(waypoint, blockX, blockY, blockZ)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * A chest opened in a dungeon counts once the server confirms it; by then the route may have
     * been rebuilt or moved on, so it is looked up again and must still be where it was.
     */
    static boolean advanceDeferredInteraction(ActiveGroupManager manager,
                                              String groupId,
                                              int expectedCurrentIndex,
                                              int blockX, int blockY, int blockZ,
                                              boolean superboomHeld,
                                              ProgressRules rules) {
        WaypointGroup current = manager == null ? null : manager.get(groupId);
        if (current == null || current.currentIndex() != expectedCurrentIndex) return false;
        return advanceIfInteractedWithBlock(current, blockX, blockY, blockZ, superboomHeld, rules) != null;
    }

    private static boolean isChest(BlockState state) {
        return state != null && (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST));
    }

    /**
     * Moves the route past {@code reachedIndex}, drops reach-once temporary waypoints passed on
     * the way, and loops a finished route when {@code rules} say so. With step back on, the
     * reached waypoint stays suppressed until the player leaves it, so standing there does not
     * count as stepping back onto it.
     */
    private static boolean advancePastReachedIndex(WaypointGroup group, int from,
                                                   int reachedIndex, ProgressRules rules) {
        boolean holdReachedUntilExit = rules.allowBackwardProgress();
        Waypoint reachedWaypoint = group.get(reachedIndex);
        int retainedReachedIndex = reachedIndex;
        boolean reachedRetained = true;
        if (holdReachedUntilExit) group.suppressProximityUntilExit(reachedIndex);
        group.advancePast(reachedIndex);
        for (int j = reachedIndex; j >= from; j--) {
            if (group.isSubwaypoint(j)) continue;
            Waypoint wj = group.get(j);
            if (wj.tempMode() == TempMode.UNTIL_REACHED) {
                if (wj == reachedWaypoint) {
                    reachedRetained = false;
                } else if (j < retainedReachedIndex) {
                    retainedReachedIndex--;
                }
                group.remove(j);
            }
        }
        boolean restart = rules.restartWhenComplete() && !DungeonRoomRoutes.isDungeonRoomRoute(group);
        boolean completed = group.isComplete();
        group.restartIfRouteCompleted(restart);
        boolean wrapped = completed && !group.isComplete();
        if (holdReachedUntilExit && group.proximitySuppressedIndex() < 0 && reachedRetained
                && retainedReachedIndex >= 0 && retainedReachedIndex < group.size()
                && group.get(retainedReachedIndex) == reachedWaypoint) {
            group.suppressProximityUntilExit(retainedReachedIndex);
        }
        if (restart && group.enabledMainWaypointCount() == 1) {
            group.suppressProximityUntilExit(group.currentIndex());
        } else if (wrapped && reachedRetained
                && retainedReachedIndex >= 0 && retainedReachedIndex < group.size()
                && group.get(retainedReachedIndex) == reachedWaypoint) {
            // Standing on the last waypoint of a looping route must not wrap it every tick.
            group.holdProgressUntilExit(retainedReachedIndex);
        }
        return true;
    }

    private static int currentReachedIndex(WaypointGroup group, int index,
                                           double px, double py, double pz,
                                           long nowMillis) {
        if (index < 0 || index >= group.size()) return -1;
        if (group.isWaypointDisabled(index)) return -1;
        if (group.isProximitySuppressed(index)) return -1;
        return isReachedByRadiusOrStand(group, index, group.get(index), px, py, pz, nowMillis)
                ? index
                : -1;
    }

    private static int highestNearbyReachedIndex(WaypointGroup group, int from,
                                                 double px, double py, double pz,
                                                 boolean skipOnlyVisible,
                                                 SequenceVisibility visibility,
                                                 long nowMillis) {
        // Built only once a later waypoint is in reach: on most ticks none is, and the mask costs
        // an array the size of the route.
        boolean[][] visible = { null };
        int[] reachedIndex = { -1 };
        double scanRadius = Math.max(group.maxEffectiveRadius(), STAND_SKIP_SCAN_RADIUS);
        group.forEachNearbyIndex(px, py, pz, scanRadius, i -> {
            if (group.isWaypointDisabled(i)) return true;
            if (i < from || group.isProximitySuppressed(i)) return true;
            if (i > from && group.isSubwaypoint(i)) return true;
            if (i <= reachedIndex[0]) return true;
            Waypoint waypoint = group.get(i);
            boolean reached;
            if (i > from) {
                reached = !isDungeonPickupOrKillWaypoint(group, waypoint)
                        && isWithinReach(group, waypoint, px, py, pz);
                if (reached && skipOnlyVisible) {
                    if (visible[0] == null) visible[0] = visibleIndexMask(group, visibility);
                    reached = i < visible[0].length && visible[0][i];
                }
            } else {
                reached = isReachedByRadiusOrStand(group, i, waypoint, px, py, pz, nowMillis);
            }
            if (reached) {
                reachedIndex[0] = i;
            }
            return true;
        });
        return reachedIndex[0];
    }

    private static boolean[] visibleIndexMask(WaypointGroup group, SequenceVisibility visibility) {
        boolean[] visible = new boolean[group.size()];
        // Showing every upcoming waypoint must not let one stray radius skip most of a route.
        SequenceVisibility reach = visibility.allNext()
                ? new SequenceVisibility(visibility.previous(), visibility.current(),
                        SequenceVisibility.MAX_CONTEXT_WAYPOINTS)
                : visibility;
        group.forEachVisibleIndex(reach, i -> {
            if (i >= 0 && i < visible.length) visible[i] = true;
        });
        return visible;
    }

    private static void updateProximitySuppression(WaypointGroup group,
                                                   double px, double py, double pz) {
        int index = group.proximitySuppressedIndex();
        if (index < 0) return;
        if (index >= group.size()) {
            group.clearProximitySuppression();
            return;
        }

        Waypoint w = group.get(index);
        if (!isWithinReach(group, w, px, py, pz)) {
            group.clearProximitySuppression();
        }
    }

    private static boolean isReachedByRadiusOrStand(WaypointGroup group, int index, Waypoint w,
                                                    double px, double py, double pz,
                                                    long nowMillis) {
        if (isDungeonPickupOrKillWaypoint(group, w)) return false;
        if (isDungeonStandSkipWaypoint(group, w)) {
            return isStandSkipReached(group, index, w, px, py, pz, nowMillis);
        }
        if (isDungeonInteractSkipWaypoint(group, w) || isDungeonMineSkipWaypoint(group, w)) {
            return false;
        }
        return isWithinReach(group, w, px, py, pz);
    }

    static boolean isDungeonPickupOrKillWaypoint(WaypointGroup group, Waypoint w) {
        return isEligibleDungeonTriggerGroup(group)
                && w != null
                && (w.hasFlag(Waypoint.FLAG_DUNGEON_ITEM) || w.hasFlag(Waypoint.FLAG_DUNGEON_BAT));
    }

    private static boolean isDungeonStandSkipWaypoint(WaypointGroup group, Waypoint w) {
        return isEligibleDungeonTriggerGroup(group)
                && w != null
                && w.hasFlag(Waypoint.FLAG_SKIP_ON_STAND);
    }

    private static boolean isDungeonInteractSkipWaypoint(WaypointGroup group, Waypoint w) {
        return isEligibleDungeonTriggerGroup(group)
                && w != null
                && w.hasFlag(Waypoint.FLAG_SKIP_ON_INTERACT);
    }

    private static boolean isDungeonMineSkipWaypoint(WaypointGroup group, Waypoint w) {
        return isEligibleDungeonTriggerGroup(group)
                && w != null
                && w.hasFlag(Waypoint.FLAG_SKIP_ON_MINE);
    }

    private static boolean isStandSkipReached(WaypointGroup group, int index, Waypoint w,
                                              double px, double py, double pz,
                                              long nowMillis) {
        return isStandSkipReached(group, index, w, px, py, pz, nowMillis,
                standSkipRequiresExactBlock(w));
    }

    static boolean isStandSkipReached(WaypointGroup group, int index, Waypoint w,
                                      double px, double py, double pz,
                                      long nowMillis,
                                      boolean requiresExactBlock) {
        if (!w.hasFlag(Waypoint.FLAG_SKIP_ON_STAND)) return false;
        boolean standingOnBlock = isStandingOnWaypointBlock(w, px, py, pz);
        if (standingOnBlock) {
            return group.standSkipHeldLongEnough(index, nowMillis, STAND_SKIP_HOLD_MS);
        }
        group.clearStandSkipHold(index);
        if (requiresExactBlock) {
            return false;
        }
        return isWithinReach(group, w, px, py, pz);
    }

    private static boolean standSkipRequiresExactBlock(Waypoint w) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || w == null) return true;
        BlockPos pos = new BlockPos(w.x(), w.y(), w.z());
        BlockState state = mc.level.getBlockState(pos);
        return state == null || !state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private static void resetStandSkipHoldIfNotStanding(WaypointGroup group,
                                                        double px, double py, double pz) {
        int heldIndex = group.standSkipHoldIndex();
        if (heldIndex < 0) return;
        if (heldIndex >= group.size()) {
            group.clearStandSkipHold();
            return;
        }
        Waypoint held = group.get(heldIndex);
        if (!isDungeonStandSkipWaypoint(group, held)
                || !isStandingOnWaypointBlock(held, px, py, pz)) {
            group.clearStandSkipHold(heldIndex);
        }
    }

    private static boolean isStandingOnWaypointBlock(Waypoint w,
                                                     double px, double py, double pz) {
        int feetX = blockCoordinate(px);
        int feetY = blockCoordinate(py);
        int feetZ = blockCoordinate(pz);
        return waypointMatchesBlock(w, feetX, feetY, feetZ)
                || waypointMatchesBlock(w, feetX, blockCoordinate(py - 0.01D), feetZ);
    }

    private static boolean shouldHideCompletedDungeonRoomRoute(WaypointGroup group) {
        return DungeonRoomRoutes.isDungeonRoomRoute(group) && group.isComplete();
    }

    private static boolean isEligibleDungeonTriggerGroup(WaypointGroup group) {
        return DungeonRoomRoutes.isDungeonRoomRoute(group) && !group.isComplete();
    }

    private static boolean waypointMatchesBlock(Waypoint w, int blockX, int blockY, int blockZ) {
        return w.x() == blockX && w.y() == blockY && w.z() == blockZ;
    }

    private static int blockCoordinate(double value) {
        return (int) Math.floor(value);
    }

    private static boolean isWithinReach(WaypointGroup group, Waypoint w,
                                          double px, double py, double pz) {
        double r = group.effectiveRadius(w);
        double dx = w.centerX() - px;
        double dy = w.centerY() - py;
        double dz = w.centerZ() - pz;
        return dx * dx + dy * dy + dz * dz <= r * r;
    }

    @FunctionalInterface
    interface MineBlockLookup {
        int stateAt(int x, int y, int z);
    }

    record MineTarget(String groupId, int index, int x, int y, int z) {
    }
}
