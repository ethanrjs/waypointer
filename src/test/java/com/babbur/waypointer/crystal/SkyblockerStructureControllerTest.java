package com.babbur.waypointer.crystal;

import static org.junit.jupiter.api.Assertions.*;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.WebSocket;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.world.entity.player.ProfileKeyPair;
import org.junit.jupiter.api.Test;

class SkyblockerStructureControllerTest {
    @Test void staleHandshakeCallbackCannotOverwriteTheCurrentRejection() throws Exception {
        var controller = new SkyblockerStructureController(null, new WaypointerConfig());
        controller.generation = 2L;
        controller.recordHandshakeFailure(2L, new SkyblockerAuthentication.Rejected(403));
        var rejection = controller.diagnostics(0);
        assertEquals(403, rejection.lastFailureStatus());
        controller.recordHandshakeFailure(1L, new CancellationException());
        assertEquals(rejection, controller.diagnostics(0));
    }

    @Test void successfulAuthenticationConnectsWithoutWaitingForTheAttemptTimeout() throws Exception {
        var controller = new SkyblockerStructureController(null, new WaypointerConfig());
        var keys = new ProfileKeyPairManager() {
            public CompletableFuture<Optional<ProfileKeyPair>> prepareKeyPair() { return new CompletableFuture<>(); }
            public boolean shouldRefreshKeyPair() { return false; }
        };
        var attempt = new SkyblockerStructureController.AuthAttempt(keys, UUID.randomUUID(), "test", "test", "test");
        controller.authentication = attempt;
        controller.nextAttempt = 31_000L;
        assertFalse(controller.completeAuthentication(null, 2_000));
        for (int i = 0; i < 100; i++) controller.leaveLobby();
        assertFalse(attempt.result.isDone());
        assertEquals(SocketAuthentication.PENDING, controller.diagnostics(2_000).authentication());
        attempt.result.complete(new SkyblockerAuthentication.Token("test", 9999999L));
        assertTrue(controller.completeAuthentication(null, 2_000));
        assertEquals(SocketAuthentication.READY, controller.diagnostics(2_000).authentication());
        assertEquals(0, controller.diagnostics(2_000).backoffRemainingMillis());
    }

    @Test void optOutCancelsAuthenticationRetainedAcrossALobbyHop() throws Exception {
        var config = new WaypointerConfig();
        var controller = new SkyblockerStructureController(null, config);
        var shared = new CompletableFuture<Optional<ProfileKeyPair>>();
        var keys = new ProfileKeyPairManager() {
            public CompletableFuture<Optional<ProfileKeyPair>> prepareKeyPair() { return shared; }
            public boolean shouldRefreshKeyPair() { return false; }
        };
        var attempt = new SkyblockerStructureController.AuthAttempt(keys, UUID.randomUUID(), "test", "test", "test");
        controller.authentication = attempt;
        controller.leaveLobby();
        assertFalse(attempt.result.isDone());
        config.setCrystalHollowsSkyblockerSharing(false);
        controller.tick(null);
        assertTrue(attempt.result.isCancelled());
        assertFalse(shared.isCancelled());
        assertEquals(SocketAuthentication.NONE, controller.diagnostics(2_000).authentication());
    }

    @Test void authenticationCompletedOutsideTheLobbyCannotConnectWithAnExpiredToken() throws Exception {
        var controller = new SkyblockerStructureController(null, new WaypointerConfig());
        var keys = new ProfileKeyPairManager() {
            public CompletableFuture<Optional<ProfileKeyPair>> prepareKeyPair() { return new CompletableFuture<>(); }
            public boolean shouldRefreshKeyPair() { return false; }
        };
        var attempt = new SkyblockerStructureController.AuthAttempt(keys, UUID.randomUUID(), "test", "test", "test");
        attempt.result.complete(new SkyblockerAuthentication.Token("test", 500_000L));
        controller.authentication = attempt;
        assertFalse(controller.completeAuthentication(null, 600_000));
        assertEquals(SocketAuthentication.NONE, controller.diagnostics(600_000).authentication());
        assertEquals(0, controller.diagnostics(600_000).backoffRemainingMillis());
    }

