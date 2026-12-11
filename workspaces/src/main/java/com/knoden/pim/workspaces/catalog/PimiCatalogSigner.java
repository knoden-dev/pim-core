package com.knoden.pim.workspaces.catalog;

import javax.crypto.Cipher;
import javax.crypto.EncryptedPrivateKeyInfo;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PBEParameterSpec;
import java.io.Console;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * The publisher's side of a catalog, run by hand on the publisher's own computer and never by a
 * running PIM: makes the signing key, and signs a catalog with it.
 * <pre>
 * java -cp pim-workspaces.jar com.knoden.pim.workspaces.catalog.PimiCatalogSigner keygen &lt;key file&gt;
 * java -cp pim-workspaces.jar com.knoden.pim.workspaces.catalog.PimiCatalogSigner sign &lt;key file&gt; &lt;catalog&gt;
 * </pre>
 * {@code keygen} writes the private key encrypted under a passphrase (PKCS#8, PBES2 with
 * HMAC-SHA256 and AES-256, 600 000 iterations), owner-only, and the public key beside it
 * ({@code <key file>.pub}, the base64 an application configures as
 * {@code pim.workspaces.catalog.public-keys}). It never overwrites a key. Keep the key file out of
 * every repository. {@code sign} refuses a catalog that wouldn't be accepted, signs it, checks the
 * signature with the public key, and writes {@code <catalog>.signed}, the form applications
 * fetch ({@link PimiCatalogStore#acceptSigned}). Passphrases are read from the
 * console only, never from arguments or the environment.
 */
public final class PimiCatalogSigner {

    static final int ITERATIONS = 600_000;
    private static final String PBE = "PBEWithHmacSHA256AndAES_256";

    private PimiCatalogSigner() {
    }

    public static void main(String[] args) throws IOException {
        Console console = System.console();
        if (console == null) {
            fail("Run this in a terminal: it reads the key's passphrase from the console.");
            return;
        }
        if (args.length == 2 && args[0].equals("keygen")) {
            char[] passphrase = console.readPassword("New passphrase for the catalog key: ");
            char[] again = console.readPassword("The same passphrase again: ");
            if (!Arrays.equals(passphrase, again)) {
                fail("The passphrases differ; nothing was written.");
                return;
            }
            String publicKey = generateKey(Path.of(args[1]), passphrase);
            console.printf("Wrote %s (keep it out of every repository) and %s.pub.%nPublic key:%n%s%n",
                    args[1], args[1], publicKey);
        } else if (args.length == 3 && args[0].equals("sign")) {
            char[] passphrase = console.readPassword("Passphrase for %s: ", args[1]);
            Path catalog = Path.of(args[2]);
            byte[] bytes = Files.readAllBytes(catalog);
            byte[] signature = sign(bytes, Path.of(args[1]), passphrase);
            Path written = Files.write(Path.of(args[2] + ".signed"), PimiCatalogStore.signedForm(bytes, signature));
            console.printf("Signed catalog sequence %d; wrote %s.%n",
                    PimiCatalog.parse(Files.readAllBytes(catalog)).sequence(), written);
        } else {
            fail("Usage: keygen <key file> | sign <key file> <catalog file>");
        }
    }

    /**
     * Makes a P-256 key pair; writes the private key encrypted under {@code passphrase} to
     * {@code keyFile} (owner-only) and the public key to {@code keyFile.pub}.
     *
     * @return the public key, base64 X.509
     */
    static String generateKey(Path keyFile, char[] passphrase) throws IOException {
        Path publicFile = Path.of(keyFile + ".pub");
        if (Files.exists(keyFile) || Files.exists(publicFile)) {
            throw new FileAlreadyExistsException(keyFile.toString(), null, "A key is already there; it is never overwritten");
        }
        if (passphrase.length < 12) {
            throw new IllegalArgumentException("Use a passphrase of at least 12 characters");
        }
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair pair = generator.generateKeyPair();
            String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
            writeOwnerOnly(keyFile, pem(encrypt(pair.getPrivate(), passphrase)));
            Files.writeString(publicFile, publicKey + "\n", StandardCharsets.US_ASCII);
            return publicKey;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("This JVM can't make a P-256 key", e);
        }
    }

    /**
     * Signs {@code catalog} with the key in {@code keyFile}, after checking it is a catalog an
     * application would accept, with a {@code released} date for every paid pimi, and before
     * returning, that the public key beside it verifies it.
     *
     * @return the signature, base64
     */
    static byte[] sign(byte[] catalog, Path keyFile, char[] passphrase) throws IOException {
        for (PimiCatalog.Entry entry : PimiCatalog.parse(catalog).pimis().values()) {
            if (entry.isPaid() && entry.releasedOn().isEmpty()) {
                // Applications would accept it, but no one could install the pimi.
                throw new PimiCatalogException("'" + entry.id() + "' is paid but has no released date");
            }
        }
        PrivateKey key = decrypt(Files.readString(keyFile, StandardCharsets.US_ASCII), passphrase);
        byte[] signature;
        try {
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(key);
            signer.update(catalog);
            signature = Base64.getEncoder().encode(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Signing failed", e);
        }
        String publicKey = Files.readString(Path.of(keyFile + ".pub"), StandardCharsets.US_ASCII).strip();
        new PimiCatalogVerifier(List.of(publicKey)).verify(catalog, signature);
        return signature;
    }

    private static byte[] encrypt(PrivateKey key, char[] passphrase) throws GeneralSecurityException, IOException {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[16];
        byte[] iv = new byte[16];
        random.nextBytes(salt);
        random.nextBytes(iv);
        SecretKey secret = SecretKeyFactory.getInstance(PBE).generateSecret(new PBEKeySpec(passphrase));
        Cipher cipher = Cipher.getInstance(PBE);
        cipher.init(Cipher.ENCRYPT_MODE, secret, new PBEParameterSpec(salt, ITERATIONS, new IvParameterSpec(iv)));
        byte[] encrypted = cipher.doFinal(key.getEncoded());
        // The cipher's parameters carry the scheme's name, which has no OID of its own; under the
        // standard name (PBES2) they encode as the PKCS#5 structure other tools read.
        AlgorithmParameters pbes2 = AlgorithmParameters.getInstance("PBES2");
        pbes2.init(cipher.getParameters().getEncoded());
        return new EncryptedPrivateKeyInfo(pbes2, encrypted).getEncoded();
    }

    static PrivateKey decrypt(String pem, char[] passphrase) {
        try {
            EncryptedPrivateKeyInfo info = new EncryptedPrivateKeyInfo(unpem(pem));
            Cipher cipher = Cipher.getInstance(PBE);
            SecretKey secret = SecretKeyFactory.getInstance(PBE).generateSecret(new PBEKeySpec(passphrase));
            cipher.init(Cipher.DECRYPT_MODE, secret, info.getAlgParameters());
            return KeyFactory.getInstance("EC").generatePrivate(info.getKeySpec(cipher));
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            throw new PimiCatalogException("The key file can't be opened with that passphrase", e);
        }
    }

    private static String pem(byte[] der) {
        return "-----BEGIN ENCRYPTED PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der)
                + "\n-----END ENCRYPTED PRIVATE KEY-----\n";
    }

    private static byte[] unpem(String pem) {
        return Base64.getMimeDecoder().decode(pem
                .replace("-----BEGIN ENCRYPTED PRIVATE KEY-----", "")
                .replace("-----END ENCRYPTED PRIVATE KEY-----", ""));
    }

    private static void writeOwnerOnly(Path file, String content) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = OwnerOnlyFiles.tempFileIn(dir, file.getFileName().toString());
        try {
            Files.writeString(tmp, content, StandardCharsets.US_ASCII);
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            }
            Files.move(tmp, file);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
