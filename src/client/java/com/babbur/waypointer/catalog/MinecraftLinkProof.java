package com.babbur.waypointer.catalog;

import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * What the catalog checks offline to tie this device to a Minecraft account: Mojang's
 * certificate for the profile key, the profile key's signature over the catalog's challenge
 * (bound to this device and catalog), and Mojang's signed profile naming the account. Every
 * binary field is standard Base64 with padding.
 */
record MinecraftLinkProof(
        String challenge,
        String uuid,
        String publicKey,
        long certificateExpiresAt,
        String certificateSignature,
        String challengeSignature,
        String profileValue,
        String profileSignature) {

    static final String SCHEME = "WAYPOINTER-MINECRAFT-LINK-V1";

    /** The exact bytes the profile key signs. */
    static byte[] challengePreimage(String audience, String devicePublisherId, String challenge) {
        return (SCHEME + "\n" + audience + "\n" + devicePublisherId + "\n" + challenge + "\n")
                .getBytes(StandardCharsets.US_ASCII);
    }

    static MinecraftLinkProof create(
            String challenge, String audience, String devicePublisherId, UUID profileId,
            MinecraftSession.ProfileKey key, MinecraftSession.SignedProfile profile) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(profile, "profile");
        byte[] signature;
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(key.privateKey());
            signer.update(challengePreimage(audience, devicePublisherId, challenge));
            signature = signer.sign();
        } catch (Exception failure) {
            throw new MinecraftLinkException(MinecraftLinkException.Reason.ACCOUNT_REQUIRED,
                    "The Minecraft profile key could not sign the challenge");
        }
        Base64.Encoder base64 = Base64.getEncoder();
        return new MinecraftLinkProof(challenge, MinecraftLink.uuidHex(profileId),
                base64.encodeToString(key.publicKey().getEncoded()), key.expiresAtMillis(),
                base64.encodeToString(key.mojangSignature()), base64.encodeToString(signature),
                profile.value(), profile.signature());
    }
}
