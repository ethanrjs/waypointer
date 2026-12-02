package com.babbur.waypointer.catalog;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.exceptions.ForcedUsernameChangeException;
import com.mojang.authlib.exceptions.InsufficientPrivilegesException;
import com.mojang.authlib.exceptions.InvalidCredentialsException;
import com.mojang.authlib.exceptions.MinecraftClientException;
import com.mojang.authlib.exceptions.UserBannedException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

/**
 * The running game's session. Proves it with the same Mojang session-server join the game uses
 * to enter an online-mode server; the access token goes only to authlib, never to the catalog.
 * The session service is reached the same way on every supported target (its authlib type is
 * {@code MinecraftSessionService} before 26.3 and {@code SessionService} from 26.3, so it is
 * never named here).
 */
public final class MinecraftClientSession implements MinecraftSession {
    public static final MinecraftClientSession INSTANCE = new MinecraftClientSession();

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
    public void joinServer(String serverId) {
        Minecraft client = Minecraft.getInstance();
        User user = client == null ? null : client.getUser();
        if (user == null || user.getProfileId() == null) {
            throw new MinecraftLinkException(MinecraftLinkException.Reason.ACCOUNT_REQUIRED,
                    "No Minecraft session is signed in");
        }
        try {
            client.services().sessionService().joinServer(
                    user.getProfileId(), user.getAccessToken(), serverId);
        } catch (AuthenticationException | MinecraftClientException failure) {
            throw translate(failure);
        }
    }

    /**
     * Maps an authlib failure to what the player can do about it. Only the exception type is
     * kept: nothing from the request (and so nothing about the session) reaches logs or reports.
     */
    static MinecraftLinkException translate(Throwable failure) {
        MinecraftLinkException.Reason reason;
        if (failure instanceof AuthenticationUnavailableException
                || failure instanceof MinecraftClientException) {
            reason = MinecraftLinkException.Reason.SERVICES_UNAVAILABLE;
        } else if (failure instanceof InvalidCredentialsException
                || failure instanceof InsufficientPrivilegesException
                || failure instanceof UserBannedException
                || failure instanceof ForcedUsernameChangeException) {
            reason = MinecraftLinkException.Reason.ACCOUNT_REQUIRED;
        } else {
            reason = MinecraftLinkException.Reason.FAILED;
        }
        String type = failure == null ? "unknown" : failure.getClass().getSimpleName();
        return new MinecraftLinkException(reason, "Mojang did not accept the session join (" + type + ")");
    }
}
