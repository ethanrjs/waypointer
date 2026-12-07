package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.config.WaypointerConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.BlockPos;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

public final class EtherwarpAlignmentCue {
    private static final long JITTER_GUARD_MILLIS = 350L;

    private final ActiveGroupManager manager;
    private final Supplier<String> soundSelection;
    private final AlignmentState state = new AlignmentState(JITTER_GUARD_MILLIS);
    private CustomData lastMainHand;
    private CustomData lastOffHand;
    private Optional<EtherwarpAbility> lastAbility = Optional.empty();

    public EtherwarpAlignmentCue(ActiveGroupManager manager,
                                 Supplier<String> soundSelection) {
        this.manager = Objects.requireNonNull(manager, "manager");
        this.soundSelection = Objects.requireNonNull(soundSelection, "soundSelection");
    }

    public void install() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft minecraft) {
        String sound = soundSelection.get();
        if (sound == null || sound.isBlank()
                || minecraft == null
                || minecraft.level == null || minecraft.player == null) {
            state.update(null, false, System.currentTimeMillis());
            return;
        }
        LocalPlayer player = minecraft.player;
        // Reading the held item copies its NBT, so the free checks go first and the answer is
        // kept until the held items change.
        if (!player.isShiftKeyDown()) {
            state.update(null, false, System.currentTimeMillis());
            return;
        }
        Optional<EtherwarpAbility> ability = heldAbility(player);
        if (!canCheckAlignment(ability, player.isShiftKeyDown(),
                ability.isPresent() && firstTarget(null, true) != null)) {
            state.update(null, false, System.currentTimeMillis());
            return;
        }

        Target aligned = EtherwarpTargetResolver.resolve(
                        minecraft.level, player, ability.get())
                .map(this::alignedTarget)
                .orElse(null);
        if (aligned == null) {
            state.update(null, false, System.currentTimeMillis());
            return;
        }
        if (!state.update(aligned.key(), true, System.currentTimeMillis())) return;
        CueSound cueSound = cueSound(sound);
        if (cueSound == null) return;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                cueSound.event(), cueSound.pitch(), cueSound.volume()));
    }

    private Optional<EtherwarpAbility> heldAbility(LocalPlayer player) {
        CustomData mainHand = DungeonItemIdentity.customDataOf(player.getMainHandItem());
        CustomData offHand = DungeonItemIdentity.customDataOf(player.getOffhandItem());
        if (mainHand == lastMainHand && offHand == lastOffHand) return lastAbility;
        lastMainHand = mainHand;
        lastOffHand = offHand;
        Optional<EtherwarpAbility> main = DungeonItemIdentity.etherwarpAbility(mainHand);
        lastAbility = main.isPresent() ? main : DungeonItemIdentity.etherwarpAbility(offHand);
        return lastAbility;
    }

    /** The first enabled waypoint of an active route the landing block lines up with. */
    Target alignedTarget(BlockPos supportBlock) {
        return supportBlock == null ? null : firstTarget(supportBlock, false);
    }

    /**
     * Walks the active routes in place, since this runs every tick the player sneaks with an
     * etherwarp item. {@code any} takes the first enabled waypoint whatever the block.
     */
    private Target firstTarget(BlockPos supportBlock, boolean any) {
        for (WaypointGroup group : manager.activeGroups()) {
            for (int index = 0; index < group.size(); index++) {
                Waypoint waypoint = group.get(index);
                if (waypoint.isDisabled()) continue;
                if (any || EtherwarpTargetResolver.alignsWith(supportBlock, waypoint)) {
                    return new Target(group.id(), index, waypoint);
                }
            }
        }
        return null;
    }

    static boolean canCheckAlignment(
            Optional<EtherwarpAbility> ability, boolean sneaking, boolean anyTarget) {
        return ability != null && ability.isPresent()
                && ability.get().canUse(sneaking)
                && anyTarget;
    }

    static CueSound cueSound(String sound) {
        if (!WaypointerConfig.isValidSoundId(sound) || sound.isBlank()) return null;
        Identifier id = Identifier.parse(sound.trim());
        return switch (id.toString()) {
            case "minecraft:entity.experience_orb.pickup" -> new CueSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.65F, 0.30F);
            case "minecraft:block.note_block.pling" -> new CueSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.80F, 0.85F);
            case "minecraft:block.bell.use" -> new CueSound(SoundEvents.BELL_BLOCK, 1.30F, 0.70F);
            default -> new CueSound(SoundEvent.createVariableRangeEvent(id), 1.0F, 1.0F);
        };
    }

    record Target(String groupId, int index, Waypoint waypoint) {
        /** Built only for the aligned target, not for every candidate every tick. */
        String key() {
            return groupId + ":" + index;
        }
    }

    /** In the order {@link SimpleSoundInstance#forUI} takes them: pitch, then volume. */
    record CueSound(SoundEvent event, float pitch, float volume) {
    }

    static final class AlignmentState {
        private final long jitterGuardMillis;
        private String targetKey;
        private boolean aligned;
        private long lastCueAtMillis = Long.MIN_VALUE;

        AlignmentState(long jitterGuardMillis) {
            this.jitterGuardMillis = jitterGuardMillis;
        }

        boolean update(String nextTargetKey, boolean nextAligned, long nowMillis) {
            if (nextTargetKey == null) {
                targetKey = null;
                aligned = false;
                return false;
            }
            boolean targetChanged = !nextTargetKey.equals(targetKey);
            boolean transition = nextAligned && (targetChanged || !aligned);
            targetKey = nextTargetKey;
            if (!transition) {
                aligned = nextAligned;
                return false;
            }
            if (elapsed(nowMillis, lastCueAtMillis) < jitterGuardMillis) {
                aligned = false;
                return false;
            }
            aligned = true;
            lastCueAtMillis = nowMillis;
            return true;
        }

        private static long elapsed(long nowMillis, long previousMillis) {
            if (previousMillis == Long.MIN_VALUE) return Long.MAX_VALUE;
            return Math.max(0L, nowMillis - previousMillis);
        }
    }
}
