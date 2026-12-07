package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class PublisherIdentityStore {
    /** Adds the Minecraft account link; only written once there is one. */
    private static final int LINKED_SCHEMA = 3;
    /** Adds the self-chosen publisher name of earlier versions. */
    private static final int NAMED_SCHEMA = 2;
    private static final int LEGACY_SCHEMA = 1;
    private static final int MAX_FILE_BYTES = 16 * 1024;
    private static final Set<PosixFilePermission> OWNER_ONLY = EnumSet.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE);
    private static final Object CREATION_LOCK = new Object();

    private final Path file;
    private final Path sharedFile;

    public PublisherIdentityStore(Path file) {
        this(file, null);
    }

    private PublisherIdentityStore(Path file, Path sharedFile) {
        this.file = file.toAbsolutePath().normalize();
        this.sharedFile = sharedFile == null ? null : sharedFile.toAbsolutePath().normalize();
    }

    public static PublisherIdentityStore defaultLocation() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        Path shared = defaultSharedFile();
        return forProfile(moveOutOfConfig(legacyConfigFile(configDir),
                profileIdentityFile(shared, configDir)), shared);
    }

    /**
     * {@link #inspect} for the default location. A report only looks: an identity still in the
     * config folder is inspected where it is and moves when publishing next needs it.
     */
    public static Diagnostics inspectDefaultLocation() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        Path shared = defaultSharedFile();
        return forProfile(inspectedProfileFile(legacyConfigFile(configDir),
                profileIdentityFile(shared, configDir)), shared).inspect();
    }

    /** The file {@link #moveOutOfConfig} would leave in use, without moving anything. */
    static Path inspectedProfileFile(Path inConfig, Path file) {
        return Files.isRegularFile(inConfig, LinkOption.NOFOLLOW_LINKS)
                && !Files.exists(file, LinkOption.NOFOLLOW_LINKS) ? inConfig : file;
    }

    private static Path defaultSharedFile() {
        return sharedIdentityFile(
                System.getProperty("os.name", ""), Path.of(System.getProperty("user.home")),
                System.getenv("APPDATA"), System.getenv("XDG_CONFIG_HOME"));
    }

    private static Path legacyConfigFile(Path configDir) {
        return configDir.resolve(Waypointer.MOD_ID).resolve("publisher").resolve("identity.json");
    }

    /**
     * Where this game instance keeps its signing key: in the user's own application data, next to
     * the shared identity. Config folders get zipped into modpacks and bug reports; the key that
     * signs catalog requests must not travel with them.
     */
    static Path profileIdentityFile(Path sharedFile, Path configDir) {
        byte[] instance = configDir.toAbsolutePath().normalize().toString().getBytes(StandardCharsets.UTF_8);
        try {
            String id = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(instance), 0, 8);
            return sharedFile.resolveSibling("profiles").resolve(id).resolve("identity.json");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * Moves an identity that earlier versions kept in the config folder to {@code file} and returns
     * the path to use. Nothing is deleted: an identity that cannot take the new place is kept beside it.
     */
    static Path moveOutOfConfig(Path inConfig, Path file) {
        if (!Files.isRegularFile(inConfig, LinkOption.NOFOLLOW_LINKS)) return file;
        synchronized (CREATION_LOCK) {
            try {
                Files.createDirectories(file.getParent());
                Path target = Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                        ? file.resolveSibling("identity.from-config.json") : file;
                try {
                    Files.move(inConfig, target, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException acrossDrives) {
                    // Owner-only from its first byte; a plain copy would hold the key under
                    // inherited permissions until tightened, or for good if the delete failed.
                    if (Files.size(inConfig) > MAX_FILE_BYTES) throw acrossDrives;
                    CatalogAtomicFile.replace(target, Files.readAllBytes(inConfig), "identity-",
                            PublisherIdentityStore::setOwnerOnlyPermissions);
                    Files.delete(inConfig);
                }
                setOwnerOnlyPermissions(target);
                Files.deleteIfExists(inConfig.resolveSibling("identity.lock"));
                return file;
            } catch (IOException | RuntimeException failure) {
                Waypointer.LOGGER.warn("Could not move the publisher identity out of the config folder; "
                        + "using it where it is", failure);
                return Files.isRegularFile(inConfig, LinkOption.NOFOLLOW_LINKS) ? inConfig : file;
            }
        }
    }

    static PublisherIdentityStore forProfile(Path profileFile, Path sharedFile) {
        if (profileFile.toAbsolutePath().normalize().equals(sharedFile.toAbsolutePath().normalize())) {
            return new PublisherIdentityStore(profileFile);
        }
        return new PublisherIdentityStore(profileFile, sharedFile);
    }

    static Path sharedIdentityFile(String osName, Path home, String appData, String xdgConfig) {
        String os = osName.toLowerCase(Locale.ROOT);
        Path base;
        if (os.contains("mac")) base = home.resolve("Library/Application Support");
        else if (os.contains("win")) base = absoluteOrDefault(appData, home.resolve("AppData/Roaming"));
        else base = absoluteOrDefault(xdgConfig, home.resolve(".config"));
        return base.resolve("waypointer/publisher/identity.json");
    }

    private static Path absoluteOrDefault(String value, Path fallback) {
        if (value == null || value.isBlank()) return fallback;
        Path path = Path.of(value);
        return path.isAbsolute() ? path : fallback;
    }

    public Path file() {
        return file;
    }

    private Path lockFile() {
        return file.getParent().resolve("identity.lock");
    }

    /** What the debug report found in one identity file. */
    public enum FileState { NOT_CONFIGURED, MISSING, VERIFIED, UNREADABLE }

    /** How the profile identity and the shared one relate. */
    public enum Comparison { UNAVAILABLE, DIFFERENT_KEYS, SAME_KEY_DIFFERENT_NAMES, MATCH }

    public record IdentityStatus(FileState state, String publisherId, String publisherName,
                                 MinecraftLink minecraftLink) {
        public IdentityStatus(FileState state) {
            this(state, null, null, null);
        }
    }

    public record Diagnostics(IdentityStatus profile, IdentityStatus shared, Comparison comparison) { }

    public Diagnostics inspect() {
        IdentityStatus profile = inspectFile(file);
        IdentityStatus shared = sharedFile == null
                ? new IdentityStatus(FileState.NOT_CONFIGURED) : inspectFile(sharedFile);
        Comparison comparison = Comparison.UNAVAILABLE;
        if (profile.publisherId() != null && shared.publisherId() != null) {
            comparison = !profile.publisherId().equals(shared.publisherId()) ? Comparison.DIFFERENT_KEYS
                    : !Objects.equals(profile.publisherName(), shared.publisherName())
                    ? Comparison.SAME_KEY_DIFFERENT_NAMES : Comparison.MATCH;
        }
        return new Diagnostics(profile, shared, comparison);
    }

    private static IdentityStatus inspectFile(Path path) {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return new IdentityStatus(FileState.MISSING);
        try {
            PublisherIdentity identity = new PublisherIdentityStore(path).readIdentity();
            return new IdentityStatus(FileState.VERIFIED, identity.publisherId(),
                    identity.publisherName(), identity.minecraftLink());
        } catch (RuntimeException failure) {
            return new IdentityStatus(FileState.UNREADABLE);
        }
    }

    public PublisherIdentity loadOrCreate() {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return load();
        PublisherIdentity inherited = sharedFile == null ? null
                : new PublisherIdentityStore(sharedFile).loadOrCreate();
        loadOrCreate(inherited);
        return load();
    }

    private PublisherIdentity loadOrCreate(PublisherIdentity inherited) {
        synchronized (CREATION_LOCK) {
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return load();
            Path parent = file.getParent();
            if (parent == null) {
                throw new CatalogStorageException("Publisher identity path has no parent");
            }
            try {
                Files.createDirectories(parent);
                return CatalogFileLock.with(lockFile(), () -> {
                    if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                        writeNew(inherited == null
                                ? PublisherIdentity.generate(Instant.now()) : inherited);
                    }
                    return readIdentity();
                });
            } catch (IOException failure) {
                throw new CatalogStorageException(
                        "Could not lock the publisher identity", failure);
            }
        }
    }

    public PublisherIdentity load() {
        PublisherIdentity local = readIdentity();
        PublisherIdentity shared = sharedIdentity(local);
        if (shared == null || !shared.publisherId().equals(local.publisherId())) return local;
        if (shared.publisherName() != null) requireMatchingName(local, shared);
        boolean adoptName = shared.publisherName() != null && local.publisherName() == null;
        boolean adoptLink = MinecraftLink.newer(shared.minecraftLink(), local.minecraftLink());
        if (!adoptName && !adoptLink) return local;
        synchronized (CREATION_LOCK) {
            try {
                return CatalogFileLock.with(lockFile(), () -> adoptShared(shared));
            } catch (IOException failure) {
                throw new CatalogStorageException("Could not synchronize the publisher identity", failure);
            }
        }
    }

    private PublisherIdentity adoptShared(PublisherIdentity shared) {
        PublisherIdentity current = readIdentity();
        if (!current.publisherId().equals(shared.publisherId())) {
            throw new CatalogStorageException("Publisher identity changed while synchronizing it");
        }
        if (shared.publisherName() != null) requireMatchingName(current, shared);
        PublisherIdentity next = current;
        if (current.publisherName() == null && shared.publisherName() != null) {
            next = next.withPublisherName(shared.publisherName());
        }
        if (MinecraftLink.newer(shared.minecraftLink(), current.minecraftLink())) {
            next = next.withMinecraftLink(MinecraftLink.merge(
                    current.minecraftLink(), shared.minecraftLink()));
        }
        if (next != current) writeReplacement(next);
        return readIdentity();
    }

    private static void requireMatchingName(PublisherIdentity local, PublisherIdentity shared) {
        if (local.publisherName() != null && !local.publisherName().equals(shared.publisherName())) {
            throw new CatalogStorageException("Publisher names disagree for the same identity. "
                    + "Restore a matching identity.json backup.");
        }
    }

    private PublisherIdentity readIdentity() {
        rejectUnsafeFile();
        try {
            long size = Files.size(file);
            if (size <= 0 || size > MAX_FILE_BYTES) throw invalidIdentity(null);
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            int schema = root.get("schema").getAsInt();
            if (schema < LEGACY_SCHEMA || schema > LINKED_SCHEMA
                    || !PublisherIdentity.ALGORITHM.equals(root.get("algorithm").getAsString())) {
                throw invalidIdentity(null);
            }
            byte[] publicBytes = decode(root, "publicKeySpki");
            byte[] privateBytes = decode(root, "privateKeyPkcs8");
            Instant createdAt = Instant.parse(root.get("createdAt").getAsString());
            KeyFactory keyFactory = KeyFactory.getInstance(PublisherIdentity.ALGORITHM);
            PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(publicBytes));
            PrivateKey privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateBytes));
            String publisherName = schema >= NAMED_SCHEMA && root.has("publisherName")
                    ? PublisherNamePolicy.requireValid(
                            root.get("publisherName").getAsString())
                    : null;
            MinecraftLink link = schema >= LINKED_SCHEMA && root.has("minecraftLink")
                    ? parseLink(root.get("minecraftLink")) : null;
            PublisherIdentity identity = new PublisherIdentity(
                    publicKey, privateKey, createdAt, publisherName, link);
            byte[] probe = PublisherIdentity.identityProbe();
            if (!identity.verifies(probe, identity.sign(probe))) throw invalidIdentity(null);
            return identity;
        } catch (Exception failure) {
            throw invalidIdentity(failure);
        }
    }

    /**
     * Saves the catalog's link to a Minecraft account in this profile and, for the same signing
     * key, in the shared copy, so every profile on this computer publishes as that account.
     */
    public PublisherIdentity saveMinecraftLink(PublisherIdentity identity, MinecraftLink link) {
        if (identity == null || link == null) throw new IllegalArgumentException("Identity and link are required");
        synchronized (CREATION_LOCK) {
            Path parent = file.getParent();
            if (parent == null) {
                throw new CatalogStorageException("Publisher identity path has no parent");
            }
            try {
                Files.createDirectories(parent);
                return CatalogFileLock.with(lockFile(), () -> {
                    PublisherIdentity stored = readIdentity();
                    if (!stored.publisherId().equals(identity.publisherId())) {
                        throw new IllegalStateException(
                                "Publisher identity changed before its Minecraft link was saved");
                    }
                    PublisherIdentity linked = stored.withMinecraftLink(
                            MinecraftLink.merge(stored.minecraftLink(), link));
                    writeReplacement(linked);
                    if (sharedFile != null) {
                        PublisherIdentity sharedIdentity = sharedIdentity(stored);
                        if (sharedIdentity != null
                                && sharedIdentity.publisherId().equals(linked.publisherId())) {
                            try {
                                new PublisherIdentityStore(sharedFile).saveMinecraftLink(
                                        sharedIdentity, linked.minecraftLink());
                            } catch (RuntimeException failure) {
                                Waypointer.LOGGER.warn("Could not save the Minecraft link in the shared "
                                        + "publisher identity; this profile keeps it", failure);
                            }
                        }
                    }
                    return readIdentity();
                });
            } catch (IOException failure) {
                throw new CatalogStorageException("Could not save the Minecraft account link", failure);
            }
        }
    }

    private PublisherIdentity sharedIdentity(PublisherIdentity local) {
        if (sharedFile == null) return null;
        try {
            return new PublisherIdentityStore(sharedFile).loadOrCreate(local);
        } catch (CatalogStorageException failure) {
            Waypointer.LOGGER.warn("Could not synchronize the shared publisher identity; "
                    + "the current profile identity is still available", failure);
            return null;
        }
    }

    private void writeNew(PublisherIdentity identity) {
        Path parent = file.getParent();
        if (parent == null) {
            throw new CatalogStorageException("Publisher identity path has no parent");
        }
        try {
            Files.createDirectories(parent);
            if (Files.isSymbolicLink(file)) throw invalidIdentity(null);
            byte[] json = serialize(identity).getBytes(StandardCharsets.UTF_8);
            CatalogAtomicFile.create(
                    file, json, "identity-", PublisherIdentityStore::setOwnerOnlyPermissions);
        } catch (IOException failure) {
            throw new CatalogStorageException("Could not save the publisher identity", failure);
        }
    }

    private void writeReplacement(PublisherIdentity identity) {
        Path parent = file.getParent();
        if (parent == null) {
            throw new CatalogStorageException("Publisher identity path has no parent");
        }
        try {
            rejectUnsafeFile();
            byte[] json = serialize(identity).getBytes(StandardCharsets.UTF_8);
            CatalogAtomicFile.replace(
                    file, json, "identity-", PublisherIdentityStore::setOwnerOnlyPermissions);
        } catch (IOException failure) {
            throw new CatalogStorageException("Could not save the publisher identity", failure);
        }
    }

    private void rejectUnsafeFile() {
        if (Files.isSymbolicLink(file)
                || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw invalidIdentity(null);
        }
    }

    private static byte[] decode(JsonObject root, String key) {
        if (!root.has(key) || !root.get(key).isJsonPrimitive()) throw invalidIdentity(null);
        try {
            return Base64.getUrlDecoder().decode(root.get(key).getAsString());
        } catch (IllegalArgumentException failure) {
            throw invalidIdentity(failure);
        }
    }

    /** A damaged link only costs a fresh proof, never the signing key, so it is dropped. */
    private static MinecraftLink parseLink(JsonElement element) {
        try {
            return parseLinkObject(element.getAsJsonObject());
        } catch (RuntimeException damaged) {
            Waypointer.LOGGER.warn("Ignoring an unreadable Minecraft account link in identity.json");
            return null;
        }
    }

    private static MinecraftLink parseLinkObject(JsonObject link) {
        return new MinecraftLink(
                link.get("accountPublisherId").getAsString(),
                link.get("minecraftUuid").getAsString(),
                link.get("minecraftName").getAsString(),
                link.get("publisherName").getAsString(),
                link.get("verified").getAsBoolean(),
                link.get("linkExpiresAt").getAsLong(),
                Instant.parse(link.get("linkedAt").getAsString()),
                link.has("deviceRoutesOwner") ? link.get("deviceRoutesOwner").getAsString() : null);
    }

    private static JsonObject serializeLink(MinecraftLink link) {
        JsonObject object = new JsonObject();
        object.addProperty("accountPublisherId", link.accountPublisherId());
        object.addProperty("minecraftUuid", link.minecraftUuid());
        object.addProperty("minecraftName", link.minecraftName());
        object.addProperty("publisherName", link.publisherName());
        object.addProperty("verified", link.verified());
        object.addProperty("linkExpiresAt", link.linkExpiresAt());
        object.addProperty("linkedAt", link.linkedAt().toString());
        object.addProperty("deviceRoutesOwner", link.deviceRoutesOwner());
        return object;
    }

    /**
     * Files without a link keep the previous schema so an older Waypointer can still read them;
     * a linked file needs this version to keep its link.
     */
    private static String serialize(PublisherIdentity identity) {
        JsonObject root = new JsonObject();
        root.addProperty("schema", identity.linked() ? LINKED_SCHEMA : NAMED_SCHEMA);
        root.addProperty("algorithm", PublisherIdentity.ALGORITHM);
        root.addProperty("publicKeySpki",
                PublisherIdentity.base64Url(identity.publicKeyEncoded()));
        root.addProperty("privateKeyPkcs8",
                PublisherIdentity.base64Url(identity.privateKeyEncoded()));
        root.addProperty("createdAt", identity.createdAt().toString());
        if (identity.publisherName() != null) {
            root.addProperty("publisherName", identity.publisherName());
        }
        if (identity.linked()) root.add("minecraftLink", serializeLink(identity.minecraftLink()));
        return root.toString() + System.lineSeparator();
    }

    static void setOwnerOnlyPermissions(Path path) throws IOException {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(path, OWNER_ONLY);
            return;
        }
        AclFileAttributeView acl = Files.getFileAttributeView(
                path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl == null) {
            throw new IOException("The filesystem cannot protect the publisher private key");
        }
        UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
        AclEntry ownerOnly = AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(owner)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .build();
        acl.setAcl(List.of(ownerOnly));
    }

    private static CatalogStorageException invalidIdentity(Throwable cause) {
        String message = "Publisher identity is invalid. Restore identity.json from a backup or move it aside manually.";
        return cause == null ? new CatalogStorageException(message)
                : new CatalogStorageException(message, cause);
    }
}
