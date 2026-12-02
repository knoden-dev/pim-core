package com.knoden.pim.security.backup;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The file a person's data travels in between PIMs ({@code .pim-export}): a folder, zipped, and
 * encrypted as a whole with a passphrase the person chooses. Shared by every edition, so an export
 * from one opens in any other.
 * <p>
 * The file: a header ({@code PIMEX}, format 1, the 16-byte salt and the PBKDF2 iteration count the
 * key is derived with, see {@link RecoveryKey#fromPassphrase}), then the zip in {@link BackupCipher}'s
 * format, so every 1 MiB chunk is authenticated and a file changed, reordered or cut short fails to
 * open. There is no way back in without the passphrase: whoever lost it makes a new export.
 * <p>
 * Opening ({@link #read}) treats the file as hostile even after it decrypts, since anyone who knows
 * the passphrase can make one: entry names must be plain relative paths, sizes are counted as the
 * bytes arrive (never trusted from the zip's headers), and the whole is bounded by {@link Limits}.
 * On any failure the folder is left empty.
 */
public final class PortableArchive {

    private static final byte[] MAGIC = {'P', 'I', 'M', 'E', 'X', 1};
    private static final int SALT_BYTES = 16;
    /** OWASP's figure for PBKDF2-HMAC-SHA256. */
    static final int ITERATIONS = 600_000;
    /** A file claiming more than this is refused before any work: it would only make opening slow. */
    private static final int MAX_ITERATIONS = 10_000_000;
    private static final int HEADER_BYTES = MAGIC.length + SALT_BYTES + Integer.BYTES;
    private static final int MAX_NAME = 1024;
    /** The shortest passphrase accepted when exporting. */
    public static final int MIN_PASSPHRASE = 8;

    private PortableArchive() {
    }

    /**
     * How much one file may unpack to.
     *
     * @param maxTotalBytes all entries together
     * @param maxEntryBytes any one entry
     * @param maxEntries    how many entries
     */
    public record Limits(long maxTotalBytes, long maxEntryBytes, int maxEntries) {
        public Limits {
            if (maxTotalBytes <= 0 || maxEntryBytes <= 0 || maxEntries <= 0) {
                throw new IllegalArgumentException("Limits must be positive");
            }
        }
    }

    /** The file can't be opened: the passphrase is another one, it isn't an export, it was changed or
     * cut short, or it breaks the limits. The message is for the person. */
    public static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;

        public Refused(String message) {
            super(message);
        }
    }

    /**
     * Writes every regular file under {@code folder} into {@code out} as one encrypted file. A link
     * anywhere in the folder is refused rather than followed. Closes nothing: the caller owns
     * {@code out}.
     */
    public static void write(Path folder, OutputStream out, char[] passphrase) throws IOException {
        if (passphrase == null || passphrase.length < MIN_PASSPHRASE) {
            throw new IllegalArgumentException("A passphrase needs at least " + MIN_PASSPHRASE + " characters");
        }
        List<Path> files = filesIn(folder);
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        out.write(ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).put(salt).putInt(ITERATIONS).array());
        RecoveryKey key = RecoveryKey.fromPassphrase(passphrase, salt, ITERATIONS);
        OutputStream encrypting = BackupCipher.encrypting(new NonClosing(out), key);
        try (ZipOutputStream zip = new ZipOutputStream(encrypting)) {
            for (Path file : files) {
                zip.putNextEntry(new ZipEntry(nameOf(folder, file)));
                Files.copy(file, zip);
                zip.closeEntry();
            }
        }
    }

    /**
     * Opens {@code in} into {@code emptyFolder}, which must exist and be empty. Reads {@code in} to
     * its end, since only the last chunk proves nothing was cut off.
     *
     * @throws Refused when the file can't be opened (the folder is then empty again)
     */
    public static void read(InputStream in, char[] passphrase, Path emptyFolder, Limits limits) throws IOException {
        if (!Files.isDirectory(emptyFolder, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Not a folder: " + emptyFolder);
        }
        try (Stream<Path> existing = Files.list(emptyFolder)) {
            if (existing.findAny().isPresent()) {
                throw new IllegalArgumentException("The folder to open into must be empty");
            }
        }
        try {
            unpack(in, passphrase, emptyFolder.toRealPath(), limits);
        } catch (Refused | RuntimeException e) {
            clear(emptyFolder);
            throw e;
        } catch (BackupCipher.Unreadable | ZipException | EOFException e) {
            clear(emptyFolder);
            throw new Refused("This file is damaged or incomplete.");
        } catch (IOException e) {
            clear(emptyFolder);
            throw e;
        }
    }

    private static void unpack(InputStream raw, char[] passphrase, Path folder, Limits limits) throws IOException {
        byte[] header = new byte[HEADER_BYTES];
        try {
            new DataInputStream(raw).readFully(header);
        } catch (EOFException e) {
            throw new Refused("This isn't a PIM export.");
        }
        if (!Arrays.equals(header, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
            throw new Refused("This isn't a PIM export, or it's from a newer PIM.");
        }
        ByteBuffer fields = ByteBuffer.wrap(header, MAGIC.length, SALT_BYTES + Integer.BYTES);
        byte[] salt = new byte[SALT_BYTES];
        fields.get(salt);
        int iterations = fields.getInt();
        if (iterations < ITERATIONS || iterations > MAX_ITERATIONS) {
            throw new Refused("This isn't a PIM export, or it's from a newer PIM.");
        }
        RecoveryKey key = RecoveryKey.fromPassphrase(passphrase == null ? new char[0] : passphrase, salt, iterations);
        BufferedInputStream in = new BufferedInputStream(raw);
        in.mark(BackupCipher.HEADER_BYTES);
        byte[] keyId = BackupCipher.keyId(in);
        in.reset();
        if (!MessageDigest.isEqual(keyId, key.id())) {
            throw new Refused("That passphrase doesn't open this file.");
        }
        InputStream plain = BackupCipher.decrypting(in, key);
        ZipInputStream zip = new ZipInputStream(plain);
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            if (entry.isDirectory()) {
                continue;
            }
            if (++entries > limits.maxEntries()) {
                throw new Refused("This file holds more than this PIM accepts.");
            }
            Path target = targetOf(folder, entry.getName());
            long size = 0;
            try {
                Files.createDirectories(target.getParent());
            } catch (FileAlreadyExistsException e) {
                throw new Refused("This file is damaged or incomplete.");
            }
            try (OutputStream out = Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                for (int n; (n = zip.read(buffer)) > 0; ) {
                    size += n;
                    total += n;
                    if (size > limits.maxEntryBytes() || total > limits.maxTotalBytes()) {
                        throw new Refused("This file holds more than this PIM accepts.");
                    }
                    out.write(buffer, 0, n);
                }
            } catch (FileAlreadyExistsException e) {
                throw new Refused("This file is damaged or incomplete.");
            }
        }
        // The zip ends before its central directory; what follows must still decrypt to the last chunk.
        long trailing = 0;
        for (int n; (n = plain.read(buffer)) > 0; ) {
            trailing += n;
            if (trailing > limits.maxTotalBytes()) {
                throw new Refused("This file holds more than this PIM accepts.");
            }
        }
        if (in.read() != -1) {
            throw new Refused("This file is damaged or incomplete.");
        }
    }

    /** {@code name} below {@code folder}, if it is a plain relative path of allowed names. */
    static Path targetOf(Path folder, String name) throws Refused {
        if (name == null || name.isEmpty() || name.length() > MAX_NAME || name.startsWith("/") || name.endsWith("/")) {
            throw new Refused("This file is damaged or incomplete.");
        }
        Path target = folder;
        for (String segment : name.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")
                    || segment.chars().anyMatch(c -> c < 0x20 || c == 0x7f || c == '\\' || c == ':')) {
                throw new Refused("This file is damaged or incomplete.");
            }
            target = target.resolve(segment);
        }
        if (!target.normalize().startsWith(folder) || target.equals(folder)) {
            throw new Refused("This file is damaged or incomplete.");
        }
        return target;
    }

    private static List<Path> filesIn(Path folder) throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(folder)) {
            for (Path path : (Iterable<Path>) walk.sorted(Comparator.comparing(Path::toString))::iterator) {
                if (Files.isSymbolicLink(path)) {
                    throw new IOException("A link in the folder to export: " + folder.relativize(path));
                }
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    files.add(path);
                }
            }
        }
        return files;
    }

    private static String nameOf(Path folder, Path file) {
        List<String> parts = new ArrayList<>();
        folder.relativize(file).forEach(part -> parts.add(part.toString()));
        return String.join("/", parts);
    }

    private static void clear(Path folder) {
        try (Stream<Path> walk = Files.walk(folder)) {
            for (Path path : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
                if (!path.equals(folder)) {
                    Files.delete(path);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Couldn't empty " + folder, e);
        }
    }

    /** Lets the cipher finish its last chunk on close without closing the caller's stream. */
    private static final class NonClosing extends java.io.FilterOutputStream {
        NonClosing(OutputStream out) {
            super(out);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            out.write(bytes, offset, length);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }
}
