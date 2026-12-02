package com.babbur.waypointer.compat;

import net.minecraft.client.Minecraft;

/**
 * 26.1.2 / 26.2: vanilla's GLFW clipboard path already copies text of 8 KiB or more through a heap
 * buffer ({@code MemoryUtil.memAlloc}), so there is no stack limit to work around.
 */
public final class ClipboardCompat {

    private ClipboardCompat() {
    }

    public static void setClipboard(Minecraft minecraft, String text) {
        minecraft.keyboardHandler.setClipboard(text);
    }
}
