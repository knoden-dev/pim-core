package com.knoden.pim.security.backup;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The encryption of a PIM backup file, shared by every edition (PIM Desktop's Backup page, PIM
 * Multiuser's backup command), so a backup is one format wherever it was made: AES-256-GCM in chunks of 1 MiB, so neither writing nor reading holds a
 * whole database in memory, and each chunk is authenticated as it's read.
 * <p>
 * The file: a header ({@code PIMBK}, format 1, the salt the file key is derived from, the recovery
 * key's id, an 8-byte nonce prefix), then chunks, each its ciphertext's length (4 bytes) and the
 * ciphertext with its tag. A chunk's nonce is the prefix and its number; its associated data is the
 * header and whether it's the last chunk. So a chunk moved, dropped, or the file cut short at a
 * chunk boundary fails to decrypt, and nothing may follow the last chunk.
 */
public final class BackupCipher {

    public static final int CHUNK = 1 << 20;
    private static final byte[] MAGIC = {'P', 'I', 'M', 'B', 'K', 1};
    private static final int SALT_BYTES = 16;
    private static final int PREFIX_BYTES = 8;
    private static final int TAG_BITS = 128;
    public static final int HEADER_BYTES = MAGIC.length + SALT_BYTES + RecoveryKey.ID_BYTES + PREFIX_BYTES;

    private BackupCipher() {}

    /** Why a backup can't be read, said for people. */
    public static final class Unreadable extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        public Unreadable(String message) {
            super(message);
        }
    }

    /** Encrypts everything written to the returned stream into {@code out}; close it to finish the file. */
    public static OutputStream encrypting(OutputStream out, RecoveryKey key) throws IOException {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_BYTES];
        byte[] prefix = new byte[PREFIX_BYTES];
        random.nextBytes(salt);
        random.nextBytes(prefix);
        byte[] header = ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).put(salt).put(key.id()).put(prefix).array();
        out.write(header);
        return new Encrypting(out, key.fileKey(salt), header, prefix);
    }

    /** The recovery key id a backup was made with (its header), without the key. */
    public static byte[] keyId(InputStream in) throws IOException {
        return readHeader(in).keyId;
    }

    /**
     * Decrypts a backup: the returned stream gives the plaintext, and fails with {@link Unreadable}
     * when the key is another one or the file was changed or cut short.
     */
    public static InputStream decrypting(InputStream in, RecoveryKey key) throws IOException {
        Header header = readHeader(in);
        if (!MessageDigest.isEqual(header.keyId, key.id())) {
            throw new Unreadable("This backup was made with a different recovery key.");
        }
        return new Decrypting(in, key.fileKey(header.salt), header.bytes, header.prefix);
    }

    private record Header(byte[] bytes, byte[] salt, byte[] keyId, byte[] prefix) {}

    private static Header readHeader(InputStream in) throws IOException {
        byte[] bytes = new byte[HEADER_BYTES];
        try {
            new DataInputStream(in).readFully(bytes);
        } catch (EOFException e) {
            throw new Unreadable("This isn't a PIM Desktop backup.");
        }
        if (!Arrays.equals(bytes, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
            throw new Unreadable("This isn't a PIM Desktop backup, or it's from a newer PIM Desktop.");
        }
        int at = MAGIC.length;
        byte[] salt = Arrays.copyOfRange(bytes, at, at += SALT_BYTES);
        byte[] keyId = Arrays.copyOfRange(bytes, at, at += RecoveryKey.ID_BYTES);
        byte[] prefix = Arrays.copyOfRange(bytes, at, at + PREFIX_BYTES);
        return new Header(bytes, salt, keyId, prefix);
    }

    private static Cipher cipher(int mode, SecretKey key, byte[] prefix, long number, byte[] header, boolean last)
            throws GeneralSecurityException {
        if (number > 0xffffffffL) {
            throw new GeneralSecurityException("too many chunks");
        }
        byte[] nonce = ByteBuffer.allocate(12).put(prefix).putInt((int) number).array();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(header);
        cipher.updateAAD(new byte[]{(byte) (last ? 1 : 0)});
        return cipher;
    }

    private static final class Encrypting extends FilterOutputStream {
        private final SecretKey key;
        private final byte[] header;
        private final byte[] prefix;
        private final byte[] buffer = new byte[CHUNK];
        private int filled;
        private long number;
        private boolean closed;

        Encrypting(OutputStream out, SecretKey key, byte[] header, byte[] prefix) {
            super(out);
            this.key = key;
            this.header = header;
            this.prefix = prefix;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            while (length > 0) {
                // A full chunk is written only once more follows, so the last one is always marked last.
                if (filled == CHUNK) {
                    emit(false);
                }
                int n = Math.min(length, CHUNK - filled);
                System.arraycopy(bytes, offset, buffer, filled, n);
                filled += n;
                offset += n;
                length -= n;
            }
        }

        private void emit(boolean last) throws IOException {
            try {
                byte[] sealed = cipher(Cipher.ENCRYPT_MODE, key, prefix, number++, header, last).doFinal(buffer, 0, filled);
                out.write(ByteBuffer.allocate(4).putInt(sealed.length).array());
                out.write(sealed);
                filled = 0;
            } catch (GeneralSecurityException e) {
                throw new IOException("Couldn't encrypt the backup", e);
            }
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            try {
                emit(true);
                out.flush();
            } finally {
                Arrays.fill(buffer, (byte) 0);
                out.close();
            }
        }
    }

    private static final class Decrypting extends InputStream {
        private final PushbackInputStream in;
        private final SecretKey key;
        private final byte[] header;
        private final byte[] prefix;
        private byte[] plain = new byte[0];
        private int at;
        private long number;
        private boolean finished;

        Decrypting(InputStream in, SecretKey key, byte[] header, byte[] prefix) {
            this.in = new PushbackInputStream(in, 1);
            this.key = key;
            this.header = header;
            this.prefix = prefix;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            while (at == plain.length) {
                if (finished) {
                    return -1;
                }
                next();
            }
            int n = Math.min(length, plain.length - at);
            System.arraycopy(plain, at, bytes, offset, n);
            at += n;
            return n;
        }

        private void next() throws IOException {
            byte[] lengthBytes = new byte[4];
            try {
                new DataInputStream(in).readFully(lengthBytes);
            } catch (EOFException e) {
                throw new Unreadable("This backup is incomplete: it was cut short.");
            }
            int length = ByteBuffer.wrap(lengthBytes).getInt();
            if (length < TAG_BITS / 8 || length > CHUNK + TAG_BITS / 8) {
                throw new Unreadable("This backup is damaged.");
            }
            byte[] sealed = new byte[length];
            try {
                new DataInputStream(in).readFully(sealed);
            } catch (EOFException e) {
                throw new Unreadable("This backup is incomplete: it was cut short.");
            }
            int following = in.read();
            boolean last = following < 0;
            if (!last) {
                in.unread(following);
            }
            try {
                plain = cipher(Cipher.DECRYPT_MODE, key, prefix, number++, header, last).doFinal(sealed);
            } catch (AEADBadTagException e) {
                throw new Unreadable(last ? "This backup is incomplete or damaged." : "This backup is damaged.");
            } catch (GeneralSecurityException e) {
                throw new IOException("Couldn't decrypt the backup", e);
            }
            at = 0;
            finished = last;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
