package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class DungeonRoomBlockLookup implements DungeonRoomData.BlockLookup {
    /** Block ids by block: the registry key is rebuilt as a string otherwise, once per block read. */
    private static final Map<Block, String> IDS = new ConcurrentHashMap<>();

    private final ClientLevel level;
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

    DungeonRoomBlockLookup(ClientLevel level) {
        this.level = level;
    }

    @Override
    public String blockIdAt(int x, int y, int z) {
        Block block = level.getBlockState(position.set(x, y, z)).getBlock();
        return IDS.computeIfAbsent(block, key -> BuiltInRegistries.BLOCK.getKey(key).toString());
    }

    @Override
    public boolean isLoaded(int x, int z) {
        return level.hasChunk(x >> 4, z >> 4);
    }
}
