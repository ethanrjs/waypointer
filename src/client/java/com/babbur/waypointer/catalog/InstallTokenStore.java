package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

public final class InstallTokenStore {

    private static final int SECRET_BYTES = 32;
    private static final int SCHEMA = 1;

    private final Path file;
    private volatile byte[] secret;

    public InstallTokenStore(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    public static InstallTokenStore shared() {
        return Shared.STORE;
    }

    /** Created on first use, once: class initialisation is the lock. */
    private static final class Shared {
        private static final InstallTokenStore STORE = new InstallTokenStore(
                FabricLoader.getInstance().getConfigDir()
                        .resolve(Waypointer.MOD_ID)
                        .resolve("publisher")
                        .resolve("install-token.json"));
    }

    public String tokenFor(String routeId) {
        if (routeId == null || routeId.isBlank()) return null;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(loadOrCreateSecret(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(routeId.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            Waypointer.LOGGER.warn("Could not mint an install token", failure);
            return null;
        }
    }

    private synchronized byte[] loadOrCreateSecret() throws Exception {
        if (secret != null) return secret;
        byte[] loaded = readSecret();
        if (loaded == null) {
            loaded = new byte[SECRET_BYTES];
            new SecureRandom().nextBytes(loaded);
            JsonObject root = new JsonObject();
            root.addProperty("schema", SCHEMA);
            root.addProperty("secret", Base64.getEncoder().encodeToString(loaded));
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            CatalogAtomicFile.replace(file,
                    (root + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                    "install-token-", InstallTokenStore::ownerOnlyIfPossible);
        }
        secret = loaded;
        return loaded;
    }

    /** The secret only dedupes install counts, so a filesystem without permissions still gets one. */
    private static void ownerOnlyIfPossible(Path path) {
        try {
            PublisherIdentityStore.setOwnerOnlyPermissions(path);
        } catch (IOException | RuntimeException unsupported) {
            Waypointer.LOGGER.debug("Could not restrict {} to its owner", path, unsupported);
        }
    }

    private byte[] readSecret() {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
            JsonObject root = JsonParser.parseString(
                    Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schema").getAsInt() != SCHEMA) return null;
            byte[] decoded = Base64.getDecoder().decode(root.get("secret").getAsString());
            return decoded.length == SECRET_BYTES ? decoded : null;
        } catch (Exception invalid) {
            return null;
        }
    }
}
