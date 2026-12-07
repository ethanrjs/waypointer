package com.babbur.waypointer.screen;

import com.babbur.waypointer.codec.ImportFailures;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.codec.WaypointImporter;
import com.babbur.waypointer.config.RouteColorPolicy;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.debug.ConfigChangeHistory;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.DungeonRoutePacks;
import com.babbur.waypointer.codec.DungeonRoomShareCodec;
import com.babbur.waypointer.codec.DungeonRouteImporter;
import com.babbur.waypointer.screen.ui.RequestGate;
import com.babbur.waypointer.work.CodecWorker;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * "Import from clipboard" in the route menu: decodes off the client thread, then installs
 * waypoint routes, dungeon room routes, opens the config review or the catalog install screen.
 */
final class RouteMenuImport {

    static final String SOURCE = "clipboard";

    private final WaypointerScreen screen;
    private final RequestGate gate = new RequestGate();
    private boolean inFlight;

    /** What the clipboard held, decoded; exactly one field is set. */
    record ClipboardImportOutcome(WaypointImporter.ImportResult waypoints,
                                  DungeonRouteImporter.Result dungeonRoutes,
                                  WaypointerConfig config,
                                  String catalogRouteId,
                                  String error) {}

    RouteMenuImport(WaypointerScreen screen) {
        this.screen = screen;
    }

    /** The route menu is on screen: a decoded import may open its follow-up screen and select its route. */
    void shown() {
        gate.activate();
    }

    /** The route menu was closed or covered: a decode still in flight only installs what it decoded. */
    void hidden() {
        gate.deactivate();
    }

    void importFromClipboard(String text, String targetZoneId) {
        if (inFlight) return;
        if (text == null || text.isBlank()) {
            ImportFeedback.failure(Component.translatable("waypointer.import.error.clipboard_empty").getString());
            return;
        }
        inFlight = true;
        String defaultImportedRouteName = Component.translatable("waypointer.import.default_route_name").getString();
        boolean queued = CodecWorker.run(() -> decodeClipboardImport(text, defaultImportedRouteName), outcome -> {
            inFlight = false;
            deliver(outcome, targetZoneId);
        });
        if (!queued) {
            inFlight = false;
            ImportFeedback.failure(Component.translatable("waypointer.codec.busy").getString());
        }
    }

    private void deliver(ClipboardImportOutcome outcome, String targetZoneId) {
        boolean menuShown = gate.active();
        if (outcome != null && outcome.dungeonRoutes() != null) {
            installDecodedDungeonRooms(outcome.dungeonRoutes(), menuShown);
        } else if (outcome != null && outcome.config() != null) {
            // A review screen must not open over the game or over whatever replaced the menu.
            if (menuShown) reviewConfigImport(outcome.config());
        } else if (outcome != null && outcome.catalogRouteId() != null) {
            if (menuShown) CatalogRouteInstallScreen.open(screen, screen.services, outcome.catalogRouteId());
        } else if (outcome == null || outcome.waypoints() == null) {
            ImportFeedback.failure(outcome == null || outcome.error() == null
                    ? Component.translatable("waypointer.import.error.unrecognized").getString()
                    : outcome.error());
        } else {
            WaypointImporter.ImportResult result = outcome.waypoints();
            installImportedWaypointGroups(screen.manager, screen.config, result, targetZoneId);
            ImportFeedback.success(result.groups(), SOURCE);
            if (menuShown && !result.groups().isEmpty()) screen.showImportedRoute(result.groups().getFirst());
        }
    }

    static ClipboardImportOutcome decodeClipboardImport(String text, String defaultImportedRouteName) {
        try {
            return switch (UniversalShareCodec.decode(text, defaultImportedRouteName)) {
                case UniversalShareCodec.DungeonRoutes dungeonRoutes ->
                        new ClipboardImportOutcome(null, dungeonRoutes.result(), null, null, null);
                case UniversalShareCodec.Configuration configuration ->
                        new ClipboardImportOutcome(null, null, configuration.config(), null, null);
                case UniversalShareCodec.CatalogReference reference ->
                        new ClipboardImportOutcome(null, null, null, reference.routeId(), null);
                case UniversalShareCodec.Waypoints waypoints ->
                        new ClipboardImportOutcome(waypoints.result(), null, null, null, null);
            };
        } catch (RuntimeException failure) {
            return new ClipboardImportOutcome(null, null, null, null, importFailureText(text, failure));
        }
    }

    private void reviewConfigImport(WaypointerConfig imported) {
        ConfigImportConfirmation.open(screen, screen.config, imported, outcome -> {
            if (!outcome.confirmed()) return;
            ConfigChangeHistory.recordBulk("Imported config code (" + outcome.changedSettings() + " changed)");
            ImportFeedback.successConfig(outcome.changedSettings(), SOURCE);
        });
    }

    static String importFailureText(RuntimeException failure) {
        return importFailureText(null, failure);
    }

    /** What the import toast says; the decoder's own detail goes to the log and /wp debug. */
    static String importFailureText(String payload, RuntimeException failure) {
        ImportFailures.Kind kind = ImportFailures.record(SOURCE, payload, failure);
        String key = kind.translationKey(payload);
        if (key != null) return Component.translatable(key).getString();
        return failure.getMessage();
    }

    static void installImportedWaypointGroups(ActiveGroupManager manager, WaypointerConfig config,
                                              WaypointImporter.ImportResult result, String targetZoneId) {
        WaypointerZoneCatalog.retargetUnknownImportedGroups(result.groups(), targetZoneId);
        if (result.libraryMetadata().isEmpty()) {
            RouteColorPolicy.applyImportedRouteDefaults(result.groups(), config);
        }
        manager.addAll(result.groups());
        result.libraryMetadata().installFolders(manager, result.groups());
    }

    private void installDecodedDungeonRooms(DungeonRouteImporter.Result decoded, boolean menuShown) {
        List<WaypointGroup> routes = DungeonRoomRouteLibrary.installRoutes(screen.manager, decoded.groups(),
                DungeonRoutePacks.importedPack(decoded.format()));
        if (routes.isEmpty()) {
            ImportFeedback.failure(Component.translatable("waypointer.import.error.no_routes").getString());
            return;
        }
        ImportFeedback.successDungeonRoutes(DungeonRoomRouteLibrary.secretRoomCount(routes),
                DungeonRoomShareCodec.waypointCount(routes), SOURCE);
        if (!decoded.unmatchedRooms().isEmpty()) {
            MinecraftCompat.addClientSystemMessage(Minecraft.getInstance(), Component.translatable(
                    "waypointer.dungeon.routes.unmatched_rooms", decoded.unmatchedRooms().size()));
        }
        if (menuShown) screen.showImportedRoute(routes.getFirst());
    }
}
