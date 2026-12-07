package com.babbur.waypointer.commands;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.RouteIcon;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.i18n.Counts;
import com.babbur.waypointer.screen.GroupEditScreen;
import com.babbur.waypointer.screen.RoutePublishScreen;
import com.babbur.waypointer.screen.SettingsScreen;
import com.babbur.waypointer.screen.WaypointerScreen;
import com.babbur.waypointer.screen.WaypointerZoneCatalog;
import com.babbur.waypointer.util.HexColor;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToIntFunction;

import static com.babbur.waypointer.commands.CommandHelpers.*;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

final class WaypointerRouteCommands {

    /**
     * A command that acts on one route: the route a {@code /wp route <id> ...} command names, or
     * null for the target route.
     */
    @FunctionalInterface
    interface RouteAction {
        int run(CommandContext<FabricClientCommandSource> ctx, WaypointGroup explicit)
                throws CommandSyntaxException;
    }

    private final ClientServices services;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final WaypointerCommandSuggestions suggestions;
    private final RouteTargets targets;

    WaypointerRouteCommands(ClientServices services, WaypointerCommandSuggestions suggestions) {
        this.services = services;
        this.manager = services.manager();
        this.config = services.config();
        this.suggestions = suggestions;
        this.targets = new RouteTargets(manager);
    }

    LiteralArgumentBuilder<FabricClientCommandSource> listCommand() {
        return literal("list").executes(ctx -> runList(ctx.getSource()));
    }

    /**
     * A route named by the rest of the command. Route arguments that end a command take the rest
     * of the line, so names with spaces need no quotes; where more arguments follow,
     * {@link TokenArgument#routeReference} is used instead.
     */
    RequiredArgumentBuilder<FabricClientCommandSource, String> routeArgument() {
        return argument("route", StringArgumentType.greedyString()).suggests(suggestions.suggestRoutes());
    }

    static String routeArg(CommandContext<FabricClientCommandSource> ctx) {
        return StringArgumentType.getString(ctx, "route");
    }

    LiteralArgumentBuilder<FabricClientCommandSource> targetCommand() {
        return literal("target")
                .executes(ctx -> runShowTarget(ctx.getSource()))
                .then(literal("auto").executes(ctx -> runTargetAuto(ctx.getSource())))
                .then(routeArgument().executes(ctx -> runTarget(ctx.getSource(), routeArg(ctx))));
    }

    LiteralArgumentBuilder<FabricClientCommandSource> visibilityCommand(String name, boolean shown) {
        LiteralArgumentBuilder<FabricClientCommandSource> command = literal(name)
                .then(literal("all").executes(ctx -> runSetAllShown(ctx.getSource(), shown)))
                .then(routeArgument().executes(ctx -> runSetShown(ctx.getSource(), routeArg(ctx), shown)));
        return shown ? command : command.executes(ctx -> runSetShown(ctx.getSource(), null, false));
    }

