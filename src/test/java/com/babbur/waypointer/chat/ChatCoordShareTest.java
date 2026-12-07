package com.babbur.waypointer.chat;


import com.babbur.waypointer.text.CoordScanner;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatCoordShareTest {

    @Test
    void sendsCoordinatesAloneOrFollowedByTheLabel() {
        assertEquals("x: 12, y: 70, z: -4", ChatCoordShare.format(12, 70, -4, ""));
        assertEquals("x: 12, y: 70, z: -4", ChatCoordShare.format(12, 70, -4, null));
        assertEquals("x: 12, y: 70, z: -4 boss", ChatCoordShare.format(12, 70, -4, "  boss "));
        assertEquals("x: 12, y: 70, z: -4 big boss", ChatCoordShare.format(12, 70, -4, "big   boss"));
    }

    @Test
    void theSentLineIsDetectedAsExactlyOneCoordinateWhateverTheLabel() {
        for (String label : List.of("", "boss", "3", "3 4", "3 4 bosses")) {
            assertEquals(List.of(new CoordScanner.Coord(12, 70, -4)),
                    CoordScanner.scan("[MVP+] Babbur: " + ChatCoordShare.format(12, 70, -4, label)), label);
        }
    }

    @Test
    void dropsCharactersServersRejectAndStaysWithinTheChatLimit() {
        String sent = ChatCoordShare.format(1, 2, 3, "§cbo\nss");
        assertTrue(sent.chars().noneMatch(c -> c == '§' || c < ' '), sent);
        assertTrue(ChatCoordShare.format(1, 2, 3, "a".repeat(400)).length()
                <= ChatCoordShare.MAX_MESSAGE_LENGTH);
    }
}
