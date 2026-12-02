package com.babbur.waypointer.compat;

import com.babbur.waypointer.Waypointer;
import net.minecraft.client.Minecraft;

import java.util.Objects;

/**
 * The only way Waypointer writes the system clipboard.
 *
 * <p>Vanilla 26.3 copies through LWJGL's {@code SDL_SetClipboardText(CharSequence)}, which encodes
 * the text on the 64 KiB thread-local {@code MemoryStack} and throws
 * {@code OutOfMemoryError("Out of stack space.")} for 64 KiB or more of UTF-8. {@link ClipboardCompat}
 * encodes into a heap buffer there instead, so codes of any size are copied whole. Every failure,
 * including {@link Error}s from native glue, is logged and reported as {@code false}.
 */
public final class SafeClipboard {

    /**
     * UTF-8 bytes (without the terminator) that vanilla's own 26.3 clipboard call can take with
     * headroom for frames already on the LWJGL stack. Only matters for text that bypasses this class,
     * such as a chat {@code ClickEvent.CopyToClipboard}.
     */
    public static final int VANILLA_SAFE_BYTES = 48 * 1024;

    @FunctionalInterface
    public interface Sink {
        void write(String text) throws Exception;
    }

    private SafeClipboard() {
    }

    /** Copies {@code text}; returns {@code false} (after logging) instead of throwing. */
    public static boolean set(String text) {
        return set(text, SafeClipboard::writeToMinecraft);
    }

    /** Copies {@code text}, propagating any failure to the caller. */
    public static void write(String text) throws Exception {
        write(text, SafeClipboard::writeToMinecraft);
    }

    static boolean set(String text, Sink sink) {
        try {
            write(text, sink);
            return true;
        } catch (Throwable t) {
            Waypointer.LOGGER.warn("Clipboard write failed ({} chars)", text == null ? 0 : text.length(), t);
            return false;
        }
    }

    static void write(String text, Sink sink) throws Exception {
        sink.write(sanitize(Objects.requireNonNullElse(text, "")));
    }

    private static void writeToMinecraft(String text) throws Exception {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) throw new IllegalStateException("Minecraft is not running");
        if (!minecraft.isSameThread()) {
            throw new IllegalStateException("Clipboard writes must run on the client thread");
        }
        ClipboardCompat.setClipboard(minecraft, text);
    }

    /** Whether vanilla's own clipboard path (e.g. a chat copy click) can take {@code text} safely. */
    public static boolean fitsVanillaClipboard(String text) {
        return utf8Length(sanitize(Objects.requireNonNullElse(text, ""))) <= VANILLA_SAFE_BYTES;
    }

    private static final String REPLACEMENT = String.valueOf((char) 0xFFFD);

    /**
     * Replaces characters a NUL-terminated UTF-8 string cannot carry: NUL (would truncate the copy)
     * becomes a space and unpaired surrogates become U+FFFD. Returns {@code text} itself when clean,
     * so valid share codes are never altered.
     */
    public static String sanitize(String text) {
        StringBuilder safe = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String replacement = null;
            if (c == '\0') {
                replacement = " ";
            } else if (Character.isHighSurrogate(c)) {
                if (i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
                    if (safe != null) safe.append(c).append(text.charAt(i + 1));
                    i++;
                    continue;
                }
                replacement = REPLACEMENT;
            } else if (Character.isLowSurrogate(c)) {
                replacement = REPLACEMENT;
            }
            if (replacement != null && safe == null) {
                safe = new StringBuilder(text.length()).append(text, 0, i);
            }
            if (safe != null) {
                if (replacement != null) safe.append(replacement);
                else safe.append(c);
            }
        }
        return safe == null ? text : safe.toString();
    }

    /** UTF-8 length of well-formed text, as produced by {@link #sanitize(String)}. */
    public static int utf8Length(CharSequence text) {
        long bytes = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else {
                bytes += 3;
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, bytes);
    }
}
