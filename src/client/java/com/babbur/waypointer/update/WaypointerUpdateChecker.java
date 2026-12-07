package com.babbur.waypointer.update;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.chat.WaypointerChatFeedback;
import com.babbur.waypointer.config.WaypointerConfig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class WaypointerUpdateChecker {

    private static final long MESSAGE_DELAY_SECONDS = 5;

    private WaypointerUpdateChecker() {
    }

    public static void install(WaypointerConfig config) {
        String currentVersion = WaypointerUserAgent.modVersion();
        WaypointerUpdates.resumeStagedUpdate(currentVersion);
        if (StableVersion.parse(currentVersion).isEmpty()) {
            // Development and pre-release builds have no release listing to compare against.
            Waypointer.LOGGER.info("Update checks are off: {} is not a release version", currentVersion);
            return;
        }
        GitHubReleaseClient releaseClient = new GitHubReleaseClient(currentVersion);
        UpdateNotificationController controller = new UpdateNotificationController(
                () -> logLookupFailure(releaseClient.findUpdate(currentVersion)),
                task -> CompletableFuture.delayedExecutor(
                        MESSAGE_DELAY_SECONDS, TimeUnit.SECONDS).execute(task),
                WaypointerUpdateChecker::showMessage);
        // Read on every join, so turning the setting back on needs no restart.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (config.updateChecks()) controller.onJoin();
        });
    }

    static <T> CompletableFuture<T> logLookupFailure(CompletableFuture<T> lookup) {
        return lookup.whenComplete((ignored, failure) -> {
            if (failure != null) {
                Waypointer.LOGGER.debug("Could not check for a Waypointer update", failure);
            }
        });
    }

    private static void showMessage(AvailableUpdate update) {
        WaypointerUpdates.offer(update);
        Minecraft client = Minecraft.getInstance();
        if (client == null) return;
        client.execute(() -> {
            LocalPlayer player = client.player;
            if (player == null) return;
            player.sendSystemMessage(WaypointerChatFeedback.suppress(
                    UpdateNotificationMessage.create(update)));
        });
    }
}
