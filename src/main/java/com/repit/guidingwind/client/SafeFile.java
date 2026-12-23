package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** The player's own files (winds, favourites): never half written, never written over when they could not be read. */
public final class SafeFile {
    /** Written aside first, then put in place: a crash or a full disk leaves the old file whole. */
    public static boolean write(Path file, String text) {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, text);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            GuidingWind.LOGGER.warn("{} not saved", file, e);
            return false;
        }
    }

    /** The file has something unreadable: a copy is kept before the next save replaces it. */
    public static void keep(Path file, Throwable why) {
        Path copy = file.resolveSibling(file.getFileName() + ".bak");
        try {
            Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
        GuidingWind.LOGGER.warn(
                "{} is partly unreadable, what could be read is used; a copy is kept as {}",
                file,
                copy.getFileName(),
                why);
    }

    private SafeFile() {}
}