    @Test void lobbyHopsReuseAuthenticationAndPreserveFailureBackoffWhileIdleTicksStayIdle() throws Exception {
        var config = new WaypointerConfig();
        var controller = new SkyblockerStructureController(null, config);
        controller.token = new SkyblockerAuthentication.Token("test", 9999999L);
        controller.nextAttempt = 31_000L;
        for (int i = 0; i < 100; i++) controller.leaveLobby();
        assertEquals(SocketAuthentication.READY, controller.diagnostics(2_000).authentication());
        assertEquals(29_000, controller.diagnostics(2_000).backoffRemainingMillis());
        assertEquals(0, controller.diagnostics(2_000).generation());
        config.setCrystalHollowsSkyblockerSharing(false);
        controller.tick(null);
        assertEquals(SocketAuthentication.NONE, controller.diagnostics(2_000).authentication());
    }

    @Test void skyblockerPresenceDefersTheSharedServiceToSkyblockersOwnClient() throws Exception {
        var config = new WaypointerConfig();
        var controller = new SkyblockerStructureController(null, config, true);
        controller.token = new SkyblockerAuthentication.Token("test", 9999999L);
        assertEquals(SocketStatus.DEFERRED_TO_SKYBLOCKER, controller.diagnostics(2_000).status());
        controller.tick(null);
        assertEquals(SocketAuthentication.NONE, controller.diagnostics(2_000).authentication());
        assertFalse(controller.diagnostics(2_000).connected());
        assertFalse(controller.diagnostics(2_000).connecting());
        assertEquals(SocketStatus.POLICY_UNAVAILABLE, new SkyblockerStructureController(null, config, false).diagnostics(2_000).status());
    }

    @Test void emptyProfileKeysProduceASpecificSafeCauseWithoutAnExchange() throws Exception {
        var attempt = new SkyblockerStructureController.AuthAttempt(ProfileKeyPairManager.EMPTY_KEY_MANAGER,
                UUID.randomUUID(), "test", "test", "Waypointer/test");
        var failure = assertThrows(ExecutionException.class,
                () -> attempt.result.get(5, TimeUnit.SECONDS));
        var cause = SkyblockerAuthentication.failureCause(failure);
        assertEquals(SkyblockerAuthentication.FailureCause.PROFILE_KEYS_UNAVAILABLE, cause);
        assertNull(attempt.exchange);
        assertTrue(SkyblockerStructureController.failureMessage(cause, 0).contains("profile keys"));
    }

    @Test void diagnosticsExposeCountsAndSafeFailureWithoutAccountOrPayloadData() throws Exception {
        var controller = new SkyblockerStructureController(null, new WaypointerConfig());
        controller.server = "private-server";
        controller.player = UUID.randomUUID();
        controller.token = new SkyblockerAuthentication.Token("private-token", 9999999L);
        controller.nextAttempt = 5000L;
        controller.generation = 12L;
        controller.failures = 2;
        controller.published.add(CrystalHollowsStructure.MINES_OF_DIVAN);
        controller.lastFailureCause = SkyblockerAuthentication.FailureCause.TIMEOUT;
        controller.lastFailureStage = "authentication";
        var first = controller.diagnostics(3000);
        assertEquals(first, controller.diagnostics(3000));
        assertEquals(SocketAuthentication.READY, first.authentication());
        assertEquals(2000, first.backoffRemainingMillis());
        assertEquals(12, first.generation());
        assertEquals(2, first.failures());
        assertEquals(1, first.publishedCount());
        assertEquals(-1, first.inboundQueueCount());
        assertEquals(SkyblockerAuthentication.FailureCause.TIMEOUT, first.lastFailureCause());
        assertFalse(first.toString().contains("private"));
        assertEquals(0, controller.diagnostics(6000).backoffRemainingMillis());
        controller.denied = true;
        assertEquals(0, controller.diagnostics(3000).backoffRemainingMillis());
    }

    @Test void optOutClosesPendingAndOpenSocketsWithoutReadingMinecraft() throws Exception {
        assertSocketCleanup(false);
    }

    @Test void remoteRevocationClosesPendingAndOpenSocketsWithoutChangingUserSettings() throws Exception {
        assertSocketCleanup(true);
    }

