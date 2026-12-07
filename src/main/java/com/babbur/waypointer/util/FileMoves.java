package com.babbur.waypointer.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Moving a finished temporary file over the file it replaces. */
public final class FileMoves {

    private static final int ATTEMPTS = 5;
    private static final long RETRY_MILLIS = 40L;

    private FileMoves() {}

    /**
     * Moves {@code source} over {@code target}, in one step where the file system can. On Windows
     * a scanner or indexer that has {@code target} open for a moment fails the move, so it is
     * tried a few times before the failure is reported.
     */
    public static void replace(Path source, Path target) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                moveOver(source, target);
                return;
            } catch (NoSuchFileException missing) {
                throw missing;
            } catch (FileSystemException busy) {
                last = busy;
                if (attempt == ATTEMPTS - 1) break;
                try {
                    Thread.sleep(RETRY_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw last;
    }

    private static void moveOver(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException notAtomic) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
