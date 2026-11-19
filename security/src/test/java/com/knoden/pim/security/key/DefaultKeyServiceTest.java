package com.knoden.pim.security.key;

import com.knoden.pim.security.SecurityMode;
import com.knoden.pim.security.crypto.CryptoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for DefaultKeyService using Spring Boot Test.
 */
//@SpringBootTest
class DefaultKeyServiceTest {

    private static final String TEST_ALIAS = "test-alias";
    private static final String TEST_SECRET = "test-secret-value";
    private static final char[] TEST_PASSWORD = "password123".toCharArray();

    private DefaultKeyService keyService;
    private KeyStore keyStore;
    private CryptoService cryptoService;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws Exception {
        // Initialize KeyStore with consistent password
        keyStore = KeyStore.getInstance("PKCS12");
        byte[] keystorePassword = "test-keystore-password".getBytes();
        keyStore.load(null, new String(keystorePassword).toCharArray());

        // Mock CryptoService with proper behavior
        cryptoService = mock(CryptoService.class);
        when(cryptoService.generateSalt()).thenReturn("test-salt");
        // Use Base64 encoding to simulate real encryption/decryption
        when(cryptoService.encryptText(anyString(), anyString())).thenAnswer(inv -> {
            String input = inv.getArgument(0);
            return Base64.getEncoder().encodeToString(input.getBytes());
        });
        when(cryptoService.decryptText(anyString(), anyString())).thenAnswer(inv -> {
            String input = inv.getArgument(0);
            return new String(Base64.getDecoder().decode(input));
        });

        // Mock SecurityMode with consistent password handling
        SecurityMode securityMode = mock(SecurityMode.class);
        when(securityMode.getKeyStorePassword(anyString(), any()))
                .thenReturn(keystorePassword);

        // Initialize KeyService with temporary path
        Path keystorePath = tempDir.resolve("test-keystore.p12");
        keyService = new DefaultKeyService(
                keyStore,
                cryptoService,
                securityMode,
                keystorePath,
                keystorePassword
        );
    }

    @Test
    void storeAndRetrieveSecret_shouldWorkCorrectly() throws Exception {
        // Given
        String testSecret = "TestSecret123";

        // When
        keyService.storeSecret(TEST_ALIAS, testSecret);
        String retrievedSecret = keyService.getSecret(TEST_ALIAS);

        // Then
        assertNotNull(retrievedSecret, "Retrieved secret should not be null");
        assertEquals(testSecret, retrievedSecret, "Retrieved secret should match the original");
        verify(cryptoService).generateSalt();
        verify(cryptoService, atLeastOnce()).encryptText(anyString(), anyString());
    }

