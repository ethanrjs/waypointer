package com.babbur.waypointer.catalog;

import java.util.UUID;

/**
 * The game's signed-in Minecraft session, as far as the catalog link needs it. The access token
 * never passes through here: {@link #joinServer} hands it straight to Mojang's session service.
 */
public interface MinecraftSession {
    record Account(UUID profileId, String name) {
    }

    /** The current session's profile, or null when there is none. */
    Account current();

    /**
     * Proves the current session to Mojang for {@code serverId}. Blocks on the network.
     *
     * @throws MinecraftLinkException when there is no usable session or Mojang refuses or is down
     */
    void joinServer(String serverId);
}
