package com.babbur.waypointer.catalog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

final class CatalogAtomicFile {
    /** Windows refuses to replace a file while a reader or a virus scanner has it open. */
    private static final int REPLACE_ATTEMPTS = 6;
    private static final long REPLACE_RETRY_MILLIS = 25;

    private CatalogAtomicFile() {
    }

    static boolean create(
            Path target, byte[] bytes, String temporaryPrefix,
            Permissions permissions) throws IOException {
        return write(target, bytes, temporaryPrefix, false, permissions);
    }

    static void replace(
            Path target, byte[] bytes, String temporaryPrefix) throws IOException {
        write(target, bytes, temporaryPrefix, true, ignored -> { });
    }

    static void replace(
            Path target, byte[] bytes, String temporaryPrefix,
            Permissions permissions) throws IOException {
        write(target, bytes, temporaryPrefix, true, permissions);
    }

    private static boolean write(
            Path target, byte[] bytes, String temporaryPrefix,
            boolean replace, Permissions permissions) throws IOException {
        Path parent = target.getParent();
        if (parent == null) throw new IOException("Atomic file path has no parent");
        Path temporary = Files.createTempFile(parent, temporaryPrefix, ".tmp");
        try {
            permissions.apply(temporary);
            try (FileChannel channel = FileChannel.open(temporary,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                writeFully(channel, ByteBuffer.wrap(bytes));
                channel.force(true);
            }
            boolean moved = move(temporary, target, replace);
            if (moved) temporary = null;
            permissions.apply(target);
            return moved;
        } finally {
            if (temporary != null) Files.deleteIfExists(temporary);
        }
    }

    private static boolean move(
            Path temporary, Path target, boolean replace) throws IOException {
        if (!replace) return createOnly(temporary, target);
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
                return true;
            } catch (AccessDeniedException busy) {
                if (attempt == REPLACE_ATTEMPTS) throw busy;
                try {
                    Thread.sleep(REPLACE_RETRY_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw busy;
                }
            }
        }
    }

    /**
     * Gives {@code target} the temporary file's content only if nothing is there yet. A hard link
     * fails on an existing name everywhere; an atomic move without {@code REPLACE_EXISTING} is a
     * plain rename on POSIX systems and would overwrite it.
     */
    private static boolean createOnly(Path temporary, Path target) throws IOException {
        try {
            Files.createLink(target, temporary);
            try {
                Files.delete(temporary);
            } catch (IOException leftover) {
                // The target is complete; only a second name for the same protected file stays.
            }
            return true;
        } catch (FileAlreadyExistsException race) {
            return false;
        } catch (UnsupportedOperationException | IOException noHardLinks) {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return false;
        }
        try {
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target);
            }
            return true;
        } catch (FileAlreadyExistsException race) {
            return false;
        }
    }

    static void writeFully(WritableByteChannel channel, ByteBuffer data)
            throws IOException {
        while (data.hasRemaining()) channel.write(data);
    }

    @FunctionalInterface
    interface Permissions {
        void apply(Path path) throws IOException;
    }
}
