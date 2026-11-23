package com.knoden.pim.storage.file;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.config.StorageOwner;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The rules every {@link FileStorage} keeps, whatever it writes to: who owns the files, which app
 * and path names are allowed, and that nothing reaches outside the owner's app folder.
 * <p>
 * Layout under the storage folder: {@code <owner>/<context>/<path>}. The owner folder is
 * {@code profile-<id>} for a profile id of lower case letters, digits, {@code -} and {@code _};
 * {@code profile~<sha-256 of the id>} for any other profile id (so ids differing only in case, or
 * holding characters a file system refuses, never share a folder); {@code household-<uuid>} for a
 * household. App and path names that Windows or macOS would treat specially are refused on every
 * platform, so the same files work everywhere. Links inside the storage folder are never followed.
 * <p>
 * Folders and files are created owner-only where the file system supports POSIX permissions.
 */
public abstract class BaseFileStorage implements FileStorage {

    /** The prefix of a file being written; such files are never listed, and no path may use it. */
    static final String TEMP_PREFIX = ".pim-tmp-";

    private static final Pattern CONTEXT = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Pattern SAFE_PROFILE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Pattern WINDOWS_DEVICE = Pattern.compile("(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?");
    private static final String FORBIDDEN_CHARS = "\\:*?\"<>|";
    private static final int MAX_SEGMENT = 255;
    private static final int MAX_PATH = 1024;

    private static final String NOT_SET_UP = "File storage isn't set up on this installation.";
    private static final String NOBODY = "Nobody is signed in, so there is nowhere to keep files.";
    private static final String BAD_APP = "That app can't keep files.";
    private static final String BAD_NAME = "That file name isn't allowed.";
    private static final String NO_SUCH_FILE = "There's no such file.";
    private static final String IS_FOLDER = "That's a folder, not a file.";

    private final Optional<Path> root;
    private final long maxBytes;
    private final CurrentProfile currentProfile;