    @Test
    void getCertificate_shouldReturnCertificate() throws Exception {
        // Given
        String certString =
        "-----BEGIN CERTIFICATE-----\n" +
        "MIIBuTCCASKgAwIBAgIQNdNhtuV5GbNHYZsf+LvM0zANBgkqhkiG9w0BAQUFADAbMRkwFwYDVQQDExBFZGlkZXYgU21va2VUZXN0MB4XDTA4MTExMjE5NTEzNVoXDTM5MTIzMTIzNTk1OVowGzEZMBcGA1UEAxMQRWRpZGV2IFNtb2tlVGVzdDCBnzANBgkqhkiG9w0BAQEFAAOBjQAwgYkCgYEAm6zGzqxejwswWTNLcSsa7P8xqODspX9VQBuq5W1RoTgQ0LNR64+7ywLjH8+wrb/lB6QV7s2SFUiWDeduVesvMJkWtZ5zzQyl3iUaCBpT4S5AaO3/wkYQSKdI108pXH7Aue0e/ZOwgEEX1N6OaPQn7AmAB4uq1h+ffw+rRKNHqnsCAwEAATANBgkqhkiG9w0BAQUFAAOBgQCZmj+pgRsN6HpoICawK3XXNAmicgfQkailX9akIjD3xSCwEQx4nG6tZjTz30u4NoSffW7pch58SxuZQDqW5NsJcQNqNgo/dMoqqpXdi2/0BYEcJ8pjsngrFm+fM2BnyGpXH7aWuKsWjVFGlWlF+yi8I35Q8wFJt2Z/XGA7WWDjvw==\n-----END CERTIFICATE-----";
/*

        "-----BEGIN CERTIFICATE-----\n"+
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAr2BZ8R0e4u6JlwPoGgHv\n"+
        "u8Cp6DfRZ5D5XKvPp3QG0u9JtLGH5b6Vo4Uro88fp3d0GmB+obCuU8U2l8EwgjUn\n"+
        "NkNz2ZBwHUIFJ8Nlc2gbq8FdFOh+DRNYwTxLnh3PPr8RWVxFdsYbFb9EQO/kfgAm\n"+
        "9hh5D51PFOe93XG9z6bNiFjvAoGvBlfQtxODJhQZTz9XjZ9Y8lFuFhEeV5z0YeTc\n"+
        "x/D5MqRMiR6VDw6Ap5pFk9xrKZG/MHQ1Sp8i/zDPzTH3gUMJkX44q3+RGJjLl0pL\n"+
        "gGy8riG9e3nRjVV6Y8D6IM+r6F8dZ9QQuyJjTHwL9CqMLJ15A7vq2QPhvHreEYKI\n"+
        "5wIDAQAB\n"+
        "-----END CERTIFICATE-----";


     */
        CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
        Certificate certificate = certFactory.generateCertificate(
                new ByteArrayInputStream(certString.getBytes())
        );
        keyStore.setCertificateEntry(TEST_ALIAS, certificate);

        // When
        Certificate retrievedCert = keyService.getCertificate(TEST_ALIAS);

        // Then
        assertNotNull(retrievedCert, "Certificate should not be null");
        assertEquals(certificate, retrievedCert, "Retrieved certificate should match the original");
    }


    /** A secret must survive a restart: the keystore is written to its file, and a new service
     * reading that file gets the same secret back. Encryption here changes the bytes (reversed
     * text), so handing back the stored ciphertext can't pass for the secret. */
    @Test
    void aSecret_readsBackAfterTheKeystoreIsReloaded() throws Exception {
        CryptoService reversing = mock(CryptoService.class);
        when(reversing.generateSalt()).thenReturn("test-salt");
        when(reversing.encryptText(anyString(), anyString())).thenAnswer(inv -> Base64.getEncoder()
                .encodeToString(new StringBuilder((String) inv.getArgument(0)).reverse().toString().getBytes()));
        when(reversing.decryptText(anyString(), anyString())).thenAnswer(inv -> new StringBuilder(
                new String(Base64.getDecoder().decode((String) inv.getArgument(0)))).reverse().toString());
        byte[] password = "test-keystore-password".getBytes();
        SecurityMode mode = mock(SecurityMode.class);
        Path file = tempDir.resolve("reload.p12");
        KeyStore first = KeyStore.getInstance("PKCS12");
        first.load(null, null);
        new DefaultKeyService(first, reversing, mode, file, password).storeSecret("im.token", "bot123:ABC");

        KeyStore reloaded = KeyStore.getInstance("PKCS12");
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
            reloaded.load(in, new String(password).toCharArray());
        }

