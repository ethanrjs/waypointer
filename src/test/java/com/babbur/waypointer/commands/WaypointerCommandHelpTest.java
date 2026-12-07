package com.babbur.waypointer.commands;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointerCommandHelpTest {

    @Test
    void shortTextStaysOnOneLine() {
        assertEquals(List.of("Remove a waypoint"), WaypointerCommandHelp.wrap("Remove a waypoint", 40));
    }

    @Test
    void wrapsAtSpacesWithinTheLimit() {
        assertEquals(List.of("aaa bbb", "ccc ddd", "e"), WaypointerCommandHelp.wrap("aaa bbb ccc ddd e", 7));
    }

    @Test
    void neverSplitsHyphenatedFlagNames() {
        List<String> lines = WaypointerCommandHelp.wrap(
                "Toggle a waypoint flag: tiny, filled, hide-after-parent, stand-to-skip, "
                        + "interact-to-skip, mine-to-skip, line-of-sight", 40);
        assertEquals(List.of(
                "Toggle a waypoint flag: tiny, filled,",
                "hide-after-parent, stand-to-skip,",
                "interact-to-skip, mine-to-skip,",
                "line-of-sight"), lines);
    }

    @Test
    void overlongWordGetsItsOwnLineUnbroken() {
        assertEquals(List.of("a", "abcdefghij", "b"), WaypointerCommandHelp.wrap("a abcdefghij b", 5));
    }

    @Test
    void keepsExistingLineBreaksAndCollapsesRepeatedSpaces() {
        assertEquals(List.of("one two", "", "three"), WaypointerCommandHelp.wrap("one  two\n\nthree", 40));
    }

    @Test
    void emptyTextIsOneEmptyLine() {
        assertEquals(List.of(""), WaypointerCommandHelp.wrap("", 40));
        assertEquals(List.of(""), WaypointerCommandHelp.wrap(null, 40));
    }

    @Test
    void everyEnglishHelpDescriptionWrapsWithoutLosingWords() throws IOException {
        JsonObject english = JsonParser.parseString(Files.readString(
                Path.of(System.getProperty("waypointer.projectDir", "."), "src/main/resources/assets/waypointer/lang/en_us.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        int checked = 0;
        for (Map.Entry<String, com.google.gson.JsonElement> entry : english.entrySet()) {
            if (!entry.getKey().startsWith("waypointer.command.help.")) continue;
            String text = entry.getValue().getAsString();
            if (text.contains("\n")) continue;
            List<String> lines = WaypointerCommandHelp.wrap(text, WaypointerCommandHelp.DESCRIPTION_WRAP_CHARS);
            assertEquals(text.trim().replaceAll(" +", " "), String.join(" ", lines), entry.getKey());
            for (String line : lines) {
                assertTrue(line.length() <= WaypointerCommandHelp.DESCRIPTION_WRAP_CHARS || !line.contains(" "),
                        entry.getKey() + ": " + line);
            }
            checked++;
        }
        assertTrue(checked > 50, "expected the help descriptions to be checked");
    }

    @Test
    void pageNumbersTooLargeForAnIntAreUnknownPages() {
        assertEquals(-1, WaypointerCommandHelp.resolvePage("99999999999"));
        assertEquals(0, WaypointerCommandHelp.resolvePage("1"));
    }
}
