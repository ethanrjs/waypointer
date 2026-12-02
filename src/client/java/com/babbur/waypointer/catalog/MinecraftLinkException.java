package com.babbur.waypointer.catalog;

/** Linking this device to the player's Minecraft account failed; catalog writes stop here. */
public final class MinecraftLinkException extends RuntimeException {
    public enum Reason {
        /** No genuine signed-in Minecraft account (offline session, expired login, refused by Mojang). */
        ACCOUNT_REQUIRED,
        /** Mojang's services (or the catalog's view of them) are down; try again later. */
        SERVICES_UNAVAILABLE,
        RATE_LIMITED,
        /** The route belongs to a different Minecraft account than the one signed in. */
        WRONG_ACCOUNT,
        FAILED
    }

    private final Reason reason;

    public MinecraftLinkException(Reason reason, String message) {
        this(reason, message, null);
    }

    public MinecraftLinkException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason == null ? Reason.FAILED : reason;
    }

    public Reason reason() {
        return reason;
    }

    static Reason reasonFor(CatalogApiException api) {
        if ("minecraft_verification_failed".equals(api.code())) return Reason.ACCOUNT_REQUIRED;
        if ("minecraft_unavailable".equals(api.code()) || api.status() == 503) {
            return Reason.SERVICES_UNAVAILABLE;
        }
        if (api.status() == 429 || "rate_limited".equals(api.code())) return Reason.RATE_LIMITED;
        return Reason.FAILED;
    }
}
