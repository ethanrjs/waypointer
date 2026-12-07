package com.babbur.waypointer.feedback;

import com.babbur.waypointer.Waypointer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.Supplier;

public final class FeedbackQuota {
    public static final int DAILY_LIMIT = 20;
    /** The file holds a date and a number; anything larger is not ours to read on the client thread. */
    private static final long MAX_FILE_BYTES = 4 * 1024;

    private final Path file;
    private final Supplier<LocalDate> today;
    private String day = "";
    private int count;
    private boolean loaded;

    public FeedbackQuota(Path file, Supplier<LocalDate> today) {
        this.file = file;
        this.today = today;
    }

    public static FeedbackQuota shared() {
        return Shared.QUOTA;
    }

    /** Created on first use, once: class initialisation is the lock. */
    private static final class Shared {
        private static final FeedbackQuota QUOTA = new FeedbackQuota(FabricLoader.getInstance().getConfigDir()
                .resolve(Waypointer.MOD_ID).resolve("feedback-quota.json"),
                () -> LocalDate.now(ZoneOffset.UTC));
    }

    public synchronized int sentToday() {
        refresh();
        return count;
    }

    public synchronized int remainingToday() {
        return Math.max(0, DAILY_LIMIT - sentToday());
    }

    public synchronized boolean exhausted() {
        return remainingToday() == 0;
    }

    public synchronized void recordSend() {
        refresh();
        count++;
        store();
    }

    private void refresh() {
        if (!loaded) {
            loaded = true;
            load();
        }
        String current = today.get().toString();
        if (!current.equals(day)) {
            day = current;
            count = 0;
        }
    }

    private void load() {
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            if (Files.size(file) > MAX_FILE_BYTES) return;
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            day = root.has("day") ? root.get("day").getAsString() : "";
            count = root.has("count") ? Math.max(0, root.get("count").getAsInt()) : 0;
        } catch (Exception failure) {
            Waypointer.LOGGER.debug("Ignoring unreadable feedback quota file", failure);
            day = "";
            count = 0;
        }
    }

    private void store() {
        if (file == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("day", day);
        root.addProperty("count", count);
        try {
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            // Written beside the file and moved over it: a crash mid-write must not reset the count.
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, root + System.lineSeparator(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException plainMoveOnly) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception failure) {
            Waypointer.LOGGER.warn("Could not save the feedback quota", failure);
        }
    }
}
