package com.knoden.pim.workspaces.catalog;

import java.io.Console;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * The issuer's side of a licence for paid pimis, run by hand on the issuer's own computer and never
 * by a running PIM: makes the licence key, and signs a licence with it.
 * <pre>
 * java -cp pim-workspaces.jar com.knoden.pim.workspaces.catalog.PimiLicenceSigner keygen &lt;key file&gt;
 * java -cp pim-workspaces.jar com.knoden.pim.workspaces.catalog.PimiLicenceSigner sign &lt;key file&gt; &lt;licence&gt;
 * </pre>
 * The licence key is a key of its own, never the catalog's: keep the two apart so a leak of one
 * leaves the other intact. {@code keygen} writes it as {@link PimiCatalogSigner} writes the
 * catalog key (encrypted under a passphrase, owner-only, the public key in {@code <key file>.pub},
 * the base64 an application configures as {@code pim.workspaces.licence.public-keys}). {@code sign}
 * refuses a file that isn't a valid licence ({@link PimiLicence}), signs it, checks the signature
 * with the public key, and writes {@code <licence>.signed}, the file the customer imports
 * ({@link PimiLicenceStore#importSigned}). Passphrases are read from the console only.
 */
public final class PimiLicenceSigner {

    private PimiLicenceSigner() {
    }

    public static void main(String[] args) throws IOException {
        Console console = System.console();
        if (console == null) {
            fail("Run this in a terminal: it reads the key's passphrase from the console.");
            return;
        }
        if (args.length == 2 && args[0].equals("keygen")) {
            char[] passphrase = console.readPassword("New passphrase for the licence key: ");
            char[] again = console.readPassword("The same passphrase again: ");
            if (!Arrays.equals(passphrase, again)) {
                fail("The passphrases differ; nothing was written.");
                return;
            }
            String publicKey = PimiCatalogSigner.generateKey(Path.of(args[1]), passphrase);
            console.printf("Wrote %s (keep it out of every repository) and %s.pub.%nPublic key:%n%s%n",
                    args[1], args[1], publicKey);
        } else if (args.length == 3 && args[0].equals("sign")) {
            char[] passphrase = console.readPassword("Passphrase for %s: ", args[1]);
            byte[] bytes = Files.readAllBytes(Path.of(args[2]));
            byte[] signature = sign(bytes, Path.of(args[1]), passphrase);
            Path written = Files.write(Path.of(args[2] + ".signed"), PimiCatalogStore.signedForm(bytes, signature));
            PimiLicence licence = PimiLicence.parse(bytes);
            console.printf("Signed licence %s for %s (%s, updates until %s); wrote %s.%n", licence.id(),
                    licence.licenseeName(), String.join(", ", licence.pimiIds()), licence.updatesUntil(), written);
        } else {
            fail("Usage: keygen <key file> | sign <key file> <licence file>");
        }
    }

    /**
     * Signs {@code licence} with the key in {@code keyFile}, after checking it is a licence an
     * application would accept and before returning, that the public key beside it verifies it.
     *
     * @return the signature, base64
     */
    static byte[] sign(byte[] licence, Path keyFile, char[] passphrase) throws IOException {
        PimiLicence.parse(licence);
        PrivateKey key;
        try {
            key = PimiCatalogSigner.decrypt(Files.readString(keyFile, StandardCharsets.US_ASCII), passphrase);
        } catch (PimiCatalogException e) {
            throw new PimiLicenceException(e.getMessage(), e);
        }
        byte[] signature;
        try {
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(key);
            signer.update(licence);
            signature = Base64.getEncoder().encode(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Signing failed", e);
        }
        String publicKey = Files.readString(Path.of(keyFile + ".pub"), StandardCharsets.US_ASCII).strip();
        new PimiLicenceVerifier(List.of(publicKey)).verify(licence, signature);
        return signature;
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
