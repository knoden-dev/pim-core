package com.knoden.pim.security.backup;

import javax.crypto.KDF;
import javax.crypto.SecretKey;
import javax.crypto.spec.HKDFParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Optional;

/**
 * The key every backup is encrypted with: 144 random bits, shown to the person once as eight groups
 * of four letters and digits ({@code 7KQM-2XPA-...}), the last group a check, so a mistyped key is
 * caught before it's tried. Crockford's base32: no I, L, O or U, and typing those (or lower case)
 * reads as what they look like.
 * <p>
 * The file key is derived per backup with HKDF-SHA256 (JDK, FIPS-capable) from the key and the
 * file's own random salt; the key's id, also from HKDF, lets a restore say "made with another
 * recovery key" rather than "damaged".
 */
public final class RecoveryKey {

    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int SECRET_BYTES = 18;
    private static final int CHECK_BYTES = 2;
    private static final byte[] FILE_KEY_INFO = "pim-desktop backup v1 file key".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ID_INFO = "pim-desktop backup v1 key id".getBytes(StandardCharsets.US_ASCII);
    public static final int ID_BYTES = 8;

    private final byte[] secret;

    private RecoveryKey(byte[] secret) {
        this.secret = secret;
    }

    /**
     * A key from a passphrase, for files a person opens by typing it rather than with a recovery
     * key ({@link PortableArchive}): PBKDF2 with HMAC-SHA256 (FIPS-capable) over {@code salt}.
     */
    static RecoveryKey fromPassphrase(char[] passphrase, byte[] salt, int iterations) {
        try {
            javax.crypto.SecretKeyFactory factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            javax.crypto.spec.PBEKeySpec spec = new javax.crypto.spec.PBEKeySpec(passphrase, salt, iterations, SECRET_BYTES * 8);
            try {
                return new RecoveryKey(factory.generateSecret(spec).getEncoded());
            } finally {
                spec.clearPassword();
            }
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 is not available", e);
        }
    }

    public static RecoveryKey generate() {
        byte[] secret = new byte[SECRET_BYTES];
        new SecureRandom().nextBytes(secret);
        return new RecoveryKey(secret);
    }

    /** The key as typed, if it is one: groups, spaces and case don't matter; the check must hold. */
    public static Optional<RecoveryKey> parse(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        String text = typed.toUpperCase(java.util.Locale.ROOT).replaceAll("[\\s-]", "")
                .replace('O', '0').replace('I', '1').replace('L', '1');
        if (text.length() != (SECRET_BYTES + CHECK_BYTES) * 8 / 5) {
            return Optional.empty();
        }
        byte[] bytes = new byte[SECRET_BYTES + CHECK_BYTES];
        long buffer = 0;
        int bits = 0;
        int at = 0;
        for (char c : text.toCharArray()) {
            int value = ALPHABET.indexOf(c);
            if (value < 0) {
                return Optional.empty();
            }
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                bytes[at++] = (byte) (buffer >> bits);
            }
        }
        byte[] secret = Arrays.copyOf(bytes, SECRET_BYTES);
        byte[] check = Arrays.copyOfRange(bytes, SECRET_BYTES, bytes.length);
        return MessageDigest.isEqual(check, check(secret)) ? Optional.of(new RecoveryKey(secret)) : Optional.empty();
    }

    /** As the person writes it down: eight groups of four. */
    public String formatted() {
        byte[] bytes = new byte[SECRET_BYTES + CHECK_BYTES];
        System.arraycopy(secret, 0, bytes, 0, SECRET_BYTES);
        System.arraycopy(check(secret), 0, bytes, SECRET_BYTES, CHECK_BYTES);
        StringBuilder out = new StringBuilder();
        long buffer = 0;
        int bits = 0;
        for (byte b : bytes) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                if (!out.isEmpty() && out.length() % 5 == 4) {
                    out.append('-');
                }
                out.append(ALPHABET.charAt((int) (buffer >> bits) & 31));
            }
        }
        return out.toString();
    }

    /** Names this key without giving it away: written in each backup and in backup.properties. */
    public byte[] id() {
        try {
            return KDF.getInstance("HKDF-SHA256").deriveData(
                    HKDFParameterSpec.ofExtract().addIKM(secret).thenExpand(ID_INFO, ID_BYTES));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HKDF-SHA256 isn't available", e);
        }
    }

    /** The AES-256 key for one backup file, from that file's salt. */
    SecretKey fileKey(byte[] salt) {
        try {
            return KDF.getInstance("HKDF-SHA256").deriveKey("AES",
                    HKDFParameterSpec.ofExtract().addIKM(secret).addSalt(salt).thenExpand(FILE_KEY_INFO, 32));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HKDF-SHA256 isn't available", e);
        }
    }

    private static byte[] check(byte[] secret) {
        try {
            return Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(secret), CHECK_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 isn't available", e);
        }
    }

    @Override
    public String toString() {
        return "RecoveryKey[hidden]";
    }
}
