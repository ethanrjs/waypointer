package com.babbur.waypointer.location;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SidebarTextsTest {

    @Test
    void stripsVanillaAndHypixelFormattingPairsFromVisibleText() {
        String stripped = SidebarTexts.buildStrippedText(List.of(
                "\u00A7aVisible \u00A7lName",
                "Dwarven B\u00A7uase Camp",
                "TU\u00A7xNG\u00A7u_1",
                "trailing\u00A7"
        ));

        assertEquals("Visible Name\nDwarven Base Camp\nTUNG_1\ntrailing", stripped);
        assertFalse(stripped.contains("\u00A7"));
    }

    @Test
    void hiddenOwnerTokensDoNotBlockTungstenMineshaftActivation() {
        String sidebar = SidebarTexts.buildStrippedText(List.of(
                "\u00A76⏣ Glacite Mineshafts",
                "07/23/26 m87\u00A7yD TU\u00A7xNG\u00A7u_1"
        ));
        Zone detected = Zone.refineIfDwarvenMinesContext(Zone.fromId("mineshaft"), sidebar);
        WaypointGroup route = new WaypointGroup(
                "tungsten-route", "Tungsten Route", "mineshaft_tungsten");
        route.add(Waypoint.at(1, 64, 1));
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.add(route);

        manager.onZoneChanged(detected);

        assertEquals("mineshaft_tungsten", detected.id());
        assertEquals(List.of(route), manager.activeGroups());
    }
}
