package com.knoden.pim.storage.file;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import com.knoden.pim.storage.config.StorageOwner;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The rules every {@link FileStorage} keeps, whatever it writes to: who owns the files, which app
 * and path names are allowed, and that nothing reaches outside the owner's app folder.
 * <p>
 * Layout under the storage folder: {@code <owner>/<context>/<path>}, the owner folder named by
 * {@link StorageOwner#folderName}. App and path names that Windows or macOS would treat specially are refused on every
 * platform, so the same files work everywhere. Links inside the storage folder are never followed.
 * <p>
 * Folders and files are created owner-only where the file system supports POSIX permissions.
 */
public abstract class BaseFileStorage implements FileStorage {

    /** The prefix of a file being written; such files are never listed, and no path may use it. */
    static final String TEMP_PREFIX = ".pim-tmp-";

    private static final Pattern CONTEXT = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Pattern WINDOWS_DEVICE = Pattern.compile("(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?");
    private static final String FORBIDDEN_CHARS = "\\:*?\"<>|";
    private static final int MAX_SEGMENT = 255;
    /** A file {@link #keep} keeps: its SHA-256, then its extension. */
    private static final Pattern KEPT_NAME = Pattern.compile("[0-9a-f]{64}\\.[a-z0-9]{1,8}");
    private static final Pattern EXTENSION = Pattern.compile("[a-z0-9]{1,8}");
    /** Beside a kept file: the name it is shown under. */
    static final String NAME_SUFFIX = ".name";
    private static final int SHOWN_NAME_MAX = 200;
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
    /** Serializes a kept file's space check with its move into place and its name, so two can't both fit the last space or take one name. */
    private final Object keepLock = new Object();

    /** Run before every write: refuses one into a closed space ({@code ClosedSpaceWriteGuard}). */
    private final Runnable writeCheck;

    /** As the full constructor, with no check before writes. */
    protected BaseFileStorage(Optional<Path> root, long maxBytes, CurrentProfile currentProfile) {
        this(root, maxBytes, currentProfile, () -> { });
    }

    /**
     * @param root           the storage folder, absolute; empty when the installation has none, in
     *                       which case every request is refused
     * @param maxBytes       the largest file stored or read
     * @param currentProfile who owns the work in flight
     * @param writeCheck     run before every write; throws to refuse it
     */
    protected BaseFileStorage(Optional<Path> root, long maxBytes, CurrentProfile currentProfile, Runnable writeCheck) {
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
        this.writeCheck = writeCheck;
    }

    @Override
    public long store(String context, String path, byte[] content) {
        writeCheck.run();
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
        writeCheck.run();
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
    public Path locate(String context, String path) {
        Path target = resolveFile(context, path);
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileRefused(IS_FOLDER);
        }
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileRefused(NO_SUCH_FILE);
        }
        return target.toAbsolutePath();
    }

    @Override
    public KeptFile keep(String context, String folder, String extension, String shownName, InputStream content,
                         long maxFileBytes, long maxFolderBytes) {
        writeCheck.run();
        if (extension == null || !EXTENSION.matcher(extension).matches()) {
            throw new FileRefused("That file type can't be kept.");
        }
        Path dir = resolveBelow(appFolder(context), segments(folder));
        try {
            createFolders(dir);
            Path temp = Files.createTempFile(dir, TEMP_PREFIX, ".part", ownerOnlyFile());
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long size = copyBounded(content, temp, digest, Math.min(maxFileBytes, maxBytes));
                if (size == 0) {
                    throw new FileRefused("That file is empty.");
                }
                String sha256 = HexFormat.of().formatHex(digest.digest());
                Path target = dir.resolve(sha256 + "." + extension);
                String name;
                synchronized (keepLock) {
                    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                        if (keptBytes(dir) + size > maxFolderBytes) {
                            throw new FileRefused("Your space for these files is full - remove some first.");
                        }
                        moveIntoPlace(temp, target);
                        keepShownName(dir, target, shownName);
                    }
                    name = readShownName(target).orElse(null);
                }
                return new KeptFile(folder + "/" + target.getFileName(), sha256, size, target.toAbsolutePath().toString(), name);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not keep a file in " + context + "/" + folder, e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    @Override
    public List<KeptFileInfo> describe(String context, List<String> locations) {
        Path appFolder = appFolder(context);
        Path realApp;
        try {
            if (!Files.isDirectory(appFolder, LinkOption.NOFOLLOW_LINKS)) {
                return List.of();
            }
            realApp = appFolder.toRealPath();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + context, e);
        }
        List<KeptFileInfo> found = new ArrayList<>();
        for (String location : locations) {
            keptFileAt(appFolder, realApp, location).ifPresent(file -> found.add(new KeptFileInfo(location,
                    relativeName(appFolder, file), readShownName(file).orElse(null))));
        }
        return found;
    }

    @Override
    public Optional<String> findByShownName(String context, String folder, String shownName) {
        if (shownName == null || shownName.isBlank()) {
            return Optional.empty();
        }
        Path dir = resolveBelow(appFolder(context), segments(folder));
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        return keptFiles(dir).stream()
                .filter(file -> file.getFileName().toString().equals(shownName)
                        || readShownName(file).filter(shownName::equals).isPresent())
                .map(file -> file.toAbsolutePath().toString())
                .findFirst();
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
                    .filter(p -> !isShownNameFile(p))
                    .map(p -> relativeName(appFolder, p))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list " + context + "/" + folder, e);
        }
    }

    // ── Kept files ───────────────────────────────────────────────────────────

    /** {@code location} as one of the app's kept files, its real path; empty for anything else. */
    private static Optional<Path> keptFileAt(Path appFolder, Path realApp, String location) {
        try {
            if (location == null) {
                return Optional.empty();
            }
            Path asked = Path.of(location);
            if (!asked.isAbsolute() || !Files.isRegularFile(asked, LinkOption.NOFOLLOW_LINKS)
                    || !KEPT_NAME.matcher(asked.getFileName().toString()).matches()) {
                return Optional.empty();
            }
            // Real paths on both sides, so neither a link nor ".." leads out of the app's files.
            Path real = asked.toRealPath();
            return real.startsWith(realApp) ? Optional.of(appFolder.resolve(realApp.relativize(real))) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static List<Path> keptFiles(Path dir) {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS))
                    .filter(f -> KEPT_NAME.matcher(f.getFileName().toString()).matches())
                    .sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list kept files", e);
        }
    }

    private static long keptBytes(Path dir) throws IOException {
        long total = 0;
        for (Path file : keptFiles(dir)) {
            total += Files.size(file);
        }
        return total;
    }

    /** Copies {@code in} to {@code target}, hashing it, refusing as soon as it passes {@code limit}. */
    private static long copyBounded(InputStream in, Path target, MessageDigest digest, long limit) throws IOException {
        long size = 0;
        byte[] buffer = new byte[8192];
        try (OutputStream out = Files.newOutputStream(target, LinkOption.NOFOLLOW_LINKS)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                size += read;
                if (size > limit) {
                    long mb = limit / (1024 * 1024);
                    throw new FileRefused("That file is larger than the " + (mb > 0 ? mb + " MB" : limit + " bytes")
                            + " it may be.");
                }
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
            }
        }
        return size;
    }

    /**
     * Keeps {@code wanted} as {@code file}'s shown name, numbered if another kept file in the folder
     * has it. Called with the keep lock held, so two files can't take one name. A name that can't
     * be kept only means the file has none.
     */
    private static void keepShownName(Path dir, Path file, String wanted) throws IOException {
        String name = cleanName(wanted);
        if (name == null) {
            return;
        }
        Set<String> taken = new HashSet<>();
        for (Path other : keptFiles(dir)) {
            readShownName(other).ifPresent(taken::add);
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        String shown = name;
        for (int n = 2; taken.contains(shown); n++) {
            shown = stem + " (" + n + ")" + extension;
        }
        Path nameFile = nameFileOf(file);
        Files.deleteIfExists(nameFile);
        Files.writeString(Files.createFile(nameFile, ownerOnlyFile()), shown, StandardCharsets.UTF_8);
    }

    /** A kept file's {@code .name} companion, which is part of that file, not a file of its own. */
    private static boolean isShownNameFile(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(NAME_SUFFIX)
                && KEPT_NAME.matcher(name.substring(0, name.length() - NAME_SUFFIX.length())).matches();
    }

    private static Optional<String> readShownName(Path file) {
        Path nameFile = nameFileOf(file);
        try {
            return Files.isRegularFile(nameFile, LinkOption.NOFOLLOW_LINKS)
                    ? Optional.ofNullable(cleanName(Files.readString(nameFile, StandardCharsets.UTF_8)))
                    : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static Path nameFileOf(Path file) {
        return file.resolveSibling(file.getFileName() + NAME_SUFFIX);
    }

    /** A name to show: no control characters or separators, trimmed, at most 200 characters; null if nothing is left. */
    private static String cleanName(String name) {
        if (name == null) {
            return null;
        }
        String clean = name.replaceAll("[\\p{Cntrl}/\\\\]", "").strip();
        if (clean.length() > SHOWN_NAME_MAX) {
            clean = clean.substring(0, SHOWN_NAME_MAX).strip();
        }
        return clean.isEmpty() || clean.equals(".") || clean.equals("..") ? null : clean;
    }

    // ── Owner, app and path rules ────────────────────────────────────────────

    private Path resolveFile(String context, String path) {
        if (path == null || path.isEmpty()) {
            throw new FileRefused(BAD_NAME);
        }
        return resolveBelow(appFolder(context), segments(path));
    }

    @Override
    public int deleteHouseholdFiles() {
        String owner = TenantScope.active().filter(TenantScope::isHouseholdTenantId)
                .orElseThrow(() -> new FileRefused("Only a household's own files can be cleared out."));
        return deleteOwnerFolder(owner);
    }

    @Override
    public int deleteSpaceFiles() {
        String owner = TenantScope.active().filter(TenantScope::isSpaceTenantId)
                .orElseThrow(() -> new FileRefused("Only a space's own files can be cleared out."));
        return deleteOwnerFolder(owner);
    }

    @Override
    public int deleteProfileFiles() {
        if (TenantScope.active().isPresent()) {
            throw new FileRefused("A person's own files can't be cleared out while acting as a household or space.");
        }
        String owner = StorageOwner.current(currentProfile).orElseThrow(() -> new FileRefused(NOBODY));
        return deleteOwnerFolder(owner);
    }

    @Override
    public Optional<Path> profileFolder() {
        if (TenantScope.active().isPresent()) {
            throw new FileRefused("A person's own files can't be reached while acting as a household or space.");
        }
        if (root.isEmpty()) {
            return Optional.empty();
        }
        String owner = StorageOwner.current(currentProfile).orElseThrow(() -> new FileRefused(NOBODY));
        return Optional.of(root.get().resolve(StorageOwner.folderName(owner)));
    }

    @Override
    public boolean hasProfileFiles() {
        Optional<Path> folder = profileFolder();
        if (folder.isEmpty() || !Files.exists(folder.get(), LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try (var existing = Files.walk(folder.get())) {
            return existing.anyMatch(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public int exportProfileFiles(Path target) {
        Optional<Path> folder = profileFolder();
        if (folder.isEmpty() || !Files.isDirectory(folder.get(), LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        Path from = folder.get();
        int[] copied = {0};
        try {
            Files.walkFileTree(from, new java.nio.file.SimpleFileVisitor<>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attributes)
                        throws IOException {
                    if (attributes.isRegularFile() && !file.getFileName().toString().startsWith(TEMP_PREFIX)) {
                        Path copy = target.resolve(from.relativize(file).toString());
                        Files.createDirectories(copy.getParent());
                        Files.copy(file, copy, LinkOption.NOFOLLOW_LINKS);
                        if (!file.getFileName().toString().endsWith(NAME_SUFFIX)) {
                            copied[0]++;
                        }
                    }
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return copied[0];
    }

    @Override
    public int importProfileFiles(Path source, long maxFileBytes) {
        Optional<Path> folder = profileFolder();
        if (folder.isEmpty()) {
            throw new FileRefused(NOT_SET_UP);
        }
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        if (hasProfileFiles()) {
            throw new FileRefused("This account already has files. Data can only be moved into an empty account.");
        }
        int[] copied = {0};
        try {
            Files.walkFileTree(source, new java.nio.file.SimpleFileVisitor<>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attributes)
                        throws IOException {
                    if (!attributes.isRegularFile()) {
                        throw new FileRefused(BAD_NAME);
                    }
                    List<String> parts = new ArrayList<>();
                    source.relativize(file).forEach(part -> parts.add(part.toString()));
                    if (parts.size() < 2) {
                        throw new FileRefused(BAD_NAME);
                    }
                    if (attributes.size() > maxFileBytes) {
                        throw new FileRefused("A file is too large to move in (the limit is " + maxFileBytes + " bytes).");
                    }
                    Path target = resolveFile(parts.getFirst(), String.join("/", parts.subList(1, parts.size())));
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                        throw new FileRefused(BAD_NAME);
                    }
                    Path parent = target.getParent();
                    createFolders(parent);
                    Path temp = Files.createTempFile(parent, TEMP_PREFIX, ".part", ownerOnlyFile());
                    try {
                        Files.copy(file, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS);
                        moveIntoPlace(temp, target);
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                    if (!target.getFileName().toString().endsWith(NAME_SUFFIX)) {
                        copied[0]++;
                    }
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return copied[0];
    }

    /** Deletes {@code owner}'s whole folder; links are deleted, never followed. */
    private int deleteOwnerFolder(String owner) {
        if (root.isEmpty()) {
            return 0; // an installation that keeps no files kept none for anybody either
        }
        Path storage = root.get();
        Path folder = storage.resolve(StorageOwner.folderName(owner));
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        int[] deleted = {0};
        try {
            if (Files.isSymbolicLink(folder)) {
                Files.delete(folder);
                return 0;
            }
            Files.walkFileTree(folder, new java.nio.file.SimpleFileVisitor<>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attributes)
                        throws IOException {
                    Files.delete(file);
                    if (attributes.isRegularFile() && !file.getFileName().toString().endsWith(NAME_SUFFIX)) {
                        deleted[0]++;
                    }
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                    if (failure != null) {
                        throw failure;
                    }
                    Files.delete(dir);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return deleted[0];
    }

    private Path appFolder(String context) {
        Path storage = root.orElseThrow(() -> new FileRefused(NOT_SET_UP));
        if (context == null || !CONTEXT.matcher(context).matches()) {
            throw new FileRefused(BAD_APP);
        }
        String owner = StorageOwner.current(currentProfile).orElseThrow(() -> new FileRefused(NOBODY));
        return storage.resolve(StorageOwner.folderName(owner)).resolve(context);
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
}
