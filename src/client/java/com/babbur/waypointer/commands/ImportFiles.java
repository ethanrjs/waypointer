package com.babbur.waypointer.commands;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** Where {@code /wp importfile} and {@code /wpd import} look for a file, and how much they read. */
final class ImportFiles {
    /** The largest file either command reads. */
    static final int MAX_BYTES = 8 * 1024 * 1024;

    private ImportFiles() {}

    /**
     * The file a typed path names: quotes are dropped and a leading {@code ~/} or {@code ~\} means the home folder; a
     * relative path is tried as given, then in the game folder, then in the config folder.
     * Null when none of those is a file.
     *
     * @throws InvalidPathException when the text is not a path at all
     */
    static Path resolve(String rawPath) {
        String expanded = RouteTargets.unquote(rawPath);
        if (expanded.startsWith("~/") || expanded.startsWith("~\\")) {
            expanded = System.getProperty("user.home") + expanded.substring(1);
        }
        Path direct = Path.of(expanded);
        if (Files.isRegularFile(direct)) return direct;
        if (!direct.isAbsolute()) {
            Path inGameDir = Minecraft.getInstance().gameDirectory.toPath().resolve(expanded);
            if (Files.isRegularFile(inGameDir)) return inGameDir;
            Path inConfigDir = FabricLoader.getInstance().getConfigDir().resolve(expanded);
            if (Files.isRegularFile(inConfigDir)) return inConfigDir;
        }
        return null;
    }
}
