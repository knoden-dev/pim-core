package com.knoden.pim.security.backup;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackupCipherTest {

    private final RecoveryKey key = RecoveryKey.generate();

    private static byte[] data(int length) {
        byte[] bytes = new byte[length];
        new Random(length).nextBytes(bytes);
        return bytes;
    }

    private byte[] encrypt(byte[] plain) throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (OutputStream out = BackupCipher.encrypting(file, key)) {
            out.write(plain);
        }
        return file.toByteArray();
    }

    private byte[] decrypt(byte[] file, RecoveryKey with) throws IOException {
        try (InputStream in = BackupCipher.decrypting(new ByteArrayInputStream(file), with)) {
            return in.readAllBytes();
        }
    }

    @Test
    void whatGoesIn_comesOut_atEverySizeAroundAChunk() throws IOException {
        for (int length : new int[]{0, 1, BackupCipher.CHUNK - 1, BackupCipher.CHUNK, BackupCipher.CHUNK + 1,
                2 * BackupCipher.CHUNK + 17}) {
            byte[] plain = data(length);
            assertThat(decrypt(encrypt(plain), key)).as("length %d", length).isEqualTo(plain);
        }
    }

    @Test
    void anotherRecoveryKey_isSaidAsSuch() throws IOException {
        byte[] file = encrypt(data(100));
        assertThatThrownBy(() -> decrypt(file, RecoveryKey.generate()))
                .isInstanceOf(BackupCipher.Unreadable.class).hasMessageContaining("different recovery key");
        assertThat(BackupCipher.keyId(new ByteArrayInputStream(file))).isEqualTo(key.id());
    }

    @Test
    void oneChangedByte_isRefused() throws IOException {
        byte[] file = encrypt(data(5000));
        for (int at : new int[]{10, BackupCipher.HEADER_BYTES + 2, BackupCipher.HEADER_BYTES + 100, file.length - 1}) {
            byte[] changed = file.clone();
            changed[at] ^= 1;
            assertThatThrownBy(() -> decrypt(changed, key)).as("byte %d", at).isInstanceOf(IOException.class);
        }
    }

    @Test
    void aFileCutShort_evenAtAChunkBoundary_isRefused() throws IOException {
        byte[] file = encrypt(data(2 * BackupCipher.CHUNK + 5));
        int firstChunkEnd = BackupCipher.HEADER_BYTES + 4 + BackupCipher.CHUNK + 16;
        assertThatThrownBy(() -> decrypt(Arrays.copyOf(file, firstChunkEnd), key))
                .isInstanceOf(BackupCipher.Unreadable.class).hasMessageContaining("incomplete");
        assertThatThrownBy(() -> decrypt(Arrays.copyOf(file, file.length - 3), key))
                .isInstanceOf(BackupCipher.Unreadable.class);
    }

    @Test
    void somethingAppended_isRefused() throws IOException {
        byte[] file = encrypt(data(10));
        byte[] longer = Arrays.copyOf(file, file.length + 1);
        assertThatThrownBy(() -> decrypt(longer, key)).isInstanceOf(IOException.class);
    }

    @Test
    void anotherFile_isNotABackup() {
        assertThatThrownBy(() -> decrypt("PK\3\4 a zip, not a backup".getBytes(), key))
                .isInstanceOf(BackupCipher.Unreadable.class).hasMessageContaining("isn't a PIM Desktop backup");
    }
}
