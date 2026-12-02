package com.babbur.waypointer.catalog;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.world.entity.player.ProfileKeyPair;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The running game's session. The proof for the catalog is built from what the game already
 * holds or can fetch through authlib: the Mojang-certified profile key pair (the chat-signing
 * key) and a freshly fetched, Mojang-signed {@code textures} profile property. The access token
 * stays inside the game's key manager and authlib. The same source compiles on every supported
 * target: the session service and its profile result changed type names across authlib
 * versions, so neither is named here.
 */
public final class MinecraftClientSession implements MinecraftSession {
    public static final MinecraftClientSession INSTANCE = new MinecraftClientSession();
    private static final long KEY_TIMEOUT_SECONDS = 30;

    private MinecraftClientSession() {
    }

    @Override
    public Account current() {
        try {
            User user = Minecraft.getInstance().getUser();
            if (user == null || user.getProfileId() == null
                    || user.getName() == null || user.getName().isBlank()) {
                return null;
            }
            return new Account(user.getProfileId(), user.getName());
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    @Override
    public ProfileKey profileKey() {
        Minecraft client = Minecraft.getInstance();
        if (client == null) throw accountRequired("No Minecraft session is running");
        ProfileKeyPairManager keys = keyManager(client);
        Optional<ProfileKeyPair> prepared;
        try {
            prepared = keys.prepareKeyPair().get(KEY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable("Interrupted while preparing the profile keys");
        } catch (ExecutionException | TimeoutException failure) {
            throw unavailable("Minecraft services did not provide profile keys ("
                    + failure.getClass().getSimpleName() + ")");
        }
        var pair = prepared.orElseThrow(() -> accountRequired("This session has no Minecraft profile keys"));
        var data = pair.publicKey().data();
        return profileKey(data.key(), data.expiresAt(), data.keySignature(), pair.privateKey(),
                System.currentTimeMillis());
    }

    @Override
    public SignedProfile signedProfile(UUID profileId) {
        Minecraft client = Minecraft.getInstance();
        if (client == null) throw accountRequired("No Minecraft session is running");
        GameProfile profile;
        try {
            // requireSecure: Mojang signs the properties; this is a fresh request, not the cache.
            var result = client.services().sessionService().fetchProfile(profileId, true);
            profile = result == null ? null : result.profile();
        } catch (RuntimeException failure) {
            throw unavailable("Minecraft services did not return the profile ("
                    + failure.getClass().getSimpleName() + ")");
        }
        return signedProfile(profile);
    }

    /** NoChatReports hides the key manager from callers; the game itself still holds it. */
    private static ProfileKeyPairManager keyManager(Minecraft client) {
        ProfileKeyPairManager exposed = client.getProfileKeyPairManager();
        if (exposed != ProfileKeyPairManager.EMPTY_KEY_MANAGER
                || !FabricLoader.getInstance().isModLoaded("nochatreports")) {
            return exposed;
        }
        try {
            var field = Minecraft.class.getDeclaredField("profileKeyPairManager");
            if (field.trySetAccessible() && field.get(client) instanceof ProfileKeyPairManager keys) return keys;
        } catch (ReflectiveOperationException | RuntimeException hidden) {
            // Fall through: without the key manager there is nothing to prove with.
        }
        return exposed;
    }

    /** The key pair if Mojang's certificate is present and still valid at {@code nowMillis}. */
    static ProfileKey profileKey(PublicKey publicKey, Instant expiresAt, byte[] mojangSignature,
                                 PrivateKey privateKey, long nowMillis) {
        if (publicKey == null || privateKey == null || expiresAt == null
                || mojangSignature == null || mojangSignature.length == 0) {
            throw accountRequired("The Minecraft profile keys are incomplete");
        }
        if (expiresAt.toEpochMilli() <= nowMillis) {
            throw accountRequired("The Minecraft profile keys have expired");
        }
        return new ProfileKey(publicKey, expiresAt.toEpochMilli(), mojangSignature.clone(), privateKey);
    }

    /** The signed {@code textures} property; anything less means Mojang did not really answer. */
    static SignedProfile signedProfile(GameProfile profile) {
        if (profile == null) throw unavailable("Minecraft services returned no profile");
        for (Property property : profile.properties().get("textures")) {
            if (property.value() != null && !property.value().isEmpty() && property.hasSignature()) {
                return new SignedProfile(property.value(), property.signature());
            }
        }
        throw unavailable("Minecraft services returned an unsigned profile");
    }

    private static MinecraftLinkException accountRequired(String message) {
        return new MinecraftLinkException(MinecraftLinkException.Reason.ACCOUNT_REQUIRED, message);
    }

    private static MinecraftLinkException unavailable(String message) {
        return new MinecraftLinkException(MinecraftLinkException.Reason.SERVICES_UNAVAILABLE, message);
    }
}
