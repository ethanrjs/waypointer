package com.babbur.waypointer.commands;

import com.babbur.waypointer.dungeon.data.DungeonRoomShareCodec;
import com.babbur.waypointer.dungeon.data.DungeonRouteImporter;
import com.babbur.waypointer.i18n.Counts;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.chat.ChatImportCache;
import com.babbur.waypointer.chat.WaypointerChatFeedback;
import com.babbur.waypointer.codec.RouteLibraryMetadata;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.codec.WaypointImporter;
import com.babbur.waypointer.color.RouteColorPolicy;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.compat.SafeClipboard;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.debug.ConfigChangeHistory;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.RelativePlacement;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.DungeonRoutePacks;
import com.babbur.waypointer.screen.CatalogRouteInstallScreen;
import com.babbur.waypointer.screen.CodecWorker;
import com.babbur.waypointer.screen.ConfigImportConfirmation;
import com.babbur.waypointer.screen.ImportFeedback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.babbur.waypointer.commands.CommandHelpers.*;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

final class WaypointerShareCommands {

    static final String COPY_PENDING_COMMAND = "/waypointer export copypending";
    private static volatile String pendingCopy;

    private static final int IMPORT_FILE_MAX_BYTES = 8 * 1024 * 1024;

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final ChatImportCache chatImportCache;
    private final RouteExportScheduler routeExportScheduler;
    private final ConfigImportConfirmationPresenter configImportConfirmationPresenter;

    WaypointerShareCommands(ActiveGroupManager manager, WaypointerConfig config,
                            ChatImportCache chatImportCache) {
        this(manager, config, chatImportCache, WaypointerShareCommands::scheduleRouteExport,
                WaypointerShareCommands::showConfigImportConfirmation);
    }

    WaypointerShareCommands(ActiveGroupManager manager, WaypointerConfig config,
                            ChatImportCache chatImportCache,
                            RouteExportScheduler routeExportScheduler) {
        this(manager, config, chatImportCache, routeExportScheduler,
                WaypointerShareCommands::showConfigImportConfirmation);
    }

    WaypointerShareCommands(ActiveGroupManager manager, WaypointerConfig config,
                            ChatImportCache chatImportCache,
                            RouteExportScheduler routeExportScheduler,
                            ConfigImportConfirmationPresenter configImportConfirmationPresenter) {
        this.manager = manager;
        this.config = config;
        this.chatImportCache = chatImportCache;
        this.routeExportScheduler = Objects.requireNonNull(
                routeExportScheduler, "routeExportScheduler");
        this.configImportConfirmationPresenter = Objects.requireNonNull(
                configImportConfirmationPresenter, "configImportConfirmationPresenter");
    }

    int runExport(FabricClientCommandSource src, WaypointCodec.Options opts) {
        List<WaypointGroup> toExport = cliExportGroups(manager);
        if (toExport.isEmpty()) {
            info(src, Component.translatable(
                    "waypointer.command.export.no_active_route"));
            return 0;
        }
        return scheduleExport(src, toExport, opts, false);
    }

    int runExportRoutes(FabricClientCommandSource src, WaypointCodec.Options opts) {
        List<WaypointGroup> toExport = cliBulkExportGroups(manager);
        if (toExport.isEmpty()) {
            info(src, Component.translatable(
                    "waypointer.command.export.no_bulk_routes"));
            return 0;
        }
        return scheduleExport(src, toExport, opts, true);
    }

    int runExportIds(FabricClientCommandSource src, String ids, WaypointCodec.Options opts) {
        ExportSelection selection = exportSelection(manager, ids);
        if (selection.error() != null) {
            error(src, selection.error());
            return 0;
        }
        return scheduleExport(src, selection.groups(), opts, selection.groups().size() > 1);
    }

    record ExportSelection(List<WaypointGroup> groups, Component error) {
        static ExportSelection failed(Component error) {
            return new ExportSelection(List.of(), error);
        }
    }

