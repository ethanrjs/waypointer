package com.babbur.waypointer.debug;

import com.babbur.waypointer.codec.DecodeDebug;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A captured troubleshooting report: ordered sections with stable ids, each holding typed rows.
 *
 * <p>{@link DebugReportBuilder} produces it, the debug screen renders it, and {@link #exportSections()}
 * turns it into the plain text that is copied or attached to feedback.
 */
public record DebugReport(List<Section> sections) {

    private static final int MAX_VALUE_CHARS = 1_000;

    public DebugReport {
        sections = List.copyOf(sections);
    }

    /** How a value is shown. Chosen by the code that knows what the value means, never from its text. */
    public enum Tone { PLAIN, DIM, WARN, GOOD, BAD, ON, OFF, NUMBER, HEX, STRING }

    public sealed interface Row {
        record Value(String key, String value, Tone tone) implements Row {
            public Value {
                key = oneLine(key);
                value = oneLine(value);
                tone = Objects.requireNonNullElse(tone, Tone.PLAIN);
            }
        }

        record Bit(int bit, String label, boolean set) implements Row {}

        record Note(String text) implements Row {}

        record PoolEntry(int index, String text) implements Row {}

        record Waypoint(DecodeDebug.WaypointDebug waypoint) implements Row {}

        record Code(String key, String code) implements Row {}

        record Blank() implements Row {}
    }

    /**
     * @param id           stable id from {@link DebugReportIds}; never shown, never translated
     * @param title        heading shown on screen and in the exported text
     * @param sidebarLabel short label for the screen's section list
     * @param subtitle     context shown beside the heading on screen, or {@code null}
     */
    public record Section(String id, Component title, Component sidebarLabel, Component subtitle,
                          DebugReportExport.Category category, List<Row> rows) {
        public Section {
            Objects.requireNonNull(id);
            Objects.requireNonNull(title);
            sidebarLabel = Objects.requireNonNullElse(sidebarLabel, title);
            category = Objects.requireNonNullElse(category, DebugReportExport.Category.CORE);
            rows = List.copyOf(rows);
        }
    }

    public boolean isEmpty() {
        return sections.isEmpty();
    }

    public List<DebugReportExport.Section> exportSections() {
        List<DebugReportExport.Section> exported = new ArrayList<>(sections.size());
        for (Section section : sections) {
            List<String> lines = new ArrayList<>(section.rows().size());
            for (Row row : section.rows()) lines.add(plainText(row));
            while (!lines.isEmpty() && lines.getLast().isBlank()) lines.removeLast();
            exported.add(new DebugReportExport.Section(section.id(), section.title().getString(),
                    section.category(), lines));
        }
        return List.copyOf(exported);
    }

    static String plainText(Row row) {
        return switch (row) {
            case Row.Value value -> String.format(Locale.ROOT, "  %-16s %s", value.key() + ":", value.value());
            case Row.Bit bit -> String.format(Locale.ROOT, "    bit %d  %-17s = %s",
                    bit.bit(), oneLine(bit.label()), bit.set() ? "true" : "false");
            case Row.Note note -> "    " + oneLine(note.text());
            case Row.PoolEntry entry -> String.format(Locale.ROOT, "  [%d] %s",
                    entry.index(), entry.text().isEmpty() ? "\"\"" : "\"" + oneLine(entry.text()) + "\"");
            case Row.Waypoint waypoint -> waypointPlain(waypoint.waypoint());
            case Row.Code code -> String.format(Locale.ROOT, "  %-16s %s", oneLine(code.key()) + ":", code.code());
            case Row.Blank ignored -> "";
        };
    }

    private static String waypointPlain(DecodeDebug.WaypointDebug wp) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "  #%-2d (%6d,%4d,%6d)  flags=%s",
                wp.index(), wp.x(), wp.y(), wp.z(), byteWithBits(wp.wpFlagsByte())));
        if (wp.hasName()) sb.append("  name=\"").append(oneLine(wp.name())).append('"');
        if (wp.hasColor()) sb.append(String.format(Locale.ROOT, "  color=#%06X", wp.color() & 0xFFFFFF));
        if (wp.hasRadius()) sb.append("  r=").append(wp.customRadius());
        if (wp.extended()) sb.append("  ext=").append(String.format(Locale.ROOT, "0x%08X", wp.extendedFlags()));
        return sb.toString();
    }

    static String byteWithBits(int byteValue) {
        int b = byteValue & 0xFF;
        String bin = String.format(Locale.ROOT, "%8s", Integer.toBinaryString(b)).replace(' ', '0');
        return String.format(Locale.ROOT, "0x%02X  0b%s", b, bin);
    }

    /** Flattens control characters and caps the length, so one value is always one report line. */
    public static String oneLine(String value) {
        if (value == null) return "(none)";
        StringBuilder sanitized = new StringBuilder(Math.min(value.length(), MAX_VALUE_CHARS));
        for (int i = 0; i < value.length() && sanitized.length() < MAX_VALUE_CHARS; i++) {
            char c = value.charAt(i);
            sanitized.append(Character.isISOControl(c) ? ' ' : c);
        }
        if (value.length() > MAX_VALUE_CHARS) sanitized.append("...");
        return sanitized.toString().trim();
    }
}
