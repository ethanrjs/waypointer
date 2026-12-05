package com.babbur.waypointer.api;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.codec.RouteLibraryMetadata;
import com.babbur.waypointer.codec.WaypointExportCodec;
import com.babbur.waypointer.codec.WaypointImporter;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.config.WaypointerConfig;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

@SuppressWarnings("deprecation")
public final class DefaultWaypointerApi implements WaypointerApi {

    private static final String OVERLAY_ID_PREFIX = "api-overlay::";
    private static final long CLIENT_THREAD_WAIT_MILLIS = 30_000L;

    private final ActiveGroupManager manager;
    private final BooleanSupplier isClientThread;
    private final Executor clientExecutor;
    private final WaypointerConfig config;
    private final long clientThreadWaitMillis;

    public DefaultWaypointerApi(ActiveGroupManager manager) {
        this(manager, () -> true, Runnable::run);
    }

    public DefaultWaypointerApi(
            ActiveGroupManager manager,
            BooleanSupplier isClientThread,
            Executor clientExecutor) {
        this(manager, isClientThread, clientExecutor, new WaypointerConfig());
    }

    public DefaultWaypointerApi(ActiveGroupManager manager, BooleanSupplier isClientThread,
                                Executor clientExecutor, WaypointerConfig config) {
        this(manager, isClientThread, clientExecutor, config, CLIENT_THREAD_WAIT_MILLIS);
    }

    DefaultWaypointerApi(ActiveGroupManager manager, BooleanSupplier isClientThread,
                         Executor clientExecutor, WaypointerConfig config,
                         long clientThreadWaitMillis) {
        this.manager = Objects.requireNonNull(manager, "manager");
        this.isClientThread = Objects.requireNonNull(isClientThread, "isClientThread");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
        this.config = Objects.requireNonNull(config, "config");
        this.clientThreadWaitMillis = clientThreadWaitMillis;
    }

    @Override
    public ZoneSnapshot currentZone() {
        return callOnClientThread(() -> ZoneSnapshot.from(manager.currentZone()));
    }

    @Override
    public List<WaypointGroupSnapshot> allGroups() {
        return callOnClientThread(() -> snapshot(manager.allGroups()));
    }

    @Override
    public List<WaypointGroupSnapshot> savedRoutes() {
        return callOnClientThread(() -> snapshot(manager.allGroups().stream()
                .filter(DefaultWaypointerApi::isSavedRoute)
                .toList()));
    }

    @Override
    public List<WaypointGroupSnapshot> activeGroups() {
        return callOnClientThread(() -> snapshot(manager.activeGroups()));
    }

    @Override
    public List<WaypointGroupSnapshot> groupsForZone(String zoneId) {
        Objects.requireNonNull(zoneId, "zoneId");
        return callOnClientThread(() -> snapshot(manager.groupsForZone(zoneId)));
    }

    @Override
    public String createRoute(RouteSpec route) {
        Objects.requireNonNull(route, "route");
        return callOnClientThread(() -> {
            WaypointGroup group = routeGroup(route);
            manager.add(group);
            return group.id();
        });
    }

    @Override
    public boolean removeRoute(String groupId) {
        Objects.requireNonNull(groupId, "groupId");
        return callOnClientThread(() -> {
            if (!isSavedRoute(manager.get(groupId))) return false;
            manager.remove(groupId);
            return true;
        });
    }

    @Override
    public boolean addWaypoint(String groupId, WaypointSpec waypoint) {
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(waypoint, "waypoint");
        return callOnClientThread(() -> {
            WaypointGroup group = manager.get(groupId);
            if (!isSavedRoute(group)) return false;
            Waypoint added = waypoint.toWaypoint();
            // A gradient route repaints every waypoint whose colour is not locked.
            if (hasOwnColor(waypoint) && group.gradientMode() == WaypointGroup.GradientMode.AUTO) {
                added = added.withFlags(added.flags() | Waypoint.FLAG_LOCKED_COLOR);
            }
            group.add(added);
            manager.fireDataChangedFor(group);
            return true;
        });
    }

    @Override
    public boolean updateWaypoint(String groupId, int waypointIndex, WaypointSpec replacement) {
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(replacement, "replacement");
        return callOnClientThread(() -> {
            WaypointGroup group = manager.get(groupId);
            if (!isSavedRoute(group)) return false;
            if (waypointIndex < 0 || waypointIndex >= group.size()) return false;

            group.set(waypointIndex, replacement.toWaypoint()
                    .withStyleOverride(group.get(waypointIndex).styleOverride()));
            manager.fireDataChangedFor(group);
            return true;
        });
    }