    /** Routes and single waypoints named by IDs such as {@code @mod1 @mod2#15}, in the order given. */
    static ExportSelection exportSelection(ActiveGroupManager manager, String ids) {
        List<WaypointGroup> groups = new ArrayList<>();
        for (String id : (ids == null ? "" : ids.trim()).split("[\\s,]+")) {
            if (id.isEmpty()) continue;
            RouteIds.Reference reference = RouteIds.parse(id);
            if (reference != null && reference.hasWaypoint()) {
                RouteTargets.Lookup<RouteTargets.WaypointAt> waypoint = RouteTargets.waypointById(manager, id);
                if (!waypoint.ok()) return ExportSelection.failed(waypoint.error());
                groups.add(singleWaypointRoute(waypoint.value().route(), waypoint.value().index()));
                continue;
            }
            RouteTargets.Lookup<WaypointGroup> route = RouteTargets.routeById(manager, id);
            if (!route.ok()) return ExportSelection.failed(route.error());
            if (groups.stream().noneMatch(group -> group == route.value())) groups.add(route.value());
        }
        if (groups.isEmpty()) {
            return ExportSelection.failed(Component.translatable("waypointer.command.error.route_id_missing"));
        }
        return new ExportSelection(List.copyOf(groups), null);
    }

    static WaypointGroup singleWaypointRoute(WaypointGroup route, int index) {
        WaypointGroup copy = route.exportSnapshot();
        Waypoint chosen = route.get(index).withSubwaypoint(false);
        for (int i = copy.size() - 1; i >= 0; i--) copy.remove(i);
        copy.add(chosen);
        copy.setName(route.name() + " " + route.displayIndexLabel(index));
        return copy;
    }

    private int scheduleExport(FabricClientCommandSource src,
                               List<WaypointGroup> toExport,
                               WaypointCodec.Options opts,
                               boolean preserveFolderMetadata) {
        WaypointCodec.Options effectiveOptions = productOptionsForGroups(toExport, opts);
        RouteLibraryMetadata metadata = RouteLibraryMetadata.captureForExport(
                manager, toExport, preserveFolderMetadata);
        List<WaypointGroup> snapshot = toExport.stream()
                .map(WaypointGroup::exportSnapshot)
                .toList();
        info(src, Component.translatable("waypointer.command.export.exporting"));
        if (!routeExportScheduler.schedule(snapshot, effectiveOptions, metadata,
                payload -> finishExport(src, snapshot.size(), payload, effectiveOptions))) {
            codecBusy(src);
            return 0;
        }
        return snapshot.size();
    }

    private static WaypointCodec.Options productOptionsForGroups(
            List<WaypointGroup> groups, WaypointCodec.Options options) {
        if (options.isBareCoordinateProjection()
                || options.includeNames
                || options.includeColors
                || options.includeRadii
                || options.includeWaypointFlags
                || options.includeGroupMeta
                || options.includeZone
                || !options.label.isEmpty()
                || groups == null
                || groups.isEmpty()
                || groups.stream().anyMatch(group -> group == null
                        || group.routeKind() != WaypointGroup.RouteKind.REGULAR)) {
            return options;
        }
        return WaypointCodec.Options.BARE_COORDINATES;
    }

    private static boolean scheduleRouteExport(
            List<WaypointGroup> groups,
            WaypointCodec.Options options,
            RouteLibraryMetadata metadata,
            Consumer<String> completion) {
        return CodecWorker.run(
                () -> UniversalShareCodec.encodeWaypoints(groups, options, metadata), completion);
    }

    static void finishExport(FabricClientCommandSource src, int routeCount,
                                     String payload, WaypointCodec.Options options) {
        if (payload == null) {
            error(src, Component.translatable(
                    "waypointer.command.export.failed", "unexpected encoding failure"));
            return;
        }
        boolean copied = setClipboard(payload);
        MutableComponent line = exportSuccessMessage(routeCount, payload, options, copied);
        src.sendFeedback(WaypointerChatFeedback.suppress(line));
    }

    int runExportConfig(FabricClientCommandSource src) {
        WaypointerConfig snapshot = new WaypointerConfig();
        snapshot.replaceShareableSettingsWith(config);
        if (!CodecWorker.run(() -> UniversalShareCodec.encodeConfig(snapshot),
                payload -> finishConfigExport(src, payload))) {
            codecBusy(src);
            return 0;
        }
        return 1;
    }

