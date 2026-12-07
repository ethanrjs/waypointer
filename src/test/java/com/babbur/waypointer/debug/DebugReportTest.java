package com.babbur.waypointer.debug;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugReportTest {

    private static DebugReport.Section section(String id, String title, DebugReport.Row... rows) {
        return new DebugReport.Section(id, Component.literal(title), null, null,
                DebugReportExport.Category.CORE, List.of(rows));
    }

    @Test
    void exportKeepsSectionIdsSoRedactionDoesNotDependOnTheHeadingText() {
        DebugReport report = new DebugReport(List.of(section(DebugReportIds.PUBLISHING_IDENTITY, "Identité de publication",
                new DebugReport.Row.Value(DebugReportIds.Keys.MINECRAFT_ACCOUNT, "SecretPlayer", DebugReport.Tone.PLAIN))));

        List<DebugReportExport.Section> exported = report.exportSections();
        assertEquals(DebugReportIds.PUBLISHING_IDENTITY, exported.getFirst().id());
        String anonymized = DebugReportAnonymizer.anonymize(exported, List.of());
        assertTrue(anonymized.contains("== Identité de publication =="));
        assertFalse(anonymized.contains("SecretPlayer"));
    }

    @Test
    void valuesAreFlattenedToOneLineAndTrailingBlankRowsAreDropped() {
        DebugReport report = new DebugReport(List.of(section(DebugReportIds.SUMMARY, "Summary",
                new DebugReport.Row.Value("Key", "first\nsecond", DebugReport.Tone.PLAIN),
                new DebugReport.Row.Blank())));

        List<String> lines = report.exportSections().getFirst().lines();
        assertEquals(1, lines.size());
        assertFalse(lines.getFirst().contains("\n"));
        assertTrue(lines.getFirst().contains("first second"));
    }

    @Test
    void clipboardSectionsNeverReachAnAnonymizedReport() {
        DebugReport report = new DebugReport(List.of(
                section(DebugReportIds.CODEC_PIPELINE, "Codec Pipeline",
                        new DebugReport.Row.Value("Input", "pipeline-sentinel", DebugReport.Tone.PLAIN)),
                section(DebugReportIds.CODEC_GROUP, "Codec Group 0",
                        new DebugReport.Row.Value("Zone", "group-sentinel", DebugReport.Tone.PLAIN))));

        String anonymized = DebugReportAnonymizer.anonymize(report.exportSections(), List.of());
        assertFalse(anonymized.contains("pipeline-sentinel"));
        assertFalse(anonymized.contains("group-sentinel"));
    }
}
