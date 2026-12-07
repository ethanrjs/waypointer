package com.babbur.waypointer.screen;

import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.WaypointGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Toasts for import results. {@code source} is an origin id such as "clipboard" or "file:name". */
public final class ImportFeedback {

    private static final String FILE_SOURCE_PREFIX = "file:";

    private ImportFeedback() {}

    /** The import's origin as the player reads it, translated where the origin is a known id. */
    static Component sourceLabel(String source) {
        if (source.startsWith(FILE_SOURCE_PREFIX)) {
            return Component.translatable("waypointer.import.source.file", source.substring(FILE_SOURCE_PREFIX.length()));
        }
        return switch (source) {
            case "clipboard" -> Component.translatable("waypointer.import.source.clipboard");
            case "chat" -> Component.translatable("waypointer.import.source.chat");
            case "argument" -> Component.translatable("waypointer.import.source.argument");
            default -> Component.literal(source);
        };
    }

    public static void success(List<WaypointGroup> imported, String source) {
        if (imported == null || imported.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;

        WaypointGroup first = imported.get(0);
        Component body = Component.translatable(imported.size() == 1
                ? "waypointer.import.success.one"
                : "waypointer.import.success.many",
                imported.size() == 1 ? first.name() : imported.size(),
                first.waypoints().size());

        SystemToast.addOrUpdate(
                MinecraftCompat.toastManager(mc),
                SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                source == null
                        ? Component.translatable("waypointer.import.success.title")
                        : Component.translatable("waypointer.import.success.title.source", sourceLabel(source)),
                body);
    }

    public static void successDungeonRoutes(int roomCount, int waypointCount, String source) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;

        SystemToast.addOrUpdate(
                MinecraftCompat.toastManager(mc),
                SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                source == null
                        ? Component.translatable("waypointer.import.dungeon.title")
                        : Component.translatable("waypointer.import.dungeon.title.source", sourceLabel(source)),
                Component.translatable("waypointer.import.dungeon.body",
                        roomCount, waypointCount));
    }

    public static void successConfig(int changedSettings, String source) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;

        SystemToast.addOrUpdate(
                MinecraftCompat.toastManager(mc),
                SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                source == null
                        ? Component.translatable("waypointer.import.config.title")
                        : Component.translatable("waypointer.import.config.title.source", sourceLabel(source)),
                Component.translatable(changedSettings == 1
                        ? "waypointer.import.config.body.one"
                        : "waypointer.import.config.body.many", changedSettings));
    }

    public static void failure(String reason) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        SystemToast.addOrUpdate(
                MinecraftCompat.toastManager(mc),
                SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                Component.translatable("waypointer.import.failed.title"),
                reason == null
                        ? Component.translatable("waypointer.import.failed.empty")
                        : Component.literal(reason));
    }
}
