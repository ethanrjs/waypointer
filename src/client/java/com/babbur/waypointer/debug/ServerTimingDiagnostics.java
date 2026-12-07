package com.babbur.waypointer.debug;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import java.util.UUID;

public final class ServerTimingDiagnostics {
    private static final ServerTickEstimator ESTIMATOR = new ServerTickEstimator();
    private static Connection connection;
    private static ClientLevel world;
    private static UUID playerId;

    private ServerTimingDiagnostics() {}

    public static ServerTickEstimator estimator() {
        return ESTIMATOR;
    }

    public static void install() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                joined(handler.getConnection(), client.level, client.getUser().getProfileId()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> disconnected(handler.getConnection()));
        ClientTickEvents.START_CLIENT_TICK.register(ServerTimingDiagnostics::tick);
    }

    static synchronized void joined(Connection source, ClientLevel level, UUID profileId) {
        connection = source;
        world = level;
        playerId = profileId;
        reset(ServerTickEstimator.ResetReason.JOINED_SERVER);
        readInitialTickState();
    }

    static synchronized void disconnected(Connection source) {
        if (connection == source) {
            connection = null;
            world = null;
            playerId = null;
            reset(ServerTickEstimator.ResetReason.DISCONNECTED);
        }
    }

    private static void reset(ServerTickEstimator.ResetReason reason) {
        ESTIMATOR.reset(reason);
    }

    private static void readInitialTickState() {
        if (world != null) {
            ESTIMATOR.setTickState(world.tickRateManager().tickrate(), world.tickRateManager().isFrozen());
        }
    }

    private static synchronized void tick(Minecraft client) {
        if (connection == null) return;
        if (world != client.level) {
            world = client.level;
            reset(ServerTickEstimator.ResetReason.WORLD_CHANGED);
            readInitialTickState();
        }
        if (world == null) return;
        long now = System.nanoTime();
        ESTIMATOR.recordClientTick(now);
    }

    /** Whether {@code packet} is one the estimator reads; every other packet costs nothing more. */
    public static boolean observes(Packet<?> packet) {
        return packet instanceof ClientboundSetTimePacket || packet instanceof ClientboundTickingStatePacket
                || packet instanceof ClientboundRespawnPacket || packet instanceof BundlePacket<?>
                || packet instanceof ClientboundPlayerInfoUpdatePacket;
    }

    public static void received(Connection source, Packet<?> packet, long receivedNanos) {
        if (!observes(packet)) return;
        synchronized (ServerTimingDiagnostics.class) {
            if (source == null || source != connection) return;
            observe(packet, receivedNanos);
        }
    }

    private static void observe(Packet<?> packet, long receivedNanos) {
        if (packet instanceof ClientboundSetTimePacket time) {
            ESTIMATOR.recordTime(time.gameTime(), receivedNanos);
        } else if (packet instanceof ClientboundTickingStatePacket state) {
            ESTIMATOR.setTickState(state.tickRate(), state.isFrozen());
        } else if (packet instanceof ClientboundRespawnPacket) {
            reset(ServerTickEstimator.ResetReason.SERVER_RESPAWN);
        } else if (packet instanceof ClientboundPlayerInfoUpdatePacket info
                && info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY)) {
            for (var entry : info.entries()) {
                if (entry.profileId().equals(playerId)) ESTIMATOR.recordPing(entry.latency(), receivedNanos);
            }
        } else if (packet instanceof BundlePacket<?> bundle) {
            for (Packet<?> child : bundle.subPackets()) observe(child, receivedNanos);
        }
    }
}
