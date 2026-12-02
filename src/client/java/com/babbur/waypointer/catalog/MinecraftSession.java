package com.babbur.waypointer.catalog;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.UUID;

/**
 * The game's signed-in Minecraft session, as far as the catalog link needs it. The access token
 * never passes through here: it stays inside authlib and the game's key manager.
 */
public interface MinecraftSession {
    record Account(UUID profileId, String name) {
    }

    /**
     * The session's Mojang-certified profile key pair (the one the game signs chat with).
     *
     * @param mojangSignature Mojang's (v2) signature over the public key and its expiry
     * @param expiresAtMillis when Mojang's certificate runs out, epoch milliseconds
     */
    record ProfileKey(PublicKey publicKey, long expiresAtMillis, byte[] mojangSignature, PrivateKey privateKey) {
        @Override
        public String toString() {
            return "ProfileKey[expiresAtMillis=" + expiresAtMillis + ", keys redacted]";
        }
    }

    /** The account's {@code textures} property exactly as Mojang signed it. */
    record SignedProfile(String value, String signature) {
    }

    /** The current session's profile, or null when there is none. */
    Account current();

    /**
     * The session's profile key pair. Blocks on the network when the game has to fetch it.
     *
     * @throws MinecraftLinkException ACCOUNT_REQUIRED without a usable key pair,
     *                                SERVICES_UNAVAILABLE when Mojang cannot be reached
     */
    ProfileKey profileKey();

    /**
     * A freshly fetched, Mojang-signed profile for {@code profileId} (never the game's cached
     * copy: the catalog only accepts a recent one). Blocks on the network.
     *
     * @throws MinecraftLinkException SERVICES_UNAVAILABLE when Mojang cannot be reached or
     *                                returns no signed profile
     */
    SignedProfile signedProfile(UUID profileId);
}
