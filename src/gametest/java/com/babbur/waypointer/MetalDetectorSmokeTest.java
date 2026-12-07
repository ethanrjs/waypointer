package com.babbur.waypointer;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsLobbyState;
import com.babbur.waypointer.crystal.CrystalHollowsPosition;
import com.babbur.waypointer.crystal.CrystalHollowsTracker;
import com.babbur.waypointer.crystal.MetalDetectorController;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

final class MetalDetectorSmokeTest {
    private MetalDetectorSmokeTest() {}

    static void checkMessage(Minecraft client) {
        var player = client.player;
        var position = player.position();
        var held = player.getMainHandItem();
        var scoreboard = client.level.getScoreboard();
        var slot = DisplaySlot.SIDEBAR;
        var previousSidebar = scoreboard.getDisplayObjective(slot);
        var sidebar = scoreboard.addObjective("waypointer_detector_test",
                ObjectiveCriteria.DUMMY,
                Component.literal("SKYBLOCK"),
                ObjectiveCriteria.RenderType.INTEGER, false, null);
        MetalDetectorController previousController = null;
        Field installed = null;
        try {
            var manager = new ActiveGroupManager();
            manager.onZoneChanged(new Zone("crystal_hollows", "Crystal Hollows"));
            var config = new WaypointerConfig();
            var tracker = new CrystalHollowsTracker(manager, config, null);
            var lobby = new CrystalHollowsLobbyState("synthetic", 1, 1);
            lobby.setDivanCentre(new CrystalHollowsPosition(700, 100, 400));
            for (var entry : Map.<String, Object>of("active", true, "lobby", lobby,
                    "serverId", "synthetic").entrySet()) {
                var field = tracker.getClass().getDeclaredField(entry.getKey());
                field.setAccessible(true);
                field.set(tracker, entry.getValue());
            }
            var item = new ItemStack(Items.COMPASS);
            var attributes = new CompoundTag();
            attributes.putString("id", "DWARVEN_METAL_DETECTOR");
            var tag = new CompoundTag();
            tag.put("ExtraAttributes", attributes);
            item.set(DataComponents.CUSTOM_DATA,
                    CustomData.of(tag));
            player.setItemInHand(InteractionHand.MAIN_HAND, item);
            player.setPos(663.5, 80, 422.5);
            var controller = new MetalDetectorController(manager, tracker, config);
            installed = MetalDetectorController.class.getDeclaredField("installed");
            installed.setAccessible(true);
            previousController = (MetalDetectorController) installed.get(null);
            installed.set(null, controller);
            var updateSidebar = tracker.getClass().getDeclaredMethod("updateSidebar", Minecraft.class);
            updateSidebar.setAccessible(true);
            var reading = Component.literal("TREASURE: 3.9m");
            var packet = new ClientboundSetActionBarTextPacket(reading);
            client.getConnection().setActionBarText(packet);
            client.getConnection().setActionBarText(packet);
            if (!manager.activeGroups().isEmpty()) throw new AssertionError("Detector ran outside Mines of Divan");
            scoreboard.setDisplayObjective(slot, sidebar);
            var areaLine = ScoreHolder.forNameOnly("\uE067 Mines of Divan");
            scoreboard.getOrCreatePlayerScore(areaLine, sidebar).set(1);
            updateSidebar.invoke(tracker, client);
            client.getConnection().setActionBarText(packet);
            client.getConnection().setActionBarText(packet);
            Object hud = client.gui;
            try { hud = client.gui.getClass().getField("hud").get(client.gui); }
            catch (NoSuchFieldException ignored) {                                  }
            var overlay = hud.getClass().getDeclaredField("overlayMessageString");
            overlay.setAccessible(true);
            String displayed = ((Component) overlay.get(hud)).getString();
            if (!displayed.equals("TREASURE: 3.9m")) {
                throw new AssertionError("Detector changed the server action-bar text: " + displayed);
            }
            var groups = manager.activeGroups();
            if (groups.size() != 1 || !MetalDetectorController.isDetectorGroup(groups.getFirst())
                    || groups.getFirst().size() != 1 || groups.getFirst().get(0).x() != 662
                    || groups.getFirst().get(0).y() != 78 || groups.getFirst().get(0).z() != 426
                    || groups.getFirst().loadMode() != WaypointGroup.LoadMode.SEQUENCE) {
                throw new AssertionError("Official detector item action bar did not produce the solved waypoint");
            }
            scoreboard.resetSinglePlayerScore(areaLine, sidebar);
            scoreboard.getOrCreatePlayerScore(ScoreHolder.forNameOnly(
                    "\uE067 Lost Precursor City"), sidebar).set(1);
            updateSidebar.invoke(tracker, client);
            client.getConnection().setActionBarText(packet);
            if (!manager.activeGroups().isEmpty()) throw new AssertionError("Detector marker survived leaving Divan");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Metal detector message check failed", e);
        } finally {
            try { if (installed != null) installed.set(null, previousController); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
            scoreboard.setDisplayObjective(slot, previousSidebar);
            scoreboard.removeObjective(sidebar);
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
            player.setPos(position.x, position.y, position.z);
        }
    }

    static void checkVisibility(Minecraft client) {
        var player = client.player;
        var level = client.level;
        var originalPosition = player.position();
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        BlockPos origin = player.blockPosition().above(8);
        var restored = new LinkedHashMap<BlockPos, BlockState>();
        try {

            for (int z = 0; z <= 5; z++) {
                BlockPos block = origin.offset(0, 1, z);
                restored.put(block, level.getBlockState(block));
                level.setBlock(block, Blocks.AIR.defaultBlockState(), 3);
            }
            player.setPos(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
            player.setYRot(0);
            player.setXRot(0);
            BlockPos chest = origin.offset(0, 1, 5);
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            var controller = new MetalDetectorController(null, null, new WaypointerConfig());
            var visible = MetalDetectorController.class.getDeclaredMethod("visibleChests", Minecraft.class);
            visible.setAccessible(true);
            var expected = new CrystalHollowsPosition(chest.getX(), chest.getY(), chest.getZ());
            if (!((List<?>) visible.invoke(controller, client)).contains(expected)) {
                throw new AssertionError("Metal detector did not detect an aimed visible chest");
            }
            level.setBlock(origin.offset(0, 1, 2), Blocks.STONE.defaultBlockState(), 3);
            if (((List<?>) visible.invoke(controller, client)).contains(expected)) {
                throw new AssertionError("Metal detector detected a chest through an obstruction");
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Metal detector visibility check failed", e);
        } finally {
            restored.forEach((block, state) -> level.setBlock(block, state, 3));
            player.setPos(originalPosition.x, originalPosition.y, originalPosition.z);
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }
}
