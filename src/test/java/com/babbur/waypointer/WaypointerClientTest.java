package com.babbur.waypointer;

import com.babbur.waypointer.config.Storage;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointerConfigCodec;
import com.babbur.waypointer.core.ActiveGroupManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointerClientTest {

    @TempDir
    Path tempDir;

    @Test
    void staleDisconnectOnlyResetsWhenConnectionClearedOrStillCurrent() {
        Object disconnected = new Object();
        Object current = new Object();

        assertTrue(WaypointerClient.shouldResetAfterDisconnect(disconnected, null));
        assertTrue(WaypointerClient.shouldResetAfterDisconnect(disconnected, disconnected));
        assertFalse(WaypointerClient.shouldResetAfterDisconnect(disconnected, current));
    }

    @Test
    void recoversValidLegacyPerformanceBackupAndArchivesIt() throws IOException {
        Path backup = tempDir.resolve("perf-test-backup.wpc");
        Path recovery = tempDir.resolve("perf-test-backup.wpc.recovery");
        WaypointerConfig saved = new WaypointerConfig();
        saved.setMaxWaypointLabels(7);
        saved.setShowWaypointNames(false);
        Files.writeString(backup, WaypointerConfigCodec.encode(saved));

        WaypointerConfig target = new WaypointerConfig();
        WaypointerClient.recoverLegacyPerfTestBackup(target, backup);

        assertEquals(7, target.maxWaypointLabels());
        assertFalse(target.showWaypointNames());
        assertFalse(Files.exists(backup));
        assertFalse(Files.exists(recovery));
        try (Stream<Path> files = Files.list(tempDir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString()
                    .startsWith("perf-test-backup.wpc.recovery.recovered-")));
        }
    }

    @Test
    void retainsInvalidLegacyPerformanceBackupForManualRecovery() throws IOException {
        Path backup = tempDir.resolve("perf-test-backup.wpc");
        Path recovery = tempDir.resolve("perf-test-backup.wpc.recovery");
        Files.writeString(backup, "not-a-waypointer-config");

        WaypointerConfig target = new WaypointerConfig();
        WaypointerClient.recoverLegacyPerfTestBackup(target, backup);

        assertEquals(new WaypointerConfig().maxWaypointLabels(), target.maxWaypointLabels());
        assertFalse(Files.exists(backup));
        assertTrue(Files.exists(recovery));
    }

    @Test
    void legacyDungeonRoutesMigrateOnceAndDeletedRoutesStayDeleted() throws IOException {
        Path legacy = tempDir.resolve("dungeon_rooms.json");
        Files.writeString(legacy, """
                {"schema":1,"rooms":[{"id":"legacy","name":"Legacy","type":"ROOM",
                "shape":"ONE_BY_ONE","waypoints":[{"id":"secret-1","secretIndex":1,
                "category":"chest","trigger":"OPEN_CHEST","x":1,"y":2,"z":3,
                "name":"Chest","highlights":[]}]}]}
                """);
        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(tempDir.resolve("waypoints.json"));

        WaypointerClient.migrateLegacyDungeonRoutes(manager, storage, legacy);

        assertEquals(1, manager.allGroups().size());
        assertFalse(Files.exists(legacy));
        assertTrue(Files.exists(tempDir.resolve("dungeon_rooms.json.migrated")));

        manager.remove(manager.allGroupsList().get(0).id());
        WaypointerClient.migrateLegacyDungeonRoutes(manager, storage, legacy);

        assertTrue(manager.allGroups().isEmpty());
    }

    @Test
    void unreadableLegacyDungeonRoutesAreLeftInPlace() throws IOException {
        Path legacy = tempDir.resolve("dungeon_rooms.json");
        Files.writeString(legacy, "not dungeon routes");

        WaypointerClient.migrateLegacyDungeonRoutes(
                new ActiveGroupManager(), new Storage(tempDir.resolve("waypoints.json")), legacy);

        assertTrue(Files.exists(legacy));
    }
}
