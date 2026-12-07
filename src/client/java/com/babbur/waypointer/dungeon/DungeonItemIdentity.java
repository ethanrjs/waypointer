package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.util.MathUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;

public final class DungeonItemIdentity {

    public static final String DUNGEONBREAKER_ID = "DUNGEONBREAKER";
    private static final String ASPECT_OF_THE_END_ID = "ASPECT_OF_THE_END";
    private static final String ASPECT_OF_THE_VOID_ID = "ASPECT_OF_THE_VOID";
    private static final String SUPERBOOM_TNT_ID = "SUPERBOOM_TNT";
    private static final String INFINITE_SUPERBOOM_TNT_ID = "INFINITE_SUPERBOOM_TNT";

    private DungeonItemIdentity() {}

    public static boolean isDungeonbreaker(ItemStack stack) {
        return hasSkyBlockId(stack, DUNGEONBREAKER_ID);
    }

    public static boolean isEtherwarpItem(ItemStack stack) {
        CompoundTag data = customData(stack);
        if (data == null) return false;
        CompoundTag attributes = attributes(data);
        String id = attributes.getStringOr("id", "");
        if (!ASPECT_OF_THE_END_ID.equals(id) && !ASPECT_OF_THE_VOID_ID.equals(id)) return false;
        return attributes.getBoolean("ethermerge").orElse(false)
                || attributes.getInt("ethermerge").orElse(0) == 1;
    }

    public static Optional<EtherwarpAbility> etherwarpAbility(ItemStack stack) {
        return etherwarpAbility(customData(stack));
    }

    /** Reading an item's custom data copies its whole NBT, so pollers keep this and compare. */
    public static CustomData customDataOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        return stack.get(DataComponents.CUSTOM_DATA);
    }

    public static Optional<EtherwarpAbility> etherwarpAbility(CustomData customData) {
        return etherwarpAbility(copy(customData));
    }

    private static Optional<EtherwarpAbility> etherwarpAbility(CompoundTag data) {
        if (data == null) return Optional.empty();
        CompoundTag attributes = attributes(data);
        String id = attributes.getStringOr("id", "");
        boolean mergedAspect = (ASPECT_OF_THE_END_ID.equals(id)
                || ASPECT_OF_THE_VOID_ID.equals(id))
                && (attributes.getBoolean("ethermerge").orElse(false)
                || attributes.getInt("ethermerge").orElse(0) == 1);
        if (!mergedAspect) return Optional.empty();

        int tuners = MathUtil.clamp(attributes.getInt("tuned_transmission").orElse(0), 0, EtherwarpAbility.MAX_TUNERS);
        return Optional.of(new EtherwarpAbility(EtherwarpAbility.BASE_RANGE + tuners));
    }

    public static boolean isSuperboom(ItemStack stack) {
        CompoundTag data = customData(stack);
        if (data == null) return false;
        String id = attributes(data).getStringOr("id", "");
        return SUPERBOOM_TNT_ID.equals(id) || INFINITE_SUPERBOOM_TNT_ID.equals(id);
    }

    /** The item's SkyBlock ID, or an empty string when it has none. */
    public static String skyBlockId(ItemStack stack) {
        return skyBlockId(customDataOf(stack));
    }

    public static String skyBlockId(CustomData customData) {
        CompoundTag data = copy(customData);
        return data == null ? "" : attributes(data).getStringOr("id", "");
    }

    public static boolean hasSkyBlockId(ItemStack stack, String expectedId) {
        CompoundTag data = customData(stack);
        return data != null && hasSkyBlockId(data, expectedId);
    }

    public static boolean hasSkyBlockId(CompoundTag data, String expectedId) {
        if (data == null || data.isEmpty() || expectedId == null) return false;
        return expectedId.equals(attributes(data).getStringOr("id", ""));
    }

    private static CompoundTag attributes(CompoundTag data) {
        CompoundTag nested = data.getCompoundOrEmpty("ExtraAttributes");
        return nested.isEmpty() ? data : nested;
    }

    private static CompoundTag customData(ItemStack stack) {
        return copy(customDataOf(stack));
    }

    private static CompoundTag copy(CustomData customData) {
        return customData == null || customData.isEmpty() ? null : customData.copyTag();
    }
}
