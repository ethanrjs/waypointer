package com.babbur.waypointer.update;

import com.babbur.waypointer.Waypointer;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The one User-Agent every Waypointer HTTP request sends (catalog, updates, languages, feedback):
 * the mod and its version, and where to reach its author, as Modrinth's API asks for.
 */
public final class WaypointerUserAgent {
    private static final String CONTACT = "+https://github.com/ethanrjs/waypointer";

    private WaypointerUserAgent() {
    }

    /** The installed mod's version, or "unknown" outside a Fabric game. */
    public static String modVersion() {
        return Holder.VERSION;
    }

    public static String value() {
        return forVersion(modVersion());
    }

    public static String forVersion(String version) {
        String shown = version == null || version.isBlank() ? "unknown" : version.strip();
        return "Waypointer/" + shown + " (" + CONTACT + ")";
    }

    private static final class Holder {
        private static final String VERSION = lookUpVersion();

        private static String lookUpVersion() {
            try {
                return FabricLoader.getInstance().getModContainer(Waypointer.MOD_ID)
                        .map(container -> container.getMetadata().getVersion().getFriendlyString())
                        .orElse("unknown");
            } catch (RuntimeException | LinkageError outsideTheGame) {
                return "unknown";
            }
        }
    }
}