    @Override
    public boolean updateWaypoint(WaypointReference reference, WaypointSpec replacement) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(replacement, "replacement");
        return callOnClientThread(() -> {
            WaypointGroup group = matchingSavedRoute(reference);
            if (group == null) return false;
            group.set(reference.index(), replacement.toWaypoint()
                    .withStyleOverride(group.get(reference.index()).styleOverride()));
            manager.fireDataChangedFor(group);
            return true;
        });
    }

    @Override
    public boolean removeWaypoint(WaypointReference reference) {
        Objects.requireNonNull(reference, "reference");
        return callOnClientThread(() -> {
            WaypointGroup group = matchingSavedRoute(reference);
            if (group == null) return false;
            group.remove(reference.index());
            manager.fireDataChangedFor(group);
            return true;
        });
    }

    @Override
    public WaypointGroupSnapshot addTempWaypoint(WaypointSpec waypoint) {
        Objects.requireNonNull(waypoint, "waypoint");
        return callOnClientThread(() -> {
            WaypointGroup group = manager.getOrCreateTempGroup();
            group.add(waypoint.toTempWaypoint());
            manager.fireTransientDataChanged();
            return WaypointGroupSnapshot.from(group);
        });
    }

    @Override
    public WaypointerHandle showTempWaypoint(WaypointSpec waypoint) {
        Objects.requireNonNull(waypoint, "waypoint");
        return callOnClientThread(() -> {
            WaypointGroup group = manager.getOrCreateTempGroup();
            Waypoint ownedWaypoint = waypoint.toTempWaypoint();
            group.add(ownedWaypoint);
            manager.fireTransientDataChanged();
            return closeOnce(() -> removeCapturedWaypoint(group, ownedWaypoint));
        });
    }

    @Override
    public WaypointerHandle showRouteOverlay(RouteOverlaySpec overlay) {
        Objects.requireNonNull(overlay, "overlay");
        return callOnClientThread(() -> {
            WaypointGroup group = overlayGroup(overlay);
            manager.add(group);
            return closeOnce(() -> removeCapturedGroup(group));
        });
    }

    @Override
    public ImportSummary importRoutes(String payload, ImportOptions options) {
        Objects.requireNonNull(payload, "payload");
        WaypointImporter.ImportResult result = WaypointImporter.importAny(payload);
        return commitPreparedImport(result, options);
    }

    private ImportSummary commitPreparedImport(WaypointImporter.ImportResult result,
                                               ImportOptions options) {
        ImportOptions actualOptions = options == null ? ImportOptions.defaults() : options;
        return callOnClientThread(() -> {
            List<String> ids = addImportedGroups(result.groups(), actualOptions);
            result.libraryMetadata().installFolders(manager, result.groups());
            int waypointCount = result.groups().stream().mapToInt(WaypointGroup::size).sum();
            return new ImportSummary(
                    ImportSource.from(result.source()),
                    result.label(),
                    result.groups().size(),
                    waypointCount,
                    ids);
        });
    }

    @Override
    public String exportRoutes(List<String> groupIds, ExportOptions options) {
        Objects.requireNonNull(groupIds, "groupIds");
        return callOnClientThread(() -> {
            ExportOptions actualOptions = options == null ? ExportOptions.defaults() : options;
            List<WaypointGroup> groups = exportGroups(groupIds);
            WaypointExportCodec.Target target = actualOptions.target().toCodecTarget();
            RouteLibraryMetadata metadata = target == WaypointExportCodec.Target.WAYPOINTER
                    ? RouteLibraryMetadata.capture(manager, groups)
                    : RouteLibraryMetadata.empty();
            return WaypointExportCodec.encode(
                    groups,
                    actualOptions.toCodecOptions(),
                    target,
                    metadata,
                    config);
        });
    }

    @Override
    public WaypointerHandle onDataChanged(Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        Runnable safeListener = () -> notifyListener("data", listener);
        return callOnClientThread(() -> {
            manager.addDataListener(safeListener);
            return closeOnce(() -> callOnClientThread(() -> {
                manager.removeDataListener(safeListener);
                return null;
            }));
        });
    }

    @Override
    public WaypointerHandle onZoneChanged(Consumer<ZoneSnapshot> listener) {
        Objects.requireNonNull(listener, "listener");
        Consumer<Zone> wrapper = zone -> notifyListener(
                "zone", () -> listener.accept(ZoneSnapshot.from(zone)));
        return callOnClientThread(() -> {
            manager.addZoneListener(wrapper);
            return closeOnce(() -> callOnClientThread(() -> {
                manager.removeZoneListener(wrapper);
                return null;
            }));
        });
    }

    private <T> T callOnClientThread(Supplier<T> action) {
        if (isClientThread.getAsBoolean()) return action.get();
        CompletableFuture<T> pending = CompletableFuture.supplyAsync(action, clientExecutor);
        try {
            return pending.get(clientThreadWaitMillis, TimeUnit.MILLISECONDS);
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error fatal) throw fatal;
            throw new IllegalStateException("Waypointer API client-thread operation failed", cause);
        } catch (TimeoutException timeout) {
            // Cancelled so the call cannot take effect later, after the caller was told it failed.
            pending.cancel(false);
            throw new IllegalStateException("Waypointer API call was not run by the client thread within "
                    + clientThreadWaitMillis + " ms; the client thread is busy, shutting down,"
                    + " or waiting on the calling thread", timeout);
        } catch (InterruptedException interrupted) {
            pending.cancel(false);
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while waiting for the client thread to run a Waypointer API call",
                    interrupted);
        }
    }

    private static void notifyListener(String eventType, Runnable listener) {
        try {
            listener.run();
        } catch (RuntimeException error) {
            Waypointer.LOGGER.error("Waypointer API {} listener failed", eventType, error);
        }
    }

    private WaypointGroup matchingSavedRoute(WaypointReference reference) {
        WaypointGroup group = manager.get(reference.groupId());
        if (!isSavedRoute(group)) return null;
        int index = reference.index();
        if (index < 0 || index >= group.size()) return null;
        return matchesExpected(group, group.get(index), reference.expected()) ? group : null;
    }

    private static boolean matchesExpected(WaypointGroup group, Waypoint live, WaypointSnapshot expected) {
        if (expected.equals(WaypointSnapshot.from(live))) return true;
        // The route paints its unlocked waypoints itself, so a repaint alone leaves a reference valid.
        return group.gradientMode() != WaypointGroup.GradientMode.MANUAL
                && !live.hasFlag(Waypoint.FLAG_LOCKED_COLOR)
                && expected.equals(WaypointSnapshot.from(live.withColor(expected.color())));
    }

    private void removeCapturedGroup(WaypointGroup captured) {
        callOnClientThread(() -> {
            if (manager.get(captured.id()) == captured) manager.remove(captured.id());
            return null;
        });
    }

    private void removeCapturedWaypoint(
            WaypointGroup capturedGroup,
            Waypoint capturedWaypoint) {
        callOnClientThread(() -> {
            if (manager.get(capturedGroup.id()) != capturedGroup) return null;
            for (int i = 0; i < capturedGroup.size(); i++) {
                if (capturedGroup.get(i) != capturedWaypoint) continue;
                capturedGroup.remove(i);
                manager.fireTransientDataChanged();
                break;
            }
            return null;
        });
    }

    private static boolean isSavedRoute(WaypointGroup group) {
        return group != null && !group.temp() && !group.runtimeOnly();
    }

    private static WaypointerHandle closeOnce(Runnable closeAction) {
        AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (closed.compareAndSet(false, true)) closeAction.run();
        };
    }

    private static List<WaypointGroupSnapshot> snapshot(Collection<WaypointGroup> groups) {
        List<WaypointGroupSnapshot> out = new ArrayList<>(groups.size());
        for (WaypointGroup group : groups) out.add(WaypointGroupSnapshot.from(group));
        return List.copyOf(out);
    }

    private static WaypointGroup routeGroup(RouteSpec route) {
        WaypointGroup group = WaypointGroup.create(route.name(), route.zoneId());
        group.setEnabled(route.enabled());
        group.setLoadMode(route.loadMode().toCore());
        group.setDefaultRadius(route.defaultRadius());
        keepOwnColors(group, route.waypoints());
        List<Waypoint> waypoints = new ArrayList<>(route.waypoints().size());
        for (WaypointSpec waypoint : route.waypoints()) waypoints.add(waypoint.toWaypoint());
        group.addAll(waypoints);
        return group;
    }

    private static WaypointGroup overlayGroup(RouteOverlaySpec overlay) {
        String id = OVERLAY_ID_PREFIX + UUID.randomUUID();
        WaypointGroup group = new WaypointGroup(id, overlay.name(), overlay.zoneId());
        group.setTemp(true);
        group.setLoadMode(overlay.loadMode().toCore());
        keepOwnColors(group, overlay.waypoints());
        List<Waypoint> waypoints = new ArrayList<>(overlay.waypoints().size());
        for (WaypointSpec waypoint : overlay.waypoints()) waypoints.add(waypoint.toTempWaypoint());
        group.addAll(waypoints);
        return group;
    }

    /** Specs that name colours get them, as imports with colours do; otherwise the route keeps its gradient. */
    private static void keepOwnColors(WaypointGroup group, List<WaypointSpec> specs) {
        for (WaypointSpec spec : specs) {
            if (hasOwnColor(spec)) {
                group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
                return;
            }
        }
    }

    private static boolean hasOwnColor(WaypointSpec spec) {
        return spec.color() != Waypoint.DEFAULT_COLOR;
    }

    private List<String> addImportedGroups(List<WaypointGroup> groups, ImportOptions options) {
        List<String> ids = new ArrayList<>(groups.size());
        for (WaypointGroup group : groups) {
            retargetUnknownZone(group, options);
            ids.add(group.id());
        }
        manager.addAll(groups);
        return ids;
    }

    private void retargetUnknownZone(WaypointGroup group, ImportOptions options) {
        Zone zone = manager.currentZone();
        if (!options.targetCurrentZoneWhenUnknown() || zone == null) return;
        if (Zone.shouldRetargetImportedZone(group.zoneId(), zone.id())) {
            group.setZoneId(zone.id());
        }
    }

    private List<WaypointGroup> exportGroups(List<String> groupIds) {
        List<WaypointGroup> groups = new ArrayList<>(groupIds.size());
        for (String groupId : groupIds) {
            if (groupId == null) continue;
            WaypointGroup group = manager.get(groupId);
            if (group != null) groups.add(group);
        }
        return groups;
    }
}