    private void assertSocketCleanup(boolean remotelyDisabled) throws Exception {
        for (boolean opened : new boolean[]{false, true}) {
            var config = new WaypointerConfig();
            config.setCrystalHollowsSkyblockerSharing(remotelyDisabled);
            var policy = new SkyblockerSocketPolicy(() -> CompletableFuture.completedFuture(false), () -> 0);
            policy.refresh();
            var future = new CompletableFuture<WebSocket>();
            var listener = new AtomicReference<WebSocket.Listener>();
            var connection = new StructureRelayConnection((uri, receiver) -> {
                listener.set(receiver);
                return future;
            });
            var controller = new SkyblockerStructureController(null, config, false, policy, connection);
            var sends = new AtomicInteger();
            var socket = (WebSocket) Proxy.newProxyInstance(WebSocket.class.getClassLoader(),
                    new Class<?>[]{WebSocket.class}, (proxy, method, args) -> {
                        if (method.getName().equals("sendText")) sends.incrementAndGet();
                        return null;
                    });
            connection.connect(URI.create("wss://example.invalid"));
            if (opened) {
                listener.get().onOpen(socket);
                listener.get().onText(socket, "queued peer payload", true);
            }
            if (remotelyDisabled) {
                assertFalse(controller.allowRemoteSharing());
                assertEquals(SocketStatus.REMOTELY_DISABLED, controller.diagnostics(0).status());
                assertTrue(config.crystalHollowsSkyblockerSharing());
            } else {
                controller.tick(null);
            }
            assertTrue(future.isCancelled());
            assertFalse(connection.isOpen());
            assertFalse(connection.isConnecting());
            assertNull(connection.poll());
            listener.get().onOpen(socket);
            listener.get().onText(socket, "late peer payload", true);
            assertNull(connection.poll());
            assertEquals(0, sends.get());
        }
    }

    @Test void remoteRevocationCancelsAuthAndClearsOnlySkyblockerSightings() throws Exception {
        var config = new WaypointerConfig();
        var tracker = new CrystalHollowsTracker(new ActiveGroupManager(), config, null);
        var lobby = new CrystalHollowsLobbyState("test", 0, 0);
        var local = new StructureSighting(CrystalHollowsStructure.ODAWA, 300, 100, 300,
                SightingConfidence.ENTITY, "local", 1);
        var relay = new StructureSighting(CrystalHollowsStructure.JUNGLE_TEMPLE, 300, 100, 300,
                SightingConfidence.SHARED_REMOTE, "relay", 1);
        var peer = new StructureSighting(CrystalHollowsStructure.MINES_OF_DIVAN, 300, 100, 300,
                SightingConfidence.SHARED_REMOTE, SkyblockerStructureProtocol.SOURCE, 1);
        lobby.merge(local);
        lobby.merge(relay);
        lobby.merge(peer);
        tracker.lobby = lobby;
        var controller = new SkyblockerStructureController(tracker, config, false,
                new SkyblockerSocketPolicy(() -> CompletableFuture.completedFuture(false), () -> 0), null);
        controller.lobby = lobby;
        var keys = new ProfileKeyPairManager() {
            public CompletableFuture<Optional<ProfileKeyPair>> prepareKeyPair() { return new CompletableFuture<>(); }
            public boolean shouldRefreshKeyPair() { return false; }
        };
        var attempt = new SkyblockerStructureController.AuthAttempt(keys, UUID.randomUUID(), "test", "test", "test");
        controller.authentication = attempt;
        controller.token = new SkyblockerAuthentication.Token("test", 9999999L);
        assertFalse(controller.allowRemoteSharing());
        assertTrue(attempt.result.isCancelled());
        assertEquals(SocketAuthentication.NONE, controller.diagnostics(0).authentication());
        assertEquals(List.of(local, relay), lobby.sightings());
        assertTrue(config.crystalHollowsSkyblockerSharing());
    }

    @Test void cancellationDoesNotCancelSharedMinecraftKeysOrStartAnAuthExchange() throws Exception {
        var shared = new CompletableFuture<Optional<ProfileKeyPair>>();
        var keys = new ProfileKeyPairManager() {
            public CompletableFuture<Optional<ProfileKeyPair>> prepareKeyPair() { return shared; }
            public boolean shouldRefreshKeyPair() { return false; }
        };
        var attempt = new SkyblockerStructureController.AuthAttempt(keys, UUID.randomUUID(), "test", "test", "Waypointer/test");
        attempt.cancel();
        assertFalse(shared.isCancelled());
        assertTrue(attempt.result.isCancelled());
        shared.complete(Optional.empty());
        assertNull(attempt.exchange);
    }

    @Test void rejectedStatusSurvivesFutureWrappingWithoutLoggingBodies() {
        assertEquals(403, SkyblockerStructureController.status(new CompletionException(
                new SkyblockerAuthentication.Rejected(403))));
        assertEquals(0, SkyblockerStructureController.status(new IllegalStateException("unavailable")));
    }
}