    static void finishConfigExport(FabricClientCommandSource src, String payload) {
        if (payload == null) {
            error(src, Component.translatable(
                    "waypointer.command.export.failed", "unexpected encoding failure"));
            return;
        }
        boolean copied = setClipboard(payload);
        MutableComponent line = Component.translatableWithFallback("waypointer.command.export.config_done",
                "Exported config code (%s characters).", payload.length())
                .withStyle(ChatFormatting.GREEN);
        appendCopyResult(line, copied, payload);
        info(src, line);
    }

    private static void appendCopyResult(MutableComponent line, boolean copied, String payload) {
        if (copied) {
            line.append(Component.literal(" ")).append(Component.translatableWithFallback(
                    "waypointer.command.export.copied", "Copied to clipboard.").withStyle(ChatFormatting.GRAY));
        } else {
            line.append(Component.literal(" ")).append(Component.translatableWithFallback(
                    "waypointer.command.export.copy", "Copy")
                    .withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                            .withClickEvent(manualCopyAction(payload))));
        }
    }

    int runExportDungeon(FabricClientCommandSource src) {
        List<WaypointGroup> routes = manager.allGroups().stream()
                .filter(group -> group != null && !group.temp() && !group.runtimeOnly()
                        && group.routeKind() == WaypointGroup.RouteKind.DUNGEON)
                .sorted(Comparator.comparing((WaypointGroup group) ->
                        group.name().toLowerCase(Locale.ROOT)).thenComparing(WaypointGroup::id))
                .map(WaypointGroup::exportSnapshot)
                .toList();
        if (routes.isEmpty()) {
            info(src, Component.translatableWithFallback("waypointer.command.export.no_dungeon_routes",
                    "No dungeon routes are available to export."));
            return 0;
        }

        int waypoints = DungeonRoomShareCodec
                .waypointCount(routes);
        if (!CodecWorker.run(() -> UniversalShareCodec.encodeDungeon(routes),
                payload -> finishDungeonExport(src, routes.size(), waypoints, payload))) {
            codecBusy(src);
            return 0;
        }
        return routes.size();
    }

    static void finishDungeonExport(FabricClientCommandSource src, int definitionCount,
                                            int waypoints, String payload) {
        if (payload == null) {
            error(src, Component.translatable(
                    "waypointer.command.export.failed", "unexpected encoding failure"));
            return;
        }
        boolean copied = setClipboard(payload);
        MutableComponent line = Component.translatableWithFallback("waypointer.command.export.dungeon_done",
                "Exported dungeon routes (rooms: %1$s, waypoints: %2$s, %3$s characters).",
                definitionCount, waypoints, payload.length())
                .withStyle(ChatFormatting.GREEN);
        appendCopyResult(line, copied, payload);
        info(src, line);
    }

    static MutableComponent exportSuccessMessage(int routeCount, String payload,
                                                 WaypointCodec.Options options, boolean copied) {
        MutableComponent line = Component.translatable(
                        "waypointer.command.export.success",
                        Counts.of("route", routeCount), payload.length())
                .withStyle(ChatFormatting.GREEN);
        if (options.isBareCoordinateProjection()) {
            line.append(Component.translatable(
                    "waypointer.command.export.coordinates_only")
                    .withStyle(ChatFormatting.GRAY));
        } else if (!options.includeNames) {
            line.append(Component.translatable(
                    "waypointer.command.export.without_names")
                    .withStyle(ChatFormatting.GRAY));
        }
        if (copied) {
            line.append(Component.translatable(
                    "waypointer.command.export.copied")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            line.append(Component.translatable("waypointer.command.export.copy")
                    .withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                            .withClickEvent(manualCopyAction(payload))));
        }
        return line;
    }

    static List<WaypointGroup> cliExportGroups(ActiveGroupManager manager) {
        if (manager == null) return List.of();
        WaypointGroup target = manager.targetRoute();
        return target == null || target.isEmpty() || target.temp() || target.runtimeOnly()
                ? List.of()
                : List.of(target);
    }

    static List<WaypointGroup> cliBulkExportGroups(ActiveGroupManager manager) {
        if (manager == null) return List.of();
        return manager.allGroups().stream()
                .filter(group -> group != null
                        && !group.temp()
                        && !group.runtimeOnly()
                        && group.routeKind() == WaypointGroup.RouteKind.REGULAR)
                .toList();
    }

    @FunctionalInterface
    interface RouteExportScheduler {
        boolean schedule(List<WaypointGroup> groups,
                         WaypointCodec.Options options,
                         RouteLibraryMetadata metadata,
                         Consumer<String> completion);
    }

    @FunctionalInterface
    interface ConfigImportConfirmationPresenter {
        void present(WaypointerConfig current, WaypointerConfig imported,
                     Consumer<ConfigImportConfirmation.Outcome> completion);
    }

    @FunctionalInterface
    interface CatalogReferencePresenter {
        void present(String routeId);
    }

    private CatalogReferencePresenter catalogReferencePresenter =
            WaypointerShareCommands::openCatalogReference;

    void setCatalogReferencePresenter(CatalogReferencePresenter presenter) {
        this.catalogReferencePresenter = Objects.requireNonNull(presenter, "presenter");
    }

    private static void openCatalogReference(String routeId) {
        Minecraft minecraft = Minecraft.getInstance();
        CatalogRouteInstallScreen.open(MinecraftCompat.screen(minecraft), routeId);
    }

    int runImportFromClipboard(FabricClientCommandSource src) {
        String text = getClipboard();
        if (text == null || text.isBlank()) {
            error(src, Component.translatable(
                    "waypointer.command.import.clipboard_empty",
                    WaypointCodec.MAGIC));
            return 0;
        }
        return scheduleImport(src, text, "clipboard");
    }

    int runImportFile(FabricClientCommandSource src, String rawPath) {
        String cleaned = stripQuotes(rawPath).trim();
        if (cleaned.isEmpty()) {
            error(src, Component.translatable(
                    "waypointer.command.import.file_usage"));
            return 0;
        }

        Path path;
        try {
            path = Path.of(cleaned);
        } catch (InvalidPathException e) {
            error(src, Component.translatable(
                    "waypointer.command.import.invalid_path", e.getReason()));
            return 0;
        }
        String origin = "file:" + path.getFileName();
        Zone targetZone = manager.currentZone();
        if (!CodecWorker.run(() -> WaypointCommandImport.readAndDecode(
                        path, IMPORT_FILE_MAX_BYTES),
                result -> finishImport(src, result, origin, targetZone))) {
            codecBusy(src);
            return 0;
        }
        return 1;
    }

    static String stripQuotes(String s) {
        if (s.length() >= 2 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    int runImportChat(FabricClientCommandSource src, String handle) {
        return runImportChatTyped(src, handle, null);
    }

    int runImportChatTyped(FabricClientCommandSource src, String handle,
                           UniversalShareCodec.Type expectedType) {
        String codec = chatImportCache.get(handle);
        if (codec == null) {
            error(src, Component.translatable(
                    "waypointer.command.import.expired"));
            return 0;
        }
        return scheduleImport(src, codec, "chat", expectedType);
    }

    int runImportArgument(FabricClientCommandSource src, String payload) {
        String cached = chatImportCache.get(payload);
        if (cached != null) {
            return scheduleImport(src, cached, "chat");
        }
        return scheduleImport(src, payload, "argument");
    }

    int scheduleImport(FabricClientCommandSource src, String payload, String origin) {
        return scheduleImport(src, payload, origin, null);
    }

    int runImportRelativeFromClipboard(FabricClientCommandSource src) {
        String text = getClipboard();
        if (text == null || text.isBlank()) {
            error(src, Component.translatable(
                    "waypointer.command.import.clipboard_empty",
                    WaypointCodec.MAGIC));
            return 0;
        }
        return scheduleRelativeImport(src, text, "clipboard");
    }

    int runImportRelativeArgument(FabricClientCommandSource src, String payload) {
        String cached = chatImportCache.get(payload);
        return scheduleRelativeImport(src, cached != null ? cached : payload, cached != null ? "chat" : "argument");
    }

    /**
     * /wp import relative: imports routes so the first waypoint lands on the block the player is
     * standing on (where they stood when they ran the command), keeping the routes' shape.
     */
    int scheduleRelativeImport(FabricClientCommandSource src, String payload, String origin) {
        Zone targetZone = manager.currentZone();
        var position = src.getPosition();
        int x = (int) Math.floor(position.x);
        int y = (int) Math.floor(position.y) - 1;
        int z = (int) Math.floor(position.z);
        if (!CodecWorker.run(() -> WaypointImporter.relativeImport(() -> WaypointCommandImport.decode(payload)),
                result -> finishRelativeImport(src, result, origin, targetZone, x, y, z))) {
            codecBusy(src);
            return 0;
        }
        return 1;
    }

    void finishRelativeImport(FabricClientCommandSource src, WaypointCommandImport.Result result,
                              String origin, Zone targetZone, int x, int y, int z) {
        if (result != null && result.error() == null) {
            if (!(result.decoded() instanceof UniversalShareCodec.Waypoints waypoints)) {
                error(src, Component.translatable("waypointer.command.import.relative.routes_only"));
                return;
            }
            List<WaypointGroup> groups = waypoints.result().groups();
            if (!RelativePlacement.placeFirstWaypointAt(groups, x, y, z)
                    && groups.stream().anyMatch(group -> !group.isEmpty())) {
                error(src, Component.translatable("waypointer.command.import.relative.out_of_range"));
                return;
            }
        }
        finishImport(src, result, origin, targetZone, null);
    }

    int scheduleImport(FabricClientCommandSource src, String payload, String origin,
                       UniversalShareCodec.Type expectedType) {
        Zone targetZone = manager.currentZone();
        if (!CodecWorker.run(() -> WaypointCommandImport.decode(payload),
                result -> finishImport(src, result, origin, targetZone, expectedType))) {
            codecBusy(src);
            return 0;
        }
        return 1;
    }

    static String failureMessage(Exception failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? "invalid import data" : message;
    }

    void finishImport(FabricClientCommandSource src, WaypointCommandImport.Result result,
                              String origin,
                              Zone targetZone) {
        finishImport(src, result, origin, targetZone, null);
    }

    void finishImport(FabricClientCommandSource src, WaypointCommandImport.Result result,
                      String origin, Zone targetZone,
                      UniversalShareCodec.Type expectedType) {
        if (result == null) {
            error(src, Component.translatable("waypointer.import.error.invalid"));
            return;
        }
        if (result.error() != null) {
            // Chat already says what went wrong; a second, vaguer toast only adds noise.
            error(src, result.error());
            return;
        }

        UniversalShareCodec.Decoded decoded = result.decoded();
        if (expectedType != null && decoded.type() != expectedType) {
            error(src, Component.translatable("waypointer.command.import.wrong_type",
                    expectedType.name().toLowerCase(Locale.ROOT),
                    decoded.type().name().toLowerCase(Locale.ROOT)));
            return;
        }
        if (decoded instanceof UniversalShareCodec.CatalogReference reference) {
            try {
                catalogReferencePresenter.present(reference.routeId());
            } catch (RuntimeException failure) {
                error(src, Component.translatable(
                        "waypointer.command.import.catalog.open_failed"));
            }
            return;
        }
        if (decoded instanceof UniversalShareCodec.Configuration configuration) {
            requestConfigImportConfirmation(src, configuration.config(), origin);
            return;
        }
        if (decoded instanceof UniversalShareCodec.DungeonRoutes dungeonRoutes) {
            importDungeonRoutes(src, dungeonRoutes.result(), origin);
            return;
        }

        WaypointImporter.ImportResult imported = ((UniversalShareCodec.Waypoints) decoded).result();
        installWaypointImport(src, imported, origin, targetZone);
    }

    private void installWaypointImport(FabricClientCommandSource src,
                                       WaypointImporter.ImportResult imported,
                                       String origin, Zone targetZone) {
        int retargeted = retargetUnknownGroups(imported.groups(), targetZone);
        if (imported.libraryMetadata().isEmpty()) {
            RouteColorPolicy.applyImportedRouteDefaults(imported.groups(), config);
        }

        manager.addAll(imported.groups());
        imported.libraryMetadata().installFolders(manager, imported.groups());
        String focusGroupId = imported.groups().isEmpty()
                ? null : imported.groups().getFirst().id();
        success(src, importSuccessMessage(
                imported.groups().size(), origin, imported.source(),
                retargeted, targetZone, imported.label(), focusGroupId));

        ImportFeedback.success(imported.groups(), origin);
    }

    private void requestConfigImportConfirmation(FabricClientCommandSource src,
                                                  WaypointerConfig imported,
                                                  String origin) {
        info(src, Component.translatable("waypointer.command.import.config.review", origin));
        try {
            configImportConfirmationPresenter.present(config, imported, outcome -> {
                if (!outcome.confirmed()) {
                    info(src, Component.translatable(
                            "waypointer.command.import.config.cancelled", origin));
                    return;
                }
                ConfigChangeHistory.recordBulk("Imported config code ("
                        + outcome.changedSettings() + " changed)");
                success(src, Component.translatable(outcome.changedSettings() == 1
                                ? "waypointer.command.import.config.imported.one"
                                : "waypointer.command.import.config.imported.many",
                        origin, outcome.changedSettings()));
            });
        } catch (RuntimeException failure) {
            error(src, Component.translatable(
                    "waypointer.command.import.config.confirm_failed"));
        }
    }

    private static void showConfigImportConfirmation(
            WaypointerConfig current, WaypointerConfig imported,
            Consumer<ConfigImportConfirmation.Outcome> completion) {
        Minecraft minecraft = Minecraft.getInstance();
        ConfigImportConfirmation.open(MinecraftCompat.screen(minecraft),
                current, imported, completion);
    }

    static MutableComponent importSuccessMessage(int routeCount, String origin, Object source,
                                                 int retargeted, Zone targetZone, String label) {
        return importSuccessMessage(routeCount, origin, source, retargeted, targetZone, label, null);
    }

    static MutableComponent importSuccessMessage(int routeCount, String origin, Object source,
                                                 int retargeted, Zone targetZone, String label,
                                                 String focusGroupId) {
        MutableComponent line = Component.translatable(
                        "waypointer.command.import.success", routeCount, origin, source)
                .withStyle(ChatFormatting.GREEN);
        if (retargeted > 0 && targetZone != null) {
            line.append(Component.literal(" \u00B7 ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.translatable(
                            retargeted == 1
                                    ? "waypointer.command.import.retargeted.one"
                                    : "waypointer.command.import.retargeted.many",
                            retargeted, targetZone.displayName())
                            .withStyle(ChatFormatting.GRAY));
        }
        if (label != null && !label.isEmpty()) {
            line.append(Component.literal(" \u00B7 ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.translatable(
                            "waypointer.command.import.label",
                            Component.literal(label).withStyle(ChatFormatting.WHITE))
                            .withStyle(ChatFormatting.GRAY));
        }
        if (routeCount > 0) {
            line.append(Component.literal(" \u00B7 ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(importEditorOpenComponent(false, focusGroupId));
        }
        return line;
    }

    static void codecBusy(FabricClientCommandSource src) {
        error(src, Component.translatable("waypointer.codec.busy"));
    }

    int importDungeonRoutes(FabricClientCommandSource src,
                                    DungeonRouteImporter.Result result,
                                    String origin) {
        List<WaypointGroup> routes = DungeonRoomRouteLibrary.installRoutes(manager, result.groups(),
                DungeonRoutePacks.importedPack(result.format()));
        int imported = routes.size();
        int waypoints = DungeonRoomShareCodec
                .waypointCount(routes);
        DungeonCommands.reportImportedRoutes(src, result, routes);
        if (imported == 0) {
            ImportFeedback.failure(Component.translatable(
                    "waypointer.dungeon.command.import.no_usable_routes").getString());
            return 0;
        }
        ImportFeedback.successDungeonRoutes(DungeonRoomRouteLibrary.secretRoomCount(routes), waypoints, origin);
        info(src, importEditorHintComponent(true, routes.getFirst().id()));
        return imported;
    }

    static Component importEditorHintComponent() {
        return importEditorHintComponent(false);
    }

    static Component importEditorHintComponent(boolean dungeonRoutes) {
        return importEditorHintComponent(dungeonRoutes, null);
    }

    static Component importEditorHintComponent(boolean dungeonRoutes, String focusGroupId) {
        return Component.translatable("waypointer.command.import.open_editor_hint")
                .withStyle(ChatFormatting.GRAY)
                .append(importEditorOpenComponent(dungeonRoutes, focusGroupId));
    }

    static Component importEditorOpenComponent(boolean dungeonRoutes) {
        return importEditorOpenComponent(dungeonRoutes, null);
    }

    static Component importEditorOpenComponent(boolean dungeonRoutes, String focusGroupId) {
        String command;
        if (focusGroupId != null && !focusGroupId.isBlank()) {
            command = "/waypointer gui " + StringArgumentType.escapeIfRequired(focusGroupId);
        } else if (dungeonRoutes) {
            command = "/waypointer gui dungeon";
        } else {
            command = "/waypointer gui";
        }
        return Component.translatable("waypointer.command.import.open_editor")
                .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand(command)));
    }

    static int retargetUnknownGroups(List<WaypointGroup> groups, Zone target) {
        if (target == null) return 0;
        int count = 0;
        for (WaypointGroup g : groups) {
            if (Zone.shouldRetargetImportedZone(g.zoneId(), target.id())) {
                g.setZoneId(target.id());
                count++;
            }
        }
        return count;
    }

    WaypointCodec.Options exportOptionsFromConfig() {
        return WaypointCodec.Options.builder()
                .includeNames(config.exportIncludeNames())
                .includeColors(config.exportIncludeColors())
                .includeRadii(config.exportIncludeRadii())
                .includeWaypointFlags(config.exportIncludeWaypointFlags())
                .includeGroupMeta(config.exportIncludeGroupMeta())
                .includeZone(config.exportIncludeZone())
                .build();
    }

    static boolean setClipboard(String text) {
        return SafeClipboard.set(text);
    }

    /**
     * Chat "Copy" link shown when the automatic copy failed. Vanilla's {@code CopyToClipboard} click
     * runs vanilla's clipboard call, which crashes 26.3 for 64 KiB or more of UTF-8, so larger codes
     * are kept here and re-copied through {@link SafeClipboard} by {@link #COPY_PENDING_COMMAND}.
     */
    static ClickEvent manualCopyAction(String payload) {
        if (SafeClipboard.fitsVanillaClipboard(payload)) return new ClickEvent.CopyToClipboard(payload);
        pendingCopy = payload;
        return new ClickEvent.RunCommand(COPY_PENDING_COMMAND);
    }

    int runCopyPendingExport(FabricClientCommandSource src) {
        return runCopyPendingExport(src, WaypointerShareCommands::setClipboard);
    }

    static int runCopyPendingExport(FabricClientCommandSource src, Predicate<String> clipboard) {
        String payload = pendingCopy;
        if (payload == null) {
            error(src, Component.translatable("waypointer.command.export.copy_pending.none"));
            return 0;
        }
        if (!clipboard.test(payload)) {
            error(src, Component.translatable("waypointer.common.copy_failed"));
            return 0;
        }
        pendingCopy = null;
        info(src, Component.translatable("waypointer.command.export.copied").withStyle(ChatFormatting.GRAY));
        return 1;
    }

    static String getClipboard() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.keyboardHandler != null) {
                String text = mc.keyboardHandler.getClipboard();
                if (text != null && !text.isBlank()) return text;
            }
        } catch (RuntimeException t) {
            Waypointer.LOGGER.warn("Minecraft clipboard read failed", t);
        }
        return null;
    }
}
