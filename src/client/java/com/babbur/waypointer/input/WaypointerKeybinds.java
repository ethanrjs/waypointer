package com.babbur.waypointer.input;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.chat.WaypointerChatFeedback;
import com.babbur.waypointer.compat.InputCompat;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.dungeon.DungeonRoomWaypointPlacement;
import com.babbur.waypointer.placement.PlayerWaypointPlacement;
import com.babbur.waypointer.progression.DungeonRoomRoutes;
import com.babbur.waypointer.screen.AddNamedWaypointScreen;
import com.babbur.waypointer.screen.WaypointerGuiScreens;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class WaypointerKeybinds {

    static final String CATEGORY_TRANSLATION_KEY = "key.category." + Waypointer.MOD_ID + ".main";
    static final int OPEN_EDITOR_DEFAULT_KEY = InputCompat.KEY_U;

    /** Every keybind, in the order the controls screen lists them. */
    enum Binding {
        OPEN_EDITOR("key.waypointer.open_editor", OPEN_EDITOR_DEFAULT_KEY),
        ADD_WAYPOINT_HERE("key.waypointer.add_waypoint_here"),
        ADD_NAMED_WAYPOINT_HERE("key.waypointer.add_named_waypoint_here"),
        ADD_TEMP_WAYPOINT_HERE("key.waypointer.add_temp_waypoint_here"),
        SKIP_WAYPOINT("key.waypointer.skip_waypoint"),
        UNSKIP_WAYPOINT("key.waypointer.previous_waypoint"),
        ENTER_EDIT_MODE("key.waypointer.enter_edit_mode"),
        EXIT_EDIT_MODE("key.waypointer.exit_edit_mode"),
        TOGGLE_EDIT_MODE("key.waypointer.toggle_edit_mode"),
        ADD_WAYPOINT_WHERE_LOOKING("key.waypointer.reposition_add_waypoint"),
        TOGGLE_WAYPOINTS("key.waypointer.toggle_waypoints"),
        SHOW_MORE_NEXT("key.waypointer.show_more_next"),
        SHOW_FEWER_NEXT("key.waypointer.show_fewer_next");

        final String translationKey;
        final int defaultKey;

        Binding(String translationKey) {
            this(translationKey, InputConstants.UNKNOWN.getValue());
        }

        Binding(String translationKey, int defaultKey) {
            this.translationKey = translationKey;
            this.defaultKey = defaultKey;
        }
    }

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "main"));
    private static KeyMapping registeredOpenEditor;

    private final Map<Binding, KeyMapping> mappings = new EnumMap<>(Binding.class);
    /** Keys that were down at the end of the last tick: their key-repeat clicks are not presses. */
    private final Set<Binding> heldLastTick = EnumSet.noneOf(Binding.class);
    private final Runnable openGui;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final WaypointAddFlow addFlow;
    private final WaypointRepositionMode repositionMode;

    public WaypointerKeybinds(Runnable openGui, ActiveGroupManager manager, WaypointerConfig config,
                              WaypointRepositionMode repositionMode) {
        this.openGui = openGui;
        this.manager = manager;
        this.config = config;
        this.repositionMode = repositionMode;
        this.addFlow = new WaypointAddFlow(manager);
        for (Binding binding : Binding.values()) {
            mappings.put(binding, KeyMappingHelper.registerKeyMapping(new KeyMapping(
                    binding.translationKey, InputCompat.keyboardType(), binding.defaultKey, CATEGORY)));
        }
        registeredOpenEditor = mappings.get(Binding.OPEN_EDITOR);
    }

    public void install() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!WaypointerGuiScreens.owns(screen)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((ownedScreen, event) -> {
                if (!isOpenEditorKey(event)) return true;
                if (focusedEditBox(ownedScreen)) return true;
                openGui.run();
                return false;
            });
        });
    }

    public List<DebugBinding> debugSnapshot() {
        List<DebugBinding> snapshot = new ArrayList<>(mappings.size());
        KeyMapping[] allMappings = Minecraft.getInstance().options.keyMappings;
        for (KeyMapping mapping : mappings.values()) {
            List<String> conflicts = new ArrayList<>();
            for (KeyMapping candidate : allMappings) {
                if (!mapping.isUnbound() && candidate != mapping && mapping.same(candidate)) {
                    conflicts.add(candidate.getName());
                }
            }
            snapshot.add(new DebugBinding(
                    mapping.getName(),
                    mapping.isUnbound() ? "Unbound" : mapping.getTranslatedKeyMessage().getString(),
                    mapping.isUnbound(),
                    List.copyOf(conflicts)));
        }
        return List.copyOf(snapshot);
    }

    public record DebugBinding(String translationKey, String boundKey,
                               boolean unbound, List<String> conflicts) {
    }

    static boolean isOpenEditorKey(KeyEvent event) {
        if (event == null) return false;
        KeyMapping mapping = registeredOpenEditor;
        if (mapping != null) return mapping.matches(event);
        return event.key() == OPEN_EDITOR_DEFAULT_KEY;
    }

    static boolean focusedEditBox(Screen screen) {
        if (screen == null) return false;
        GuiEventListener focused = screen.getFocused();
        return focused instanceof EditBox editBox && editBox.isFocused()
                || focused instanceof MultiLineEditBox multiLine && multiLine.isFocused();
    }

    private void onTick(Minecraft mc) {
        Screen currentScreen = MinecraftCompat.screen(mc);
        if (currentScreen != null) {
            boolean openEditor = pressed(Binding.OPEN_EDITOR);
            drainClicks();
            if (openEditor && !focusedEditBox(currentScreen) && WaypointerGuiScreens.owns(currentScreen)) {
                openGui.run();
            }
            return;
        }

        if (pressed(Binding.OPEN_EDITOR)) {
            openGui.run();
            drainClicks();
            return;
        }
        if (pressed(Binding.ADD_WAYPOINT_HERE)) addWaypointAtPlayer(mc);
        if (pressed(Binding.ADD_NAMED_WAYPOINT_HERE)) {
            openNamedWaypointPrompt(mc);
            drainClicks();
            return;
        }
        if (pressed(Binding.ADD_TEMP_WAYPOINT_HERE)) addTempWaypointAtPlayer(mc);
        if (pressed(Binding.SKIP_WAYPOINT)) skipCurrentWaypointTargets(manager, config);
        if (pressed(Binding.UNSKIP_WAYPOINT)) unskipCurrentWaypointTargets(manager);
        if (pressed(Binding.ENTER_EDIT_MODE)) {
            repositionMode.setEditModeEnabled(manager, config, true);
            drainClicks();
            return;
        }
        if (pressed(Binding.EXIT_EDIT_MODE)) {
            repositionMode.setEditModeEnabled(manager, config, false);
            drainClicks();
            return;
        }
        if (pressed(Binding.TOGGLE_EDIT_MODE)) {
            repositionMode.toggleEditMode(manager, config);
            drainClicks();
            return;
        }
        if (pressed(Binding.ADD_WAYPOINT_WHERE_LOOKING)) {
            repositionMode.openAddWhereLooking(manager, config);
            drainClicks();
            return;
        }
        if (pressed(Binding.TOGGLE_WAYPOINTS)) toggleWaypoints(mc, manager);
        // Holding these steps through the counts, so their key repeats do count.
        for (int i = clicks(Binding.SHOW_MORE_NEXT); i > 0; i--) stepNextCount(mc, 1);
        for (int i = clicks(Binding.SHOW_FEWER_NEXT); i > 0; i--) stepNextCount(mc, -1);
    }

    /**
     * Whether the key was pressed since the last tick. A held key's repeats are not presses, so a
     * held add or skip key acts once, not ten times a second.
     */
    private boolean pressed(Binding binding) {
        boolean heldBefore = heldLastTick.contains(binding);
        return clicks(binding) > 0 && !heldBefore;
    }

    /** Clicks since the last tick, key repeats included; also records whether the key is held. */
    private int clicks(Binding binding) {
        KeyMapping key = mappings.get(binding);
        int clicks = 0;
        while (key.consumeClick()) clicks++;
        if (key.isDown()) heldLastTick.add(binding);
        else heldLastTick.remove(binding);
        return clicks;
    }

    static void toggleWaypoints(Minecraft mc, ActiveGroupManager manager) {
        boolean hidden = !manager.waypointsHidden();
        manager.setWaypointsHidden(hidden);
        MinecraftCompat.setOverlayMessage(mc, Component.translatable(hidden
                ? "waypointer.input.waypoints.hidden" : "waypointer.input.waypoints.shown"), false);
    }

    private void stepNextCount(Minecraft mc, int step) {
        MinecraftCompat.setOverlayMessage(mc, SequenceVisibilityControls.stepNext(config, step), false);
    }

    private void drainClicks() {
        for (Binding binding : Binding.values()) clicks(binding);
    }

    public static int skipCurrentWaypointTargets(ActiveGroupManager manager, WaypointerConfig config) {
        List<WaypointGroup> skipped = new ArrayList<>();
        for (WaypointGroup g : manager.activeGroups()) {
            if (g.isComplete() || g.isEmpty()) continue;
            skipCurrentWaypoint(g, config);
            skipped.add(g);
        }
        if (skipped.isEmpty()) return 0;
        // Saved only when a saved route moved: a dungeon room's live copy is not in the route file.
        manager.fireDataChangedFor(skipped);
        return skipped.size();
    }

    /** Moves one route past its current waypoint, looping it when routes loop and it is no dungeon room route. */
    public static void skipCurrentWaypoint(WaypointGroup group, WaypointerConfig config) {
        group.advancePast(group.currentIndex());
        group.pauseStepBack();
        group.restartIfRouteCompleted(config.restartRouteWhenComplete()
                && !DungeonRoomRoutes.isDungeonRoomRoute(group));
    }

    public static int unskipCurrentWaypointTargets(ActiveGroupManager manager) {
        List<WaypointGroup> moved = retreatedGroups(manager);
        if (!moved.isEmpty()) manager.fireDataChangedFor(moved);
        return moved.size();
    }

    static int retreatPreviousWaypointTargets(ActiveGroupManager manager) {
        return retreatedGroups(manager).size();
    }

    private static List<WaypointGroup> retreatedGroups(ActiveGroupManager manager) {
        List<WaypointGroup> moved = retreatGroups(manager.activeGroups());
        if (moved.isEmpty() && !manager.tempWaypointFocusActive()) {
            moved = retreatGroups(manager.completedDungeonRoomGroupsInCurrentZone());
        }
        return moved;
    }

    private static List<WaypointGroup> retreatGroups(List<WaypointGroup> groups) {
        List<WaypointGroup> moved = new ArrayList<>();
        for (WaypointGroup g : groups) {
            if (g.isEmpty()) continue;
            if (g.retreatToPreviousTarget()) moved.add(g);
        }
        return moved;
    }

    private void addWaypointAtPlayer(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;

        PlayerWaypointPlacement.BlockPosition pos = playerWaypointPosition(p);

        WaypointGroup target = manager.getOrCreateActiveGroup(config.skipAheadMechanicEnabled());
        int flags = WaypointRepositionMode.defaultDungeonEditFlags(target);
        Waypoint stored = DungeonRoomWaypointPlacement.toStoredWaypoint(target, new Waypoint(
                pos.x(), pos.y(), pos.z(), "", config.defaultWaypointColor(), flags, 0.0));
        if (stored == null) {
            showStatus(mc, DungeonRoomWaypointPlacement.unavailableMessage(target));
            return;
        }
        if (repeatsLastWaypoint(target, stored)) return;
        target.add(stored);
        addFlow.afterWaypointAdded(target, target.size() - 1,
                config.showWaypointChatShareButtons());
        manager.fireDataChanged();
    }

    /** A second press on the same block must not stack a waypoint on the one the route ends at. */
    static boolean repeatsLastWaypoint(WaypointGroup target, Waypoint added) {
        if (target.isEmpty()) return false;
        Waypoint last = target.get(target.size() - 1);
        return last.x() == added.x() && last.y() == added.y() && last.z() == added.z();
    }

    private void openNamedWaypointPrompt(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        PlayerWaypointPlacement.BlockPosition pos = playerWaypointPosition(p);
        WaypointGroup target = manager.getOrCreateActiveGroup(config.skipAheadMechanicEnabled());
        int flags = WaypointRepositionMode.defaultDungeonEditFlags(target);
        AddNamedWaypointScreen.openAt(
                null, manager, config, target, pos.x(), pos.y(), pos.z(), flags);
    }

    private static void showStatus(Minecraft mc, Component message) {
        if (mc == null || message == null) return;
        if (mc.player != null) {
            mc.player.sendSystemMessage(WaypointerChatFeedback.suppress(message));
        }
        if (mc.gui != null) {
            MinecraftCompat.setOverlayMessage(mc, message, false);
        }
    }

    private void addTempWaypointAtPlayer(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;

        PlayerWaypointPlacement.BlockPosition pos = playerWaypointPosition(p);

        TempMode mode = TempMode.temporaryOrDefault(config.defaultTempMode());
        long expiresAt = config.defaultTempExpiresAtMillis(System.currentTimeMillis());

        WaypointGroup target = manager.getOrCreateTempGroup();
        Waypoint added = Waypoint.at(pos.x(), pos.y(), pos.z())
                .withColor(config.defaultWaypointColor())
                .withTemp(mode, expiresAt);
        if (repeatsLastWaypoint(target, added)) return;
        target.add(added);
        if (config.focusTempWaypoints()) {
            manager.focusTempWaypoint(target, target.size() - 1);
        }
        manager.fireTransientDataChanged();
    }

    private PlayerWaypointPlacement.BlockPosition playerWaypointPosition(LocalPlayer player) {
        return PlayerWaypointPlacement.fromPlayer(
                player.getX(), player.getY(), player.getZ(), config);
    }
}
