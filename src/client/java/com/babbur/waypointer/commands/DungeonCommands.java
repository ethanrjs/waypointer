package com.babbur.waypointer.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.codec.ImportFailures;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.codec.DungeonRoomShareCodec;
import com.babbur.waypointer.codec.DungeonRouteImporter;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.DungeonRoutePacks;
import com.babbur.waypointer.work.CodecWorker;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.babbur.waypointer.commands.CommandHelpers.error;
import static com.babbur.waypointer.commands.CommandHelpers.info;
import static com.babbur.waypointer.commands.CommandHelpers.success;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public final class DungeonCommands {

    private static final int MAX_LISTED_ROOMS = 8;

    private final ActiveGroupManager manager;
    private final Runnable openDungeonRooms;

    /** {@code openDungeonRooms} opens the main menu on the dungeon rooms (bare {@code /wpd}). */
    public DungeonCommands(ActiveGroupManager manager, Runnable openDungeonRooms) {
        this.manager = manager;
        this.openDungeonRooms = openDungeonRooms;
    }

    public void install() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> register(dispatcher));
    }

    void register(CommandDispatcher<FabricClientCommandSource> d) {
        LiteralArgumentBuilder<FabricClientCommandSource> cmd = literal("wpd")
                .executes(ctx -> openDungeonGui())
                .then(literal("import")
                        .then(argument("file", StringArgumentType.greedyString())
                                .executes(ctx -> runImport(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "file")))));
        LiteralCommandNode<FabricClientCommandSource> canonical = d.register(cmd);
        d.register(literal("waypointer-dungeon")
                .executes(ctx -> openDungeonGui())
                .redirect(canonical));
    }

    private int openDungeonGui() {
        Minecraft.getInstance().execute(openDungeonRooms);
        return 1;
    }

    private int runImport(FabricClientCommandSource src, String rawPath) {
        Path file;
        try {
            file = ImportFiles.resolve(rawPath);
        } catch (InvalidPathException invalidPath) {
            error(src, Component.translatable(
                    "waypointer.command.import.failed", invalidPath.getReason()));
            return 0;
        }
        if (file == null) {
            error(src, Component.translatable(
                    "waypointer.dungeon.command.import.file_not_found", rawPath));
            return 0;
        }

        if (!CodecWorker.run(() -> readImportFile(file, ImportFiles.MAX_BYTES),
                loaded -> finishImport(src, file, loaded))) {
            error(src, Component.translatable("waypointer.codec.busy"));
            return 0;
        }
        return 1;
    }

    static ImportReadResult readImportFile(Path file, int maxBytes) {
        byte[] bytes;
        try (InputStream input = Files.newInputStream(file)) {
            bytes = input.readNBytes(maxBytes + 1);
        } catch (IOException readFailure) {
            Waypointer.LOGGER.warn("Could not read dungeon route file {}", file, readFailure);
            return new ImportReadResult(null, Component.translatable(
                    "waypointer.dungeon.command.import.unreadable"), true);
        }
        if (bytes.length > maxBytes) {
            return new ImportReadResult(null, Component.translatable(
                    "waypointer.dungeon.command.import.too_large", maxBytes), true);
        }
        String payload = new String(bytes, StandardCharsets.UTF_8);
        try {
            return new ImportReadResult(decodeImportPayload(payload), null, false);
        } catch (WrongShareKind wrongKind) {
            return new ImportReadResult(null, Component.translatable(wrongKind.translationKey), false);
        } catch (IllegalArgumentException invalidPayload) {
            // A damaged code gets the plain explanation; the decoder detail goes to the log.
            String key = ImportFailures.record("dungeon file", payload, invalidPayload).translationKey(payload);
            return new ImportReadResult(null, key != null
                    ? Component.translatable(key)
                    : Component.translatable("waypointer.dungeon.command.import.invalid",
                            String.valueOf(invalidPayload.getMessage())), false);
        }
    }

    /** A Waypointer share of another kind than dungeon routes. */
    static final class WrongShareKind extends IllegalArgumentException {
        final String translationKey;

        private WrongShareKind(String translationKey, String detail) {
            super(detail);
            this.translationKey = translationKey;
        }
    }

    static DungeonRouteImporter.Result decodeImportPayload(String payload) {
        IllegalArgumentException legacyFailure;
        try {
            return DungeonRouteImporter.parse(payload);
        } catch (IllegalArgumentException failure) {
            legacyFailure = failure;
        }

        UniversalShareCodec.Decoded decoded;
        try {
            decoded = UniversalShareCodec.decode(payload);
        } catch (IllegalArgumentException universalFailure) {
            if (looksLikeTypedWaypointerShare(payload)) throw universalFailure;
            throw legacyFailure;
        }
        if (decoded instanceof UniversalShareCodec.DungeonRoutes dungeonRoutes) {
            return dungeonRoutes.result();
        }
        if (decoded instanceof UniversalShareCodec.Configuration) {
            throw new WrongShareKind("waypointer.dungeon.command.import.wrong_kind.config",
                    "expected a dungeon route code, got a configuration code");
        }
        if (decoded instanceof UniversalShareCodec.CatalogReference) {
            throw new WrongShareKind("waypointer.dungeon.command.import.wrong_kind.catalog",
                    "expected a dungeon route code, got a catalog route link");
        }
        throw new WrongShareKind("waypointer.dungeon.command.import.wrong_kind.waypoints",
                "expected a dungeon route code, got a waypoint route code");
    }

    private static boolean looksLikeTypedWaypointerShare(String payload) {
        if (payload == null) return false;
        String text = payload.trim();
        if (text.startsWith("```") && text.endsWith("```") && text.length() >= 6) {
            int bodyStart = 3;
            int newline = text.indexOf('\n', bodyStart);
            if (newline >= 0) bodyStart = newline + 1;
            String body = text.substring(bodyStart, text.length() - 3).strip();
            if (!body.isEmpty()) text = body;
        }
        return text.startsWith("WP:") || text.startsWith("WPC:");
    }

    private void finishImport(FabricClientCommandSource src, Path file, ImportReadResult loaded) {
        if (loaded == null) {
            error(src, Component.translatable("waypointer.command.import.failed",
                    Component.translatable("waypointer.dungeon.command.import.unexpected")));
            return;
        }
        if (loaded.error() != null) {
            error(src, loaded.readFailure()
                    ? Component.translatable(
                            "waypointer.dungeon.command.import.read_failed", file, loaded.error())
                    : Component.translatable("waypointer.command.import.failed", loaded.error()));
            return;
        }

        DungeonRouteImporter.Result result = loaded.result();
        String fileName = file.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        List<WaypointGroup> routes = DungeonRoomRouteLibrary.installRoutes(manager, result.groups(),
                DungeonRoutePacks.importedPack(fileName));
        reportImportedRoutes(src, result, routes);
    }

    static void reportImportedRoutes(FabricClientCommandSource src,
                                     DungeonRouteImporter.Result result,
                                     List<WaypointGroup> routes) {
        if (routes.isEmpty()) {
            error(src, Component.translatable(
                    "waypointer.dungeon.command.import.no_usable_routes"));
        } else {
            success(src, Component.translatable(
                    "waypointer.dungeon.command.import.success",
                    DungeonRoomShareCodec.waypointCount(routes), routes.size(),
                    importFormatLabel(result.format())));
            info(src, Component.translatable(
                    "waypointer.dungeon.routes.existing_disabled"));
        }
        if (result.skippedVariants() > 0) {
            info(src, Component.translatable(
                    "waypointer.dungeon.command.import.skipped_variants",
                    result.skippedVariants()));
        }
        if (!result.unmatchedRooms().isEmpty()) {
            info(src, Component.translatable(
                    "waypointer.dungeon.command.import.unmatched_rooms",
                    result.unmatchedRooms().size(),
                    summarizeNames(result.unmatchedRooms())));
        }
    }

    record ImportReadResult(DungeonRouteImporter.Result result,
                            Component error, boolean readFailure) {}

    private static Component importFormatLabel(DungeonRouteImporter.Format format) {
        return switch (format) {
            case WAYPOINTER -> Component.translatable(
                    "waypointer.dungeon.command.import.format.waypointer");
            case SECRET_ROUTES -> Component.translatable(
                    "waypointer.dungeon.command.import.format.secret_routes");
            case ODIN_PACK -> Component.translatable(
                    "waypointer.dungeon.command.import.format.odin");
        };
    }

    private static Component summarizeNames(List<String> names) {
        int shown = Math.min(names.size(), MAX_LISTED_ROOMS);
        String listed = String.join(", ", names.subList(0, shown));
        if (names.size() == shown) return Component.literal(listed);
        return Component.translatable("waypointer.dungeon.command.import.more_rooms",
                listed, names.size() - shown);
    }
}
