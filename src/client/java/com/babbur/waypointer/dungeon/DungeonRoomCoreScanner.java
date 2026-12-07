package com.babbur.waypointer.dungeon;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** Reads the column signature Odin's room catalog keys its core hashes on. */
final class DungeonRoomCoreScanner {

    private static final int MIN_SCAN_Y = 11;
    private static final int LOWEST_BLOCK_Y = 12;
    private static final int MAX_SCAN_Y = 140;
    private static final int EARLY_AIR_BREAK_Y = 69;
    private static final int ROOM_CENTER_CHUNK_OFFSET = 7;

    private DungeonRoomCoreScanner() {}

    static DungeonCoreSignature coreSignatureForChunk(LevelChunk chunk) {
        if (chunk == null) return DungeonCoreSignature.UNKNOWN;
        int centerX = chunk.getPos().x() * 16 + ROOM_CENTER_CHUNK_OFFSET;
        int centerZ = chunk.getPos().z() * 16 + ROOM_CENTER_CHUNK_OFFSET;
        return coreSignatureAt(centerX, centerZ, chunk);
    }

    private static DungeonCoreSignature coreSignatureAt(int centerX, int centerZ, LevelChunk chunk) {
        StringBuilder builder = new StringBuilder(150);
        BlockPos.MutableBlockPos mutableBlockPos = new BlockPos.MutableBlockPos();
        boolean foundHighest = false;
        int roofY = 0;
        int consecutiveBedrock = 0;
        int sampleCount = 0;
        for (int y = MAX_SCAN_Y; y >= LOWEST_BLOCK_Y; y--) {
            mutableBlockPos.set(centerX, y, centerZ);
            BlockState state = chunk.getBlockState(mutableBlockPos);
            Block block = state.getBlock();

            if (!foundHighest) {
                if (state.isAir() || block == Blocks.GOLD_BLOCK) {
                    builder.append('0');
                    sampleCount++;
                    continue;
                }
                foundHighest = true;
                roofY = y;
            }

            if (state.isAir() && consecutiveBedrock >= 2 && y < EARLY_AIR_BREAK_Y) {
                int trailingZeros = Math.max(0, y - MIN_SCAN_Y);
                appendZeros(builder, trailingZeros);
                sampleCount += trailingZeros;
                break;
            }

            if (block == Blocks.BEDROCK) {
                consecutiveBedrock++;
            } else {
                consecutiveBedrock = 0;
                if (ignoredCoreBlock(block)) continue;
            }

            builder.append(block);
            sampleCount++;
        }

        return new DungeonCoreSignature(builder.toString().hashCode(), roofY, sampleCount);
    }

    private static void appendZeros(StringBuilder builder, int count) {
        for (int i = 0; i < count; i++) {
            builder.append('0');
        }
    }

    private static boolean ignoredCoreBlock(Block block) {
        return block == Blocks.OAK_PLANKS
                || block == Blocks.TRAPPED_CHEST
                || block == Blocks.CHEST;
    }
}
