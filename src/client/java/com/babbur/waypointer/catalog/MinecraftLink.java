package com.babbur.waypointer.catalog;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The catalog's confirmation that this device key publishes for one Minecraft account. The
 * device key still signs every request; the account ID is what the catalog files routes under.
 *
 * @param accountPublisherId the account's publisher ID (one per Minecraft UUID)
 * @param minecraftUuid      the account's UUID as 32 lowercase hex digits
 * @param minecraftName      the session name that was proven to Mojang when linking
 * @param publisherName      the public author name the catalog shows for the account
 * @param verified           what the catalog reported as {@code verified}
 * @param linkExpiresAt      epoch seconds after which the catalog wants a fresh proof
 * @param linkedAt           when this device received the link
 * @param deviceRoutesOwner  the account that received this device's routes from before any link
 */
public record MinecraftLink(
        String accountPublisherId,
        String minecraftUuid,
        String minecraftName,
        String publisherName,
        boolean verified,
        long linkExpiresAt,
        Instant linkedAt,
        String deviceRoutesOwner) {

    static final Pattern PUBLISHER_ID = Pattern.compile("wp_[A-Za-z0-9_-]{43}");
    static final Pattern UUID_HEX = Pattern.compile("[0-9a-f]{32}");
    private static final Pattern MINECRAFT_NAME = Pattern.compile("[!-~]{1,32}");

    public MinecraftLink {
        requireMatch(accountPublisherId, PUBLISHER_ID, "account publisher ID");
        requireMatch(minecraftUuid, UUID_HEX, "Minecraft UUID");
        requireMatch(minecraftName, MINECRAFT_NAME, "Minecraft name");
        PublisherNamePolicy.requireValid(publisherName);
        if (linkExpiresAt <= 0L) throw new IllegalArgumentException("Invalid link expiry");
        Objects.requireNonNull(linkedAt, "linkedAt");
        if (deviceRoutesOwner == null) deviceRoutesOwner = accountPublisherId;
        requireMatch(deviceRoutesOwner, PUBLISHER_ID, "device routes owner");
    }

    public static String uuidHex(UUID uuid) {
        return uuid.toString().replace("-", "").toLowerCase(Locale.ROOT);
    }

    /** Whether the link was made for this Minecraft profile. */
    public boolean belongsTo(UUID profileId) {
        return profileId != null && minecraftUuid.equals(uuidHex(profileId));
    }

    public Instant expiresAt() {
        return Instant.ofEpochSecond(linkExpiresAt);
    }

    /** True once {@code now + margin} reaches the expiry. */
    public boolean expiresWithin(Instant now, Duration margin) {
        return !now.plus(margin).isBefore(expiresAt());
    }

    /**
     * The link to keep after {@code next} arrives: the newest account data, but the device's
     * pre-link routes stay with whichever account received them first.
     */
    static MinecraftLink merge(MinecraftLink previous, MinecraftLink next) {
        if (next == null) return previous;
        String owner = previous == null ? next.accountPublisherId() : previous.deviceRoutesOwner();
        return new MinecraftLink(next.accountPublisherId(), next.minecraftUuid(), next.minecraftName(),
                next.publisherName(), next.verified(), next.linkExpiresAt(), next.linkedAt(), owner);
    }

    /** Whether {@code candidate} was received after {@code current}. */
    static boolean newer(MinecraftLink candidate, MinecraftLink current) {
        if (candidate == null) return false;
        return current == null || candidate.linkedAt().isAfter(current.linkedAt());
    }

    private static void requireMatch(String value, Pattern pattern, String name) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + name);
        }
    }
}
