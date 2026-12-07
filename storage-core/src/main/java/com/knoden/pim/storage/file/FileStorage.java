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
     * Streams {@code content} into {@code folder}, keeping it once per content: as
     * {@code <sha256>.<extension>}, beside a {@code .name} file holding the name it is shown under
     * ({@code shownName}, numbered "lease (2).pdf" if another file in the folder has it). The size
     * is checked as it arrives and the folder's total before the file is moved into place, so a
     * refused file leaves nothing behind. For uploads that may be large, from a server edge.
     *
     * @param extension      lower-case letters and digits, at most 8
     * @param maxFileBytes   the largest this file may be
     * @param maxFolderBytes the most the folder's kept files may add up to, this one included
     */
    KeptFile keep(String context, String folder, String extension, String shownName, java.io.InputStream content,
                  long maxFileBytes, long maxFolderBytes);

    /**
     * What each of {@code locations} is among the app's files kept with {@link #keep}: its path and
     * shown name. A location that isn't one of them (another owner's, another app's, outside the
     * storage folder, gone) is left out.
     */
    List<KeptFileInfo> describe(String context, List<String> locations);

    /**
     * The location of the kept file in {@code folder} shown under {@code shownName} - or stored
     * under it ({@code <sha256>.<ext>}) - if there is one.
     */
    java.util.Optional<String> findByShownName(String context, String folder, String shownName);

    /**
     * A kept file's path and shown name.
     *
     * @param shownName null for a file kept with no name
     */
    record KeptFileInfo(String location, String path, String shownName) {}

    /**
     * Deletes every file the household in scope kept, for every app - only while acting as a
     * household (a {@link com.knoden.pim.profile.TenantScope}, which storage enters only for a member),
     * so a person's own files can never be reached this way. For deleting a household when its last
     * member leaves. Links are deleted, never followed.
     *
     * @return the number of files deleted
     */
    int deleteHouseholdFiles();

    /**
     * Deletes every file the space in scope kept, for every app - only while acting as a space
     * (which storage's {@code SpaceTenantScope} enters only for one of its managers when deleting
     * it), so nobody's own files and no household's can be reached this way. Links are deleted,
     * never followed.
     *
     * @return the number of files deleted
     */
    int deleteSpaceFiles();

    /**
     * Deletes every file the bound profile kept, for every app - only for a bound profile and never
     * while acting as a household, so nobody else's files can be reached this way. For erasing a
     * person whose account is being deleted. Links are deleted, never followed.
     *
     * @return the number of files deleted
     */
    int deleteProfileFiles();

    /**
     * The files under {@code folder} and its subfolders, as paths relative to the app's files,
     * sorted; empty when the folder doesn't exist.
     *
     * @param folder relative folder, or {@code ""} for all of the app's files
     */
    List<String> list(String context, String folder);

    /**
     * Where the bound profile's files are on this machine (the folder may not exist yet), for
     * writing their file locations relative to it when moving their data; empty when this
     * installation keeps no files. Never while acting as a household.
     */
    java.util.Optional<java.nio.file.Path> profileFolder();

    /**
     * Copies every file the bound profile kept, for every app, into {@code target} as
     * {@code <app>/<path>}; for moving their data to another PIM. Links are skipped, never followed.
     * Never while acting as a household.
     *
     * @return the number of files copied (not counting the shown-name files beside kept files)
     */
    int exportProfileFiles(java.nio.file.Path target);

    /**
     * Copies files written by {@link #exportProfileFiles} into the bound profile's own files, which
     * must have none yet. Every app and path name gets the same checks as {@link #store}; a file
     * larger than {@code maxFileBytes}, a link, or a name that isn't allowed stops it with
     * {@link FileRefused}. Never while acting as a household.
     *
     * @return the number of files copied (not counting shown-name files)
     */
    int importProfileFiles(java.nio.file.Path source, long maxFileBytes);

    /** Whether the bound profile has kept any file. Never while acting as a household. */
    boolean hasProfileFiles();
}
