package com.babbur.waypointer.screen.ui;

import com.babbur.waypointer.compat.InputCompat;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

/**
 * Modifier keys for input that carries no modifier bits (wheel scrolls, drags). Key and click
 * handlers should read the modifiers on their event instead.
 */
public final class Modifiers {

    private Modifiers() {}

    public static boolean shiftDown() {
        return eitherDown(InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT);
    }

    public static boolean controlDown() {
        return eitherDown(InputConstants.KEY_LCONTROL, InputConstants.KEY_RCONTROL);
    }

    private static boolean eitherDown(int left, int right) {
        var window = Minecraft.getInstance().getWindow();
        return InputCompat.isKeyDown(window, left) || InputCompat.isKeyDown(window, right);
    }
}