    /**
     * @param root           the storage folder, absolute; empty when the installation has none, in
     *                       which case every request is refused
     * @param maxBytes       the largest file stored or read
     * @param currentProfile who owns the work in flight
     */
    protected BaseFileStorage(Optional<Path> root, long maxBytes, CurrentProfile currentProfile) {
        root.ifPresent(r -> {
            if (!r.isAbsolute()) {
                throw new IllegalArgumentException("pim.storage.files.dir must be an absolute path");
            }
        });
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("pim.storage.files.max-bytes must be positive");
        }
        this.root = root.map(Path::normalize);
        this.maxBytes = maxBytes;
        this.currentProfile = currentProfile;
    }

    @Override
    public long store(String context, String path, byte[] content) {
        if (content == null) {
            throw new FileRefused("There's nothing to keep.");
        }
        if (content.length > maxBytes) {
            throw new FileRefused("That file is too large to keep (the limit is " + limitText() + ").");
        }
        Path target = resolveFile(context, path);
        try {
            if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileRefused("There's a folder with that name already.");
            }
            Path parent = target.getParent();
            createFolders(parent);
            Path temp = Files.createTempFile(parent, TEMP_PREFIX, ".part", ownerOnlyFile());
            try {
                Files.write(temp, content);
                moveIntoPlace(temp, target);
            } finally {
                Files.deleteIfExists(temp);
            }
            return content.length;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store " + context + "/" + path, e);
        }
    }

    @Override
    public byte[] read(String context, String path) {
        Path target = resolveFile(context, path);
        try {
            if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileRefused(IS_FOLDER);
            }
            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileRefused(NO_SUCH_FILE);
            }
            if (Files.size(target) > maxBytes) {
                throw new FileRefused("That file is too large to open (the limit is " + limitText() + ").");
            }
            try (InputStream in = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
                return in.readAllBytes();
            }
        } catch (NoSuchFileException e) {
            throw new FileRefused(NO_SUCH_FILE);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + context + "/" + path, e);
        }
    }

    @Override
    public void delete(String context, String path) {
        Path target = resolveFile(context, path);
        try {
            if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileRefused(IS_FOLDER);
            }
            Files.deleteIfExists(target);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete " + context + "/" + path, e);
        }
    }

    @Override
    public List<String> list(String context, String folder) {
        Path appFolder = appFolder(context);
        List<String> segments = folder == null || folder.isEmpty() ? List.of() : segments(folder);
        Path dir = resolveBelow(appFolder, segments);
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileRefused("That's a file, not a folder.");
        }
        // Files.walk never follows links, so a link inside the folder is neither listed nor entered.
        try (Stream<Path> paths = Files.walk(dir)) {
            return paths
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> !p.getFileName().toString().startsWith(TEMP_PREFIX))
                    .map(p -> relativeName(appFolder, p))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list " + context + "/" + folder, e);
        }
    }

    // ── Owner, app and path rules ────────────────────────────────────────────

    private Path resolveFile(String context, String path) {
        if (path == null || path.isEmpty()) {
            throw new FileRefused(BAD_NAME);
        }
        return resolveBelow(appFolder(context), segments(path));
    }

    private Path appFolder(String context) {
        Path storage = root.orElseThrow(() -> new FileRefused(NOT_SET_UP));
        if (context == null || !CONTEXT.matcher(context).matches()) {
            throw new FileRefused(BAD_APP);
        }
        String owner = StorageOwner.current(currentProfile).orElseThrow(() -> new FileRefused(NOBODY));
        return storage.resolve(ownerFolderName(owner)).resolve(context);
    }

    /** The folder name for an owner's files; see the class comment for the three forms. */
    static String ownerFolderName(String owner) {
        if (TenantScope.isHouseholdTenantId(owner)) {
            String householdId = owner.substring(TenantScope.HOUSEHOLD_TENANT_PREFIX.length());
            if (!householdId.matches("[0-9a-f-]{36}")) {
                throw new IllegalStateException("Household tenant id is not a UUID");
            }
            return "household-" + householdId;
        }
        if (SAFE_PROFILE_ID.matcher(owner).matches()) {
            return "profile-" + owner;
        }
        return "profile~" + sha256Hex(owner);
    }

    /** {@code path}'s folder and file names, each one checked. */
    static List<String> segments(String path) {
        if (path.length() > MAX_PATH || path.startsWith("/") || path.endsWith("/")) {
            throw new FileRefused(BAD_NAME);
        }
        List<String> segments = new ArrayList<>();
        for (String segment : path.split("/", -1)) {
            if (!allowedName(segment)) {
                throw new FileRefused(BAD_NAME);
            }
            segments.add(segment);
        }
        return segments;
    }

    private static boolean allowedName(String name) {
        if (name.isEmpty() || name.length() > MAX_SEGMENT || name.equals(".") || name.equals("..")) {
            return false;
        }
        if (name.startsWith(TEMP_PREFIX) || name.endsWith(".") || name.endsWith(" ")) {
            return false;
        }
        if (WINDOWS_DEVICE.matcher(name.toLowerCase(Locale.ROOT)).matches()) {
            return false;
        }
        return name.chars().noneMatch(c -> c < 0x20 || c == 0x7f || FORBIDDEN_CHARS.indexOf(c) >= 0);
    }

    /**
     * {@code appFolder} plus {@code segments}, refused when the result would leave the app folder
     * or pass through a link anywhere below the storage folder. (The storage folder itself may be a
     * link an operator set up.) The final open also refuses to follow a link.
     */
    private Path resolveBelow(Path appFolder, List<String> segments) {
        Path target = appFolder;
        for (String segment : segments) {
            target = target.resolve(segment);
        }
        target = target.normalize();
        Path storage = root.orElseThrow(() -> new FileRefused(NOT_SET_UP));
        if (!target.startsWith(appFolder)) {
            throw new FileRefused(BAD_NAME);
        }
        Path step = storage;
        for (Path part : storage.relativize(target)) {
            step = step.resolve(part);
            if (Files.isSymbolicLink(step)) {
                throw new FileRefused(BAD_NAME);
            }
        }
        return target;
    }

    private void createFolders(Path dir) throws IOException {
        Path storage = root.orElseThrow(() -> new FileRefused(NOT_SET_UP));
        if (!Files.isDirectory(storage)) {
            Files.createDirectories(storage, ownerOnlyFolder());
        }
        Path step = storage;
        for (Path part : storage.relativize(dir)) {
            step = step.resolve(part);
            if (!Files.exists(step, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectory(step, ownerOnlyFolder());
            } else if (!Files.isDirectory(step, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileRefused("There's a file where that folder would go.");
            }
        }
    }

    private static void moveIntoPlace(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String relativeName(Path appFolder, Path file) {
        List<String> names = new ArrayList<>();
        appFolder.relativize(file).forEach(name -> names.add(name.toString()));
        return String.join("/", names);
    }

    private String limitText() {
        long mb = maxBytes / (1024 * 1024);
        return mb > 0 ? mb + " MB" : maxBytes + " bytes";
    }

    private static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    private static FileAttribute<?>[] ownerOnlyFolder() {
        return posix()
                ? new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))}
                : new FileAttribute<?>[0];
    }

    private static FileAttribute<?>[] ownerOnlyFile() {
        return posix()
                ? new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
                : new FileAttribute<?>[0];
    }

    private static String sha256Hex(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
