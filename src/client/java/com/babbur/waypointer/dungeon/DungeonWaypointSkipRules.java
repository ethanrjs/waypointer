package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The completion a hand-placed dungeon waypoint gets from the block it stands on. */
public final class DungeonWaypointSkipRules {

    private DungeonWaypointSkipRules() {}

    public static int defaultFlagsAt(int x, int y, int z) {
        return flagsForBlock(blockStateAt(x, y, z));
    }

    static int flagsForBlock(BlockState state) {
        return isInteractBlock(state)
                ? Waypoint.FLAG_SKIP_ON_INTERACT
                : Waypoint.FLAG_SKIP_ON_STAND;
    }

    private static boolean isInteractBlock(BlockState state) {
        if (state == null) return false;
        return state.is(Blocks.CHEST)
                || state.is(Blocks.TRAPPED_CHEST)
                || state.is(Blocks.ENDER_CHEST)
                || state.is(Blocks.LEVER)
                || state.is(BlockTags.BUTTONS)
                || state.getBlock() instanceof AbstractSkullBlock;
    }

    private static BlockState blockStateAt(int x, int y, int z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return null;
        return mc.level.getBlockState(new BlockPos(x, y, z));
    }
}
