package com.babbur.waypointer.debug;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RouteIdDiagnosticsTest {

    @Test
    void reportsZonesNextNumbersAndRoutesWithoutIdsWithoutNames() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("dungeon_m7", "Master Mode M7"));
        WaypointGroup first = WaypointGroup.create("Secret name", "hub");
        WaypointGroup second = WaypointGroup.create("Second", "hub");
        WaypointGroup odd = WaypointGroup.create("Odd", "my island!");
        manager.add(first);
        manager.add(second);
        manager.add(odd);
        manager.remove(second.id());

        var report = RouteIdDiagnostics.report(manager);
        assertEquals("@m7:1", report.summary().defaultId());
        assertEquals("dungeon_f7", report.summary().sharedZone());
        RouteIdDiagnostics.ZoneIds hub = report.zones().stream()
                .filter(zone -> zone.zoneId().equals("hub")).findFirst().orElseThrow();
        assertEquals(List.of("@hub1"), hub.usedIds());
        assertEquals("@hub3", hub.nextId());
        assertEquals(1, hub.retired());
        assertEquals(1, report.problems().size(), report.problems().toString());
        RouteIdDiagnostics.Problem problem = report.problems().getFirst();
        assertEquals(RouteIdDiagnostics.ProblemKind.NO_ID, problem.kind());
        assertEquals(RouteIdDiagnostics.NoIdReason.ZONE_NOT_TYPABLE, problem.reason());
        assertFalse(report.toString().contains("Secret name"), "route names stay out of the report");
    }
}
