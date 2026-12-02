package com.babbur.waypointer.catalog;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

public final class PublisherIdentity {
    static final String ALGORITHM = "Ed25519";

    private final PublicKey publicKey;
    private final PrivateKey privateKey;
    private final Instant createdAt;
    private final String publisherId;
    private final String publisherName;
    private final MinecraftLink minecraftLink;

    PublisherIdentity(PublicKey publicKey, PrivateKey privateKey, Instant createdAt) {
        this(publicKey, privateKey, createdAt, null, null);
    }

    PublisherIdentity(
            PublicKey publicKey, PrivateKey privateKey, Instant createdAt,
            String publisherName) {
        this(publicKey, privateKey, createdAt, publisherName, null);
    }

    PublisherIdentity(
            PublicKey publicKey, PrivateKey privateKey, Instant createdAt,
            String publisherName, MinecraftLink minecraftLink) {
        this.publicKey = publicKey;
        this.privateKey = privateKey;
        this.createdAt = createdAt;
        this.publisherId = publisherId(publicKey.getEncoded());
        this.publisherName = publisherName;
        this.minecraftLink = minecraftLink;
    }

    static PublisherIdentity generate(Instant now) {
        try {
            KeyPair pair = KeyPairGenerator.getInstance(ALGORITHM).generateKeyPair();
            return new PublisherIdentity(pair.getPublic(), pair.getPrivate(), now);
        } catch (Exception failure) {
            throw new IllegalStateException("Could not create a publisher identity", failure);
        }
    }

    /** This device's signing identity; every request is signed with it. */
    public String publisherId() {
        return publisherId;
    }

    /**
     * The publisher ID the catalog files this player's routes under: the linked Minecraft
     * account once there is a link, this device before that.
     */
    public String accountPublisherId() {
        return minecraftLink == null ? publisherId : minecraftLink.accountPublisherId();
    }

    public MinecraftLink minecraftLink() {
        return minecraftLink;
    }

    public boolean linked() {
        return minecraftLink != null;
    }

    /** The author name the catalog shows for this player's routes, or null before any link. */
    public String expectedAuthorName() {
        return minecraftLink == null ? publisherName : minecraftLink.publisherName();
    }

    /**
     * The name to show as "publishing as" for the given session profile: only a link made for
     * that profile counts. Null means the account still has to be verified.
     */
    public String verifiedNameFor(UUID profileId) {
        if (minecraftLink == null) return null;
        return profileId == null || minecraftLink.belongsTo(profileId) ? minecraftLink.publisherName() : null;
    }

    /**
     * Which publisher's records this player may see and manage under the given session profile:
     * the linked account when the link is for that profile, this device before any link, and
     * null when the link belongs to a different Minecraft account (its records stay hidden until
     * that account is active again).
     */
    public String ownerIdFor(UUID profileId) {
        if (minecraftLink == null) return publisherId;
        if (profileId == null || minecraftLink.belongsTo(profileId)) return minecraftLink.accountPublisherId();
        return null;
    }

    /**
     * Whether a route filed under {@code routePublisherId} belongs to this player: the linked
     * account's routes, and this device's own pre-link routes when they went to that account.
     */
    public boolean owns(String routePublisherId) {
        if (routePublisherId == null) return false;
        if (routePublisherId.equals(accountPublisherId())) return true;
        return routePublisherId.equals(publisherId)
                && (minecraftLink == null || minecraftLink.deviceRoutesOwner().equals(accountPublisherId()));
    }

    public String shortPublisherId() {
        return publisherId.substring(0, Math.min(publisherId.length(), 14));
    }

    public String publicKeyBase64() {
        return base64Url(publicKey.getEncoded());
    }

    public Instant createdAt() {
        return createdAt;
    }

    public String publisherName() {
        return publisherName;
    }

    PublisherIdentity withPublisherName(String name) {
        return new PublisherIdentity(publicKey, privateKey, createdAt, name, minecraftLink);
    }

    PublisherIdentity withMinecraftLink(MinecraftLink link) {
        return new PublisherIdentity(publicKey, privateKey, createdAt, publisherName, link);
    }

    public byte[] sign(byte[] message) {
        try {
            Signature signer = Signature.getInstance(ALGORITHM);
            signer.initSign(privateKey);
            signer.update(message);
            return signer.sign();
        } catch (Exception failure) {
            throw new IllegalStateException("Could not sign the catalog request", failure);
        }
    }

    boolean verifies(byte[] message, byte[] signature) {
        try {
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(publicKey);
            verifier.update(message);
            return verifier.verify(signature);
        } catch (Exception failure) {
            return false;
        }
    }

    byte[] publicKeyEncoded() {
        return publicKey.getEncoded().clone();
    }

    byte[] privateKeyEncoded() {
        return privateKey.getEncoded().clone();
    }

    static String publisherId(byte[] publicKeySpki) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKeySpki);
            return "wp_" + base64Url(digest);
        } catch (Exception failure) {
            throw new IllegalStateException("Could not derive the publisher ID", failure);
        }
    }

    static String base64Url(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    static byte[] identityProbe() {
        return "waypointer-publisher-identity".getBytes(StandardCharsets.US_ASCII);
    }
}
