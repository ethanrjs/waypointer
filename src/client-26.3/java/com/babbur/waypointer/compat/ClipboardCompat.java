package com.babbur.waypointer.compat;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.function.Predicate;

/**
 * 26.3: same native call as vanilla's {@code ClipboardManager.setClipboard}, but through the
 * {@link ByteBuffer} overload with a heap allocation, because the {@code CharSequence} overload vanilla
 * uses encodes onto the 64 KiB LWJGL stack and throws for larger text.
 */
public final class ClipboardCompat {

    private ClipboardCompat() {
    }

    public static void setClipboard(Minecraft minecraft, String text) {
        setClipboard(text, SDLClipboard::SDL_SetClipboardText);
    }

    static void setClipboard(String text, Predicate<ByteBuffer> nativeSetter) {
        // Vanilla KeyboardHandler.setClipboard skips empty text too.
        if (text.isEmpty()) return;
        ByteBuffer utf8 = MemoryUtil.memUTF8(text, true);
        try {
            if (!nativeSetter.test(utf8)) {
                throw new IllegalStateException("SDL_SetClipboardText failed: " + sdlError());
            }
        } finally {
            MemoryUtil.memFree(utf8);
        }
    }

    private static String sdlError() {
        try {
            return SDLError.SDL_GetError();
        } catch (Throwable unavailable) {
            return "(SDL error unavailable: " + unavailable + ")";
        }
    }
}
