package com.knoden.pim.storage.file;

import java.nio.file.Path;
import java.util.List;

/**
 * Files on disk for the apps, one folder per owner and app: whoever owns the work in flight (the
 * bound profile, or the household while one is acting; see
 * {@link com.knoden.pim.storage.config.StorageOwner}) and the app named as {@code context}. A
 * Worker: no event bus - other modules reach it only through {@code StorageMessage}'s file
 * commands, answered by the storage Messenger.
 * <p>
 * Every method throws {@link FileRefused} with a reason for the user when the request can't be
 * carried out as asked (no profile, no storage folder set up, a path or app name that isn't
 * allowed, no such file, too large), and {@link java.io.UncheckedIOException} when the file
 * system itself fails.
 */
public interface FileStorage {

    /**
     * Writes {@code content} at {@code path}, replacing any file there; a reader never sees a
     * half-written file.
     *
     * @return the number of bytes written
     */
    long store(String context, String path, byte[] content);

    /** The bytes of the file at {@code path}. */
    byte[] read(String context, String path);

    /** Deletes the file at {@code path}; a file that isn't there is already deleted. */
    void delete(String context, String path);

    /**
     * Where the file at {@code path} is on this machine, for handing to the user's system to open
     * it (an app's {@code OpenFile}) or to a server's download. Never for writing: only this
     * storage writes its files.
     */
    Path locate(String context, String path);

    /**
     * The files under {@code folder} and its subfolders, as paths relative to the app's files,
     * sorted; empty when the folder doesn't exist.
     *
     * @param folder relative folder, or {@code ""} for all of the app's files
     */
    List<String> list(String context, String folder);
}
