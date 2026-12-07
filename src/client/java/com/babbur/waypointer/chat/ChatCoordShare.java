package com.babbur.waypointer.chat;


import com.babbur.waypointer.text.CoordScanner;
import net.minecraft.util.StringUtil;

/** The chat line {@code /wp coords} sends, in the format CoordScanner and other mods detect. */
public final class ChatCoordShare {

    /** Vanilla's chat message limit; longer messages are rejected. */
    static final int MAX_MESSAGE_LENGTH = 256;

    private ChatCoordShare() {}

    public static String format(int x, int y, int z, String label) {
        String coords = "x: " + x + ", y: " + y + ", z: " + z;
        // Servers disconnect clients that send formatting codes or control characters.
        String text = label == null ? "" : StringUtil.filterText(label).strip().replaceAll("\\s+", " ");
        if (text.isEmpty()) return coords;
        String message = coords + " " + text;
        return message.length() <= MAX_MESSAGE_LENGTH
                ? message : message.substring(0, MAX_MESSAGE_LENGTH).strip();
    }
}