        assertEquals("bot123:ABC", new DefaultKeyService(reloaded, reversing, mode, file, password).getSecret("im.token"));
    }

    /** Encryption that only the same key undoes: the ciphertext carries the key it was made with. */
    private static CryptoService keyBound() {
        CryptoService crypto = mock(CryptoService.class);
        when(crypto.generateSalt()).thenReturn("test-salt");
        when(crypto.encryptText(anyString(), anyString())).thenAnswer(inv -> Base64.getEncoder()
                .encodeToString((inv.getArgument(1) + "|" + inv.getArgument(0)).getBytes()));
        when(crypto.decryptText(anyString(), anyString())).thenAnswer(inv -> {
            String plain = new String(Base64.getDecoder().decode((String) inv.getArgument(0)));
            String prefix = inv.getArgument(1) + "|";
            if (!plain.startsWith(prefix)) {
                throw new IllegalStateException("wrong key");
            }
            return plain.substring(prefix.length());
        });
        return crypto;
    }

    /** PIM Desktop's key stores were on "changeit": moving one to a new password must keep its
     * secrets readable under the new one (they're encrypted with the store password as well). */
    @Test
    void changePassword_movesSecretsToTheNewPassword() throws Exception {
        CryptoService crypto = keyBound();
        SecurityMode mode = mock(SecurityMode.class);
        Path file = tempDir.resolve("move.p12");
        byte[] legacy = "changeit".getBytes();
        byte[] next = "a-random-new-password".getBytes();
        KeyStore first = KeyStore.getInstance("PKCS12");
        first.load(null, null);
        new DefaultKeyService(first, crypto, mode, file, legacy).storeSecret("ai.key", "sk-123");

        assertTrue(DefaultKeyService.changePassword(file, legacy, next, crypto));

        KeyStore reloaded = KeyStore.getInstance("PKCS12");
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
            reloaded.load(in, new String(next).toCharArray());
        }
        assertEquals("sk-123", new DefaultKeyService(reloaded, crypto, mode, file, next).getSecret("ai.key"));
        assertFalse(java.nio.file.Files.exists(tempDir.resolve("move.p12.new")));
        // And it no longer opens with the old one.
        assertFalse(DefaultKeyService.changePassword(file, legacy, next, crypto));
    }

    @Test
    void changePassword_wrongOrNoFile_changesNothing() throws Exception {
        CryptoService crypto = keyBound();
        Path file = tempDir.resolve("other.p12");
        assertFalse(DefaultKeyService.changePassword(file, "a".getBytes(), "b".getBytes(), crypto));

        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        new DefaultKeyService(store, crypto, mock(SecurityMode.class), file, "own".getBytes()).storeSecret("k", "v");
        byte[] before = java.nio.file.Files.readAllBytes(file);

        assertFalse(DefaultKeyService.changePassword(file, "changeit".getBytes(), "b".getBytes(), crypto));
        assertArrayEquals(before, java.nio.file.Files.readAllBytes(file));
    }

    /** Many writers at once, as IM's, Social's and an edition's vaults do: none loses another's
     * entry, and the file on disk holds them all, owner-only, with no temp file left beside it. */
    @Test
    void concurrentWriters_neverLoseAnEntry_andTheFileIsReplacedWhole() throws Exception {
        int threads = 12;
        int each = 15;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.List<java.util.concurrent.Future<?>> done = new java.util.ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int thread = t;
            done.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < each; i++) {
                    keyService.storeSecret("pim.test." + thread + "." + i, "value-" + thread + "-" + i);
                    keyService.keyExists("pim.test." + thread + "." + i);
                    if (i % 5 == 4) {
                        keyService.deleteKey("pim.test." + thread + "." + (i - 1));
                    }
                }
                return null;
            }));
        }
        start.countDown();
        for (java.util.concurrent.Future<?> future : done) {
            future.get(60, java.util.concurrent.TimeUnit.SECONDS);
        }
        pool.shutdown();

        int expected = threads * (each - each / 5);
        assertEquals(expected, keyService.listKeys().size());
        Path file = tempDir.resolve("test-keystore.p12");
        KeyStore reloaded = KeyStore.getInstance("PKCS12");
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
            reloaded.load(in, "test-keystore-password".toCharArray());
        }
        assertEquals(expected, java.util.Collections.list(reloaded.aliases()).size());
        assertEquals("value-7-14", keyService.getSecret("pim.test.7.14"));
        try (java.util.stream.Stream<Path> files = java.nio.file.Files.list(tempDir)) {
            assertEquals(java.util.List.of(file), files.toList());
        }
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
                    java.nio.file.Files.getPosixFilePermissions(file)));
        }
    }
}
