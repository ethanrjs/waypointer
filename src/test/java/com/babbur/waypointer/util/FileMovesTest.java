package com.babbur.waypointer.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileMovesTest {

    @Test
    void replaceMovesTheNewFileOverTheOldOne(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("data.json");
        Path temporary = dir.resolve("data.json.tmp");
        Files.writeString(target, "old");
        Files.writeString(temporary, "new");

        FileMoves.replace(temporary, target);

        assertEquals("new", Files.readString(target));
        assertFalse(Files.exists(temporary));
    }

    @Test
    void aMissingSourceFailsAtOnceAndLeavesTheTargetAlone(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("data.json");
        Files.writeString(target, "old");

        assertThrows(NoSuchFileException.class,
                () -> FileMoves.replace(dir.resolve("missing.tmp"), target));
        assertEquals("old", Files.readString(target));
    }
}
