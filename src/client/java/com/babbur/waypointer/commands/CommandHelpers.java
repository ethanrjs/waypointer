package com.babbur.waypointer.commands;

import com.babbur.waypointer.chat.CommandLinks;
import com.babbur.waypointer.chat.WaypointerChatFeedback;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.WaypointGroup;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Locale;

public final class CommandHelpers {

    /** Commands that chat links run or suggest. */
    static final String COMMAND_PREFIX = CommandLinks.PREFIX;

    private CommandHelpers() {}

    public static void suggestText(SuggestionsBuilder builder, String value, String tooltip) {
        suggestText(builder, value, Component.literal(tooltip));
    }

    public static void suggestText(SuggestionsBuilder builder, String value, Component tooltip) {
        if (value == null || value.isBlank()) return;
        if (value.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase())) {
            builder.suggest(value, tooltip);
        }
    }

    /** Gray where the message sets no colour of its own. */
    static void info(FabricClientCommandSource source, Component message) {
        source.sendFeedback(WaypointerChatFeedback.suppress(
                Component.empty().withStyle(ChatFormatting.GRAY).append(message)));
    }

    static void success(FabricClientCommandSource source, Component message) {
        source.sendFeedback(WaypointerChatFeedback.suppress(
                message.copy().withStyle(ChatFormatting.GREEN)));
    }

    static void warn(FabricClientCommandSource source, Component message) {
        source.sendFeedback(WaypointerChatFeedback.suppress(
                message.copy().withStyle(ChatFormatting.YELLOW)));
    }

    static void error(FabricClientCommandSource source, Component message) {
        source.sendError(WaypointerChatFeedback.suppress(
                message.copy().withStyle(ChatFormatting.RED)));
    }

    /** The command as underlined text that puts it in the chat box when clicked. */
    static MutableComponent suggestCommand(String command) {
        return Component.literal(command).withStyle(style -> style
                .withUnderlined(true)
                .withClickEvent(new ClickEvent.SuggestCommand(command)));
    }

    static MutableComponent routeName(WaypointGroup route) {
        String name = route == null || route.name().isBlank() ? "?" : route.name();
        if (route == null) return Component.literal(name).withStyle(ChatFormatting.AQUA);
        String id = RouteIds.routeId(route);
        return Component.literal(id == null ? name : name + " (" + id + ")").withStyle(Style.EMPTY
                .withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent.RunCommand(COMMAND_PREFIX + "gui "
                        + StringArgumentType.escapeIfRequired(id == null ? route.id() : id)))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.translatable("waypointer.command.route.open_hover"))));
    }

    static void routeSuccess(FabricClientCommandSource source, WaypointGroup route, Component message) {
        source.sendFeedback(WaypointerChatFeedback.suppress(Component.empty()
                .append(routeName(route))
                .append(Component.literal(" › ").withStyle(ChatFormatting.DARK_GRAY))
                .append(message.copy().withStyle(ChatFormatting.GREEN))));
    }
}