    LiteralArgumentBuilder<FabricClientCommandSource> routeCommand(WaypointerWaypointCommands waypoints) {
        LiteralArgumentBuilder<FabricClientCommandSource> command = literal("route")
                .executes(ctx -> runShowTarget(ctx.getSource()))
                .then(literal("new")
                        .then(argument("name", StringArgumentType.greedyString())
                                .suggests(suggestions.suggestNewRouteNames())
                                .executes(ctx -> runCreate(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "name")))));
        addRouteSubcommands(command, waypoints, false);
        // A bare word that is not the name of a listed route is a mistyped subcommand, so
        // "/wp route renam" reports the typo instead of an unknown route.
        RequiredArgumentBuilder<FabricClientCommandSource, String> addressed =
                argument("routeId", TokenArgument.routeReference(word -> targets.listed().stream()
                        .anyMatch(route -> route.name().equalsIgnoreCase(word))))
                        .suggests(suggestions.suggestRouteIds())
                        .executes(on(true, (ctx, route) -> {
                            info(ctx.getSource(), routeName(route));
                            return 1;
                        }));
        addRouteSubcommands(addressed, waypoints, true);
        return command.then(addressed);
    }

    /** The subcommands of {@code /wp route} (the target) and of {@code /wp route <id>}. */
    private void addRouteSubcommands(ArgumentBuilder<FabricClientCommandSource, ?> command,
                                     WaypointerWaypointCommands waypoints, boolean addressed) {
        command.then(waypoints.addCommand(addressed))
                .then(waypoints.skipCommand(addressed))
                .then(waypoints.unskipCommand(addressed))
                .then(waypoints.resetCommand(addressed))
                .then(literal("rename")
                        .then(argument("name", StringArgumentType.greedyString())
                                .executes(on(addressed, (ctx, route) -> runRename(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "name"))))))
                .then(literal("delete")
                        .executes(onWholeRoute(addressed, (ctx, route) -> runDelete(ctx.getSource(), route, false)))
                        .then(literal("confirm").executes(onWholeRoute(addressed,
                                (ctx, route) -> runDelete(ctx.getSource(), route, true)))))
                .then(literal("mode")
                        .then(argument("mode", StringArgumentType.word())
                                .suggests(suggestions.suggestLoadModes())
                                .executes(on(addressed, (ctx, route) -> runSetMode(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "mode"))))))
                .then(literal("radius")
                        .then(argument("blocks", DoubleArgumentType.doubleArg(
                                Waypoint.MIN_REACH_RADIUS, Waypoint.MAX_REACH_RADIUS))
                                .executes(on(addressed, (ctx, route) -> runSetRadius(ctx.getSource(), route,
                                        DoubleArgumentType.getDouble(ctx, "blocks"))))))
                .then(literal("icon")
                        .then(literal("none").executes(on(addressed,
                                (ctx, route) -> runSetIcon(ctx.getSource(), route, "", false))))
                        .then(argument("item", StringArgumentType.word())
                                .suggests(WaypointerRouteCommands::suggestItems)
                                .executes(on(addressed, (ctx, route) -> runSetIcon(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "item"), false)))
                                .then(literal("glint").executes(on(addressed, (ctx, route) -> runSetIcon(
                                        ctx.getSource(), route, StringArgumentType.getString(ctx, "item"), true))))))
                .then(literal("skipahead")
                        .executes(on(addressed, (ctx, route) -> runSetSkipAhead(ctx.getSource(), route, "toggle")))
                        .then(argument("state", StringArgumentType.word())
                                .suggests(suggestions.suggestToggleStates())
                                .executes(on(addressed, (ctx, route) -> runSetSkipAhead(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "state"))))))
                .then(literal("colormode")
                        .then(argument("mode", StringArgumentType.word())
                                .suggests(suggestions.suggestColorModes())
                                .executes(on(addressed, (ctx, route) -> runSetColorMode(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "mode"))))))
                .then(literal("color")
                        .then(argument("hex", TokenArgument.token())
                                .suggests(suggestions.suggestHexColors())
                                .executes(on(addressed, (ctx, route) -> runSetColor(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "hex"))))))
                .then(literal("gradient")
                        .then(argument("start", TokenArgument.token())
                                .suggests(suggestions.suggestHexColors())
                                .then(argument("end", TokenArgument.token())
                                        .suggests(suggestions.suggestHexColors())
                                        .executes(on(addressed, (ctx, route) -> runSetGradient(ctx.getSource(), route,
                                                StringArgumentType.getString(ctx, "start"),
                                                StringArgumentType.getString(ctx, "end")))))))
                .then(literal("zone")
                        .then(argument("zone", StringArgumentType.greedyString())
                                .suggests(suggestions.suggestZoneTargets())
                                .executes(on(addressed, (ctx, route) -> runSetZone(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "zone"))))))
                .then(literal("move")
                        .then(literal("up").executes(on(addressed, (ctx, route) -> runMove(ctx.getSource(), route, -1))))
                        .then(literal("down").executes(on(addressed, (ctx, route) -> runMove(ctx.getSource(), route, 1)))))
                .then(literal("folder")
                        .then(literal("none").executes(on(addressed,
                                (ctx, route) -> runSetFolder(ctx.getSource(), route, null))))
                        .then(argument("folder", StringArgumentType.greedyString())
                                .suggests(suggestions.suggestFolders(false))
                                .executes(on(addressed, (ctx, route) -> runSetFolder(ctx.getSource(), route,
                                        StringArgumentType.getString(ctx, "folder"))))));
    }

    /**
     * Runs {@code action} with the route the {@code routeId} argument names when {@code addressed},
     * after reporting a lookup failure; otherwise with null, which means the target route.
     */
    Command<FabricClientCommandSource> on(boolean addressed, RouteAction action) {
        return addressed ? ctx -> withAddressedRoute(ctx, false, action) : ctx -> action.run(ctx, null);
    }

    /** Like {@link #on}, but refuses a waypoint ID: elsewhere it names its route, too much for deleting one. */
    private Command<FabricClientCommandSource> onWholeRoute(boolean addressed, RouteAction action) {
        return addressed ? ctx -> withAddressedRoute(ctx, true, action) : ctx -> action.run(ctx, null);
    }

    private int withAddressedRoute(CommandContext<FabricClientCommandSource> ctx, boolean wholeRoute,
                                   RouteAction action) throws CommandSyntaxException {
        String routeId = RouteTargets.unquote(StringArgumentType.getString(ctx, "routeId"));
        RouteIds.Reference reference = RouteIds.parse(routeId);
        if (wholeRoute && reference != null && reference.hasWaypoint()) {
            error(ctx.getSource(), Component.translatable("waypointer.command.error.delete_waypoint_id",
                    routeId, routeId.substring(0, routeId.indexOf('#'))));
            return 0;
        }
        RouteTargets.Lookup<WaypointGroup> found = targets.route(routeId);
        if (!found.ok()) {
            error(ctx.getSource(), found.error());
            return 0;
        }
        return action.run(ctx, found.value());
    }

    /** Runs {@code action} on the route {@code reference} names, after reporting a lookup failure. */
    int withRoute(FabricClientCommandSource src, String reference, ToIntFunction<WaypointGroup> action) {
        RouteTargets.Lookup<WaypointGroup> found = targets.route(reference);
        if (!found.ok()) {
            error(src, found.error());
            return 0;
        }
        return action.applyAsInt(found.value());
    }

    LiteralArgumentBuilder<FabricClientCommandSource> folderCommand() {
        return literal("folder")
                .then(literal("new")
                        .then(argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> runCreateFolder(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "name")))))
                .then(literal("rename")
                        .then(argument("folder", StringArgumentType.string())
                                .suggests(suggestions.suggestFolders(true))
                                .then(argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> runRenameFolder(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "folder"),
                                                StringArgumentType.getString(ctx, "name"))))))
                .then(literal("color")
                        .then(argument("folder", StringArgumentType.string())
                                .suggests(suggestions.suggestFolders(true))
                                .then(argument("hex", TokenArgument.token())
                                        .suggests(suggestions.suggestHexColors())
                                        .executes(ctx -> runFolderColor(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "folder"),
                                                StringArgumentType.getString(ctx, "hex"))))))
                .then(literal("delete")
                        .then(argument("folder", StringArgumentType.string())
                                .suggests(suggestions.suggestFolders(true))
                                .executes(ctx -> runDeleteFolder(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "folder"), false))
                                .then(literal("confirm").executes(ctx -> runDeleteFolder(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "folder"), true)))));
    }

    LiteralArgumentBuilder<FabricClientCommandSource> editCommand() {
        return literal("edit").executes(ctx -> runOpenEditor(ctx.getSource(), null))
                .then(routeArgument().executes(ctx -> withRoute(ctx.getSource(), routeArg(ctx),
                        route -> runOpenEditor(ctx.getSource(), route))));
    }

    LiteralArgumentBuilder<FabricClientCommandSource> appearanceCommand(WaypointerWaypointCommands waypoints) {
        return literal("appearance")
                .executes(ctx -> runOpenAppearance(ctx.getSource(), null))
                .then(literal("route")
                        .then(routeArgument().executes(ctx -> withRoute(ctx.getSource(), routeArg(ctx),
                                route -> runOpenAppearance(ctx.getSource(), route)))))
                .then(literal("waypoint")
                        .then(argument("waypoint", TokenArgument.token())
                                .suggests(suggestions.suggestWaypointLabels())
                                .executes(ctx -> waypoints.runOpenAppearance(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "waypoint")))))
                .then(literal("zone")
                        .executes(ctx -> runOpenZoneAppearance(ctx.getSource(), null))
                        .then(argument("zone", StringArgumentType.greedyString())
                                .suggests(this::suggestAppearanceZones)
                                .executes(ctx -> runOpenZoneAppearance(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "zone")))))
                .then(literal("everywhere").executes(ctx -> {
                    SettingsScreen.openGlobalAppearance(services);
                    return 1;
                }));
    }

    private CompletableFuture<Suggestions> suggestAppearanceZones(
            CommandContext<FabricClientCommandSource> ctx,
            SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String key : SettingsScreen.appearanceZoneKeys(manager, config)) {
            if (key.startsWith(typed)) {
                CommandHelpers.suggestText(builder, key, SettingsScreen.appearanceZoneLabel(key));
            }
        }
        return builder.buildFuture();
    }

    LiteralArgumentBuilder<FabricClientCommandSource> publishCommand() {
        return literal("publish").executes(ctx -> runOpenPublish(ctx.getSource(), null))
                .then(routeArgument().executes(ctx -> withRoute(ctx.getSource(), routeArg(ctx),
                        route -> runOpenPublish(ctx.getSource(), route))));
    }

    LiteralArgumentBuilder<FabricClientCommandSource> clearCommand() {
        return literal("clear")
                .executes(ctx -> runClearZone(ctx.getSource(), false))
                .then(literal("confirm").executes(ctx -> runClearZone(ctx.getSource(), true)));
    }

    int runList(FabricClientCommandSource src) {
        List<WaypointGroup> routes = targets.listed();
        if (routes.isEmpty()) {
            info(src, Component.translatable("waypointer.command.list.none", targets.zoneName()));
            return 0;
        }
        WaypointGroup target = manager.targetRoute();
        info(src, Component.translatable("waypointer.command.list.header", targets.zoneName()));
        for (int i = 0; i < routes.size(); i++) {
            info(src, listRow(i + 1, routes.get(i), routes.get(i) == target));
        }
        return routes.size();
    }

    private Component listRow(int number, WaypointGroup route, boolean target) {
        MutableComponent row = Component.literal(target ? " ▶ " : "   ")
                .withStyle(ChatFormatting.YELLOW);
        row.append(Component.literal(number + ". ").withStyle(ChatFormatting.DARK_GRAY));
        String id = RouteIds.routeId(route);
        Style nameStyle = Style.EMPTY
                .withColor(route.enabled() ? ChatFormatting.WHITE : ChatFormatting.GRAY)
                .withClickEvent(new ClickEvent.RunCommand(COMMAND_PREFIX + "target "
                        + (id == null ? number : id)))
                .withHoverEvent(new HoverEvent.ShowText(Component.translatable(target
                        ? "waypointer.command.list.target_hover"
                        : "waypointer.command.list.pick_hover")));
        row.append(Component.literal(route.name()).withStyle(nameStyle));
        if (id != null) row.append(Component.literal("  " + id).withStyle(ChatFormatting.DARK_GRAY));
        row.append(Component.literal("  ").append(Counts.of(
                "waypoint", route.size())).withStyle(ChatFormatting.DARK_GRAY));
        if (!route.enabled()) {
            row.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.translatable("waypointer.command.list.hidden")
                            .withStyle(ChatFormatting.DARK_GRAY));
        }
        return row;
    }

    int runShowTarget(FabricClientCommandSource src) {
        RouteTargets.Target target = targets.target();
        if (target == null) {
            info(src, Component.translatable("waypointer.command.target.none", targets.zoneName()));
            return 0;
        }
        String key = switch (target.reason()) {
            case PINNED -> "waypointer.command.target.pinned";
            case EDITED -> "waypointer.command.target.edited";
            case FIRST -> "waypointer.command.target.first";
        };
        info(src, Component.translatable(key, routeName(target.route())));
        return 1;
    }

    int runTarget(FabricClientCommandSource src, String reference) {
        return withRoute(src, reference, route -> {
            if (!route.enabled()) {
                error(src, Component.translatable("waypointer.command.target.hidden", route.name()));
                return 0;
            }
            manager.setRecordingTarget(route);
            if (manager.recordingTarget() != route) {
                error(src, Component.translatable("waypointer.command.target.unavailable", route.name()));
                return 0;
            }
            routeSuccess(src, route, Component.translatable("waypointer.command.target.set"));
            return 1;
        });
    }

    int runTargetAuto(FabricClientCommandSource src) {
        manager.setRecordingTarget(null);
        WaypointGroup now = manager.targetRoute();
        if (now == null) {
            success(src, Component.translatable("waypointer.command.target.auto"));
        } else {
            routeSuccess(src, now, Component.translatable("waypointer.command.target.auto_now"));
        }
        return 1;
    }

    int runCreate(FabricClientCommandSource src, String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            error(src, Component.translatable("waypointer.command.error.name_missing"));
            return 0;
        }
        Zone zone = manager.currentZone() == null ? Zone.UNKNOWN : manager.currentZone();
        WaypointGroup route = WaypointGroup.create(name, zone.id(), config.skipAheadMechanicEnabled());
        boolean pinned = manager.recordingTarget() != null;
        manager.add(route);
        if (pinned) manager.setRecordingTarget(route);
        manager.noteRouteEdited(route);
        routeSuccess(src, route, Component.translatable(
                "waypointer.command.route.created_here", zone.displayName()));
        return 1;
    }

    int runRename(FabricClientCommandSource src, WaypointGroup explicit, String rawName) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            error(src, Component.translatable("waypointer.command.error.name_missing"));
            return 0;
        }
        String before = route.name();
        route.setName(name);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.renamed_from", before));
        return 1;
    }

    /** {@code /wp remove @mod1}: what {@code /wp route @mod1 delete} does. */
    int runRemoveRoute(FabricClientCommandSource src, WaypointGroup route, boolean confirmed) {
        return runDelete(src, route, confirmed, COMMAND_PREFIX + "remove ", " confirm");
    }

    int runDelete(FabricClientCommandSource src, WaypointGroup explicit, boolean confirmed) {
        return runDelete(src, explicit, confirmed, COMMAND_PREFIX + "route ", " delete confirm");
    }

    private int runDelete(FabricClientCommandSource src, WaypointGroup explicit, boolean confirmed,
                          String before, String after) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        if (!confirmed) {
            // Name the route in the confirm command: without it the confirm would delete the
            // recording target, which is another route when this one was addressed by ID.
            String id = RouteIds.routeId(route);
            if (explicit != null && id == null) {
                error(src, Component.translatable("waypointer.command.error.delete_needs_id", route.name()));
                return 0;
            }
            String confirm = id != null && (explicit != null || route != manager.targetRoute())
                    ? before + id + after : COMMAND_PREFIX + "route delete confirm";
            warn(src, Component.translatable("waypointer.command.route.delete_ask_run",
                    routeName(route), Counts.of("waypoint", route.size()), suggestCommand(confirm)));
            return 0;
        }
        manager.remove(route.id());
        success(src, Component.translatable("waypointer.command.route.deleted", route.name()));
        return 1;
    }

    int runSetShown(FabricClientCommandSource src, String reference, boolean shown) {
        if (reference != null) return withRoute(src, reference, route -> setShown(src, route, shown));
        WaypointGroup route = routeOrTarget(src, null);
        return route == null ? 0 : setShown(src, route, shown);
    }

    private int setShown(FabricClientCommandSource src, WaypointGroup route, boolean shown) {
        setShown(route, shown);
        manager.fireDataChanged();
        routeSuccess(src, route, Component.translatable(shown
                ? "waypointer.command.route.shown"
                : "waypointer.command.route.hidden"));
        return 1;
    }

    int runSetAllShown(FabricClientCommandSource src, boolean shown) {
        int count = 0;
        for (WaypointGroup route : targets.listed()) {
            if (route.enabled() == shown) continue;
            setShown(route, shown);
            count++;
        }
        if (count > 0) manager.fireDataChanged();
        success(src, Component.translatable(shown
                        ? "waypointer.command.route.shown_all"
                        : "waypointer.command.route.hidden_all",
                Counts.of("route", count), targets.zoneName()));
        return count;
    }

    private void setShown(WaypointGroup route, boolean shown) {
        if (route.routeKind() == WaypointGroup.RouteKind.DUNGEON) {
            DungeonRoomRouteLibrary.setRouteEnabled(manager, services.dungeonConfig(), route, shown);
        } else {
            route.setEnabled(shown);
        }
    }

    int runSetMode(FabricClientCommandSource src, WaypointGroup explicit, String rawMode) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        WaypointGroup.LoadMode mode = parseLoadMode(rawMode);
        if (mode == null) {
            error(src, Component.translatable("waypointer.command.error.mode_value", rawMode));
            return 0;
        }
        route.setLoadMode(mode);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.mode",
                Component.translatable(mode == WaypointGroup.LoadMode.STATIC
                        ? "waypointer.screen.group_edit.mode.static"
                        : "waypointer.screen.group_edit.mode.sequence")));
        return 1;
    }

    int runSetRadius(FabricClientCommandSource src, WaypointGroup explicit, double radius) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        route.setCustomRadius(radius);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.radius",
                formatBlocks(route.defaultRadius())));
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestItems(
            CommandContext<FabricClientCommandSource> ctx,
            SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (Identifier id : BuiltInRegistries.ITEM.keySet()) {
            String shown = id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
            if (!shown.equals("air") && (shown.startsWith(typed) || id.toString().startsWith(typed))) {
                builder.suggest(shown);
            }
        }
        return builder.buildFuture();
    }

    int runSetIcon(FabricClientCommandSource src, WaypointGroup explicit, String rawItem, boolean glint) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        if (rawItem.isEmpty()) {
            route.setIcon(RouteIcon.NONE);
            changed(route);
            routeSuccess(src, route, Component.translatable("waypointer.command.route.icon_none"));
            return 1;
        }
        String spec = RouteIcon.of(rawItem, glint);
        var item = spec.isEmpty() ? null : BuiltInRegistries.ITEM
                .getOptional(Identifier.tryParse(
                        RouteIcon.itemId(spec))).orElse(null);
        if (item == null || item == Items.AIR) {
            error(src, Component.translatable("waypointer.command.error.icon_value", rawItem));
            return 0;
        }
        route.setIcon(spec);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.icon",
                new ItemStack(item).getHoverName()));
        return 1;
    }

    int runSetSkipAhead(FabricClientCommandSource src, WaypointGroup explicit, String rawState) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        Boolean state = parseToggleState(rawState, route.skipAheadEnabled());
        if (state == null) {
            error(src, Component.translatable("waypointer.command.error.state_value", rawState));
            return 0;
        }
        route.setSkipAheadEnabled(state);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.skip_ahead",
                Component.translatable(state ? "options.on" : "options.off")));
        return 1;
    }

    int runSetColorMode(FabricClientCommandSource src, WaypointGroup explicit, String rawMode) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        String mode = rawMode == null ? "" : rawMode.trim().toLowerCase(Locale.ROOT);
        String labelKey;
        switch (mode) {
            case "color", "manual" -> {
                route.setPaintEnabled(false);
                route.setGradientMode(WaypointGroup.GradientMode.MANUAL);
                labelKey = "waypointer.screen.group_edit.color_mode.color";
            }
            case "gradient", "auto" -> {
                route.setPaintEnabled(false);
                route.setGradientMode(WaypointGroup.GradientMode.AUTO);
                labelKey = "waypointer.screen.group_edit.color_mode.gradient";
            }
            case "one", "static", "solid" -> {
                route.setPaintEnabled(false);
                route.setGradientMode(WaypointGroup.GradientMode.STATIC);
                labelKey = "waypointer.screen.group_edit.color_mode.one";
            }
            case "paint" -> {
                route.setPaintEnabled(true);
                labelKey = "waypointer.screen.group_edit.color_mode.paint";
            }
            default -> {
                error(src, Component.translatable("waypointer.command.error.color_mode_value", rawMode));
                return 0;
            }
        }
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.color_mode",
                Component.translatable(labelKey)));
        return 1;
    }

    int runSetColor(FabricClientCommandSource src, WaypointGroup explicit, String rawColor) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        Integer color = parseRgb(rawColor);
        if (color == null) {
            error(src, Component.translatable("waypointer.command.error.hex_value", rawColor));
            return 0;
        }
        route.setPaintEnabled(false);
        route.setStaticColor(color);
        route.setGradientMode(WaypointGroup.GradientMode.STATIC);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.one_color",
                formatRgb(color)));
        return 1;
    }

    int runSetGradient(FabricClientCommandSource src, WaypointGroup explicit, String rawStart, String rawEnd) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        Integer start = parseRgb(rawStart);
        Integer end = parseRgb(rawEnd);
        if (start == null || end == null) {
            error(src, Component.translatable("waypointer.command.error.hex_value",
                    start == null ? rawStart : rawEnd));
            return 0;
        }
        route.setPaintEnabled(false);
        route.setGradientStartColor(start);
        route.setGradientEndColor(end);
        route.setGradientMode(WaypointGroup.GradientMode.AUTO);
        changed(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.gradient",
                formatRgb(start), formatRgb(end)));
        return 1;
    }

    int runSetZone(FabricClientCommandSource src, WaypointGroup explicit, String rawZone) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        Zone zone = resolveZone(src, rawZone);
        if (zone == null) return 0;
        if (!WaypointerZoneCatalog.retargetRoute(route, zone.id())) {
            error(src, Component.translatable("waypointer.command.error.zone_move", route.name(),
                    zone.displayName()));
            return 0;
        }
        manager.fireDataChangedFor(route);
        routeSuccess(src, route, Component.translatable("waypointer.command.route.zone",
                WaypointerZoneCatalog.displayZoneLabel(route.zoneId())));
        return 1;
    }

    int runMove(FabricClientCommandSource src, WaypointGroup explicit, int delta) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        if (!manager.moveGroupBy(route.id(), delta)) {
            error(src, Component.translatable("waypointer.command.route.move_blocked"));
            return 0;
        }
        manager.fireDataChanged();
        int position = targets.number(route);
        // A route addressed by ID from another zone is not in this zone's numbered list.
        routeSuccess(src, route, position > 0
                ? Component.translatable("waypointer.command.route.position", position)
                : Component.translatable("waypointer.command.route.moved"));
        return 1;
    }

    int runSetFolder(FabricClientCommandSource src, WaypointGroup explicit, String reference) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        if (reference == null) {
            if (!manager.removeGroupFromFolder(route.id())) {
                error(src, Component.translatable("waypointer.command.route.no_folder"));
                return 0;
            }
            manager.fireDataChanged();
            routeSuccess(src, route, Component.translatable("waypointer.command.route.folder_cleared"));
            return 1;
        }
        RouteTargets.Lookup<RouteFolder> folder = targets.folder(reference);
        if (!folder.ok()) {
            error(src, folder.error());
            return 0;
        }
        if (!manager.assignGroupToFolder(route.id(), folder.value().id())) {
            error(src, Component.translatable("waypointer.command.error.folder_route", route.name()));
            return 0;
        }
        manager.fireDataChanged();
        routeSuccess(src, route, Component.translatable("waypointer.command.route.folder_set",
                folder.value().name()));
        return 1;
    }

    int runClearZone(FabricClientCommandSource src, boolean confirmed) {
        Zone zone = manager.currentZone();
        if (zone == null) {
            error(src, Component.translatable("waypointer.command.error.no_zone"));
            return 0;
        }
        List<WaypointGroup> here = targets.zoneRoutes();
        if (here.isEmpty()) {
            info(src, Component.translatable("waypointer.command.clear.empty", zone.displayName()));
            return 0;
        }
        if (!confirmed) {
            warn(src, Component.translatable("waypointer.command.clear.ask",
                    Counts.of("route", here.size()), zone.displayName()));
            return 0;
        }
        int cleared = clearCurrentZoneGroups(manager, true);
        success(src, Component.translatable("waypointer.command.clear.done",
                Counts.of("route", cleared), zone.displayName()));
        return cleared;
    }

    /**
     * Deletes the saved routes {@code /wp list} shows for this zone and its shared zone, in one
     * change. Temporary and runtime-only routes stay, and so does a pinned target from elsewhere.
     */
    static int clearCurrentZoneGroups(ActiveGroupManager manager, boolean confirmed) {
        Zone zone = manager.currentZone();
        if (!confirmed || zone == null) return 0;
        List<WaypointGroup> here = new RouteTargets(manager).zoneRoutes();
        manager.removeAll(here.stream().map(WaypointGroup::id).toList());
        return here.size();
    }

    int runCreateFolder(FabricClientCommandSource src, String rawName) {
        String name = RouteTargets.unquote(rawName);
        Zone zone = manager.currentZone();
        if (zone == null || name.isEmpty()) {
            error(src, Component.translatable(zone == null
                    ? "waypointer.command.error.no_zone"
                    : "waypointer.command.error.name_missing"));
            return 0;
        }
        RouteFolder folder = manager.createFolder(name, zone.id(), List.of());
        if (folder == null) {
            error(src, Component.translatable("waypointer.command.error.folder_create", name));
            return 0;
        }
        manager.fireDataChanged();
        success(src, Component.translatable("waypointer.command.folder.created", folder.name(),
                zone.displayName()));
        return 1;
    }

    int runRenameFolder(FabricClientCommandSource src, String reference, String rawName) {
        RouteTargets.Lookup<RouteFolder> folder = targets.folder(reference);
        if (!folder.ok()) {
            error(src, folder.error());
            return 0;
        }
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty() || !manager.renameFolder(folder.value().id(), name)) {
            error(src, Component.translatable("waypointer.command.error.name_missing"));
            return 0;
        }
        manager.fireDataChanged();
        success(src, Component.translatable("waypointer.command.folder.renamed",
                folder.value().name(), name));
        return 1;
    }

    int runFolderColor(FabricClientCommandSource src, String reference, String rawColor) {
        RouteTargets.Lookup<RouteFolder> folder = targets.folder(reference);
        if (!folder.ok()) {
            error(src, folder.error());
            return 0;
        }
        Integer color = parseRgb(rawColor);
        if (color == null) {
            error(src, Component.translatable("waypointer.command.error.hex_value", rawColor));
            return 0;
        }
        manager.setFolderColor(folder.value().id(), color);
        manager.fireDataChanged();
        success(src, Component.translatable("waypointer.command.folder.color",
                folder.value().name(), formatRgb(color)));
        return 1;
    }

    /** Deleting needs the folder's whole name, not a prefix, and a confirm like every other delete. */
    int runDeleteFolder(FabricClientCommandSource src, String reference, boolean confirmed) {
        RouteTargets.Lookup<RouteFolder> folder = targets.folderByExactName(reference);
        if (!folder.ok()) {
            error(src, folder.error());
            return 0;
        }
        String name = folder.value().name();
        if (!confirmed) {
            String confirm = COMMAND_PREFIX + "folder delete "
                    + StringArgumentType.escapeIfRequired(name) + " confirm";
            warn(src, Component.translatable("waypointer.command.folder.delete_ask", name,
                    suggestCommand(confirm)));
            return 0;
        }
        if (!manager.deleteFolder(folder.value().id())) {
            error(src, Component.translatable("waypointer.command.error.folder_delete", name));
            return 0;
        }
        manager.fireDataChanged();
        success(src, Component.translatable("waypointer.command.folder.deleted", name));
        return 1;
    }

    int runOpenEditor(FabricClientCommandSource src, WaypointGroup explicit) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> MinecraftCompat.setScreen(client, new GroupEditScreen(
                new WaypointerScreen(services), services, route)));
        return 1;
    }

    int runOpenAppearance(FabricClientCommandSource src, WaypointGroup explicit) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        if (!SettingsScreen.openRouteAppearance(services, route)) {
            error(src, Component.translatable("waypointer.screen.group_edit.menu.appearance.room_copy"));
            return 0;
        }
        return 1;
    }

    int runOpenZoneAppearance(FabricClientCommandSource src, String reference) {
        List<String> keys = SettingsScreen.appearanceZoneKeys(manager, config);
        String key = null;
        if (reference == null || reference.isBlank()) {
            Zone zone = manager.currentZone();
            List<String> own = zone == null ? List.of()
                    : WaypointStyles.zoneKeys(zone.id());
            if (!own.isEmpty() && keys.contains(own.getLast())) key = own.getLast();
            else if (!own.isEmpty() && keys.contains(own.getFirst())) key = own.getFirst();
        } else {
            String wanted = reference.strip().toLowerCase(Locale.ROOT);
            for (String candidate : keys) {
                if (candidate.equals(wanted) || candidate.equals(wanted.replace(' ', '_'))
                        || SettingsScreen.appearanceZoneLabel(candidate).getString().toLowerCase(Locale.ROOT).equals(wanted)) {
                    key = candidate;
                    break;
                }
            }
        }
        if (key == null) {
            error(src, Component.translatable("waypointer.command.error.appearance_zone",
                    reference == null || reference.isBlank() ? targets.zoneName() : Component.literal(reference)));
            return 0;
        }
        SettingsScreen.openZoneAppearance(services, key);
        return 1;
    }

    int runOpenPublish(FabricClientCommandSource src, WaypointGroup explicit) {
        WaypointGroup route = routeOrTarget(src, explicit);
        if (route == null) return 0;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> RoutePublishScreen.open(null, services, route));
        return 1;
    }

    /** {@code explicit} when a command named a route, otherwise the target route or an error. */
    WaypointGroup routeOrTarget(FabricClientCommandSource src, WaypointGroup explicit) {
        if (explicit != null) return explicit;
        RouteTargets.Lookup<WaypointGroup> target = targets.targetOrError();
        if (!target.ok()) error(src, target.error());
        return target.value();
    }

    void changed(WaypointGroup route) {
        manager.noteRouteEdited(route);
        manager.fireDataChanged();
    }

    private Zone resolveZone(FabricClientCommandSource src, String rawZone) {
        String cleaned = RouteTargets.unquote(rawZone);
        if (cleaned.isEmpty() || "current".equalsIgnoreCase(cleaned)) {
            Zone current = manager.currentZone();
            if (current == null) error(src, Component.translatable("waypointer.command.error.no_zone"));
            return current;
        }
        Zone zone = cleaned.indexOf(' ') >= 0 || cleaned.indexOf('\'') >= 0
                ? Zone.resolveFromDisplayName(cleaned)
                : Zone.fromId(cleaned);
        if (zone == null || Zone.UNKNOWN.id().equals(zone.id()) || !isKnownZone(zone.id())) {
            error(src, Component.translatable("waypointer.command.error.zone_unknown", cleaned));
            return null;
        }
        return zone;
    }

    /** A built-in zone, the zone the player is in, or one that already holds routes. */
    private boolean isKnownZone(String zoneId) {
        Zone current = manager.currentZone();
        if (current != null && current.id().equals(zoneId)) return true;
        for (Zone known : Zone.knownZones()) {
            if (known.id().equals(zoneId)) return true;
        }
        return manager.knownZoneIds().contains(zoneId);
    }

    static String formatBlocks(double blocks) {
        return String.format(Locale.ROOT, "%.1f", blocks);
    }

    static WaypointGroup.LoadMode parseLoadMode(String rawMode) {
        String mode = rawMode == null ? "" : rawMode.trim().toLowerCase(Locale.ROOT).replace("-", "");
        return switch (mode) {
            case "all", "showall", "static" -> WaypointGroup.LoadMode.STATIC;
            case "step", "stepbystep", "sequence", "sequenced", "seq" -> WaypointGroup.LoadMode.SEQUENCE;
            default -> null;
        };
    }

    static Boolean parseToggleState(String rawState, boolean current) {
        String state = rawState == null ? "toggle" : rawState.trim().toLowerCase(Locale.ROOT);
        return switch (state) {
            case "", "toggle", "flip" -> !current;
            case "on", "true", "yes", "1" -> true;
            case "off", "false", "no", "0" -> false;
            default -> null;
        };
    }

    static Integer parseRgb(String rawColor) {
        OptionalInt rgb = HexColor.parseRgb(rawColor);
        return rgb.isPresent() ? rgb.getAsInt() : null;
    }

    static String formatRgb(int color) {
        return HexColor.format(color);
    }
}
