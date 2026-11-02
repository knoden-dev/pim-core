package com.knoden.pim.workspaces.catalog;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/** A publisher key made fresh for each test (no key material in the repo), and signing with it. */
final class CatalogKeys {

    private final KeyPair pair;

    private CatalogKeys(KeyPair pair) {
        this.pair = pair;
    }

    static CatalogKeys p256() {
        return generate("secp256r1");
    }

    static CatalogKeys generate(String curve) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec(curve));
            return new CatalogKeys(generator.generateKeyPair());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    String publicKey() {
        return Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
    }

    byte[] sign(byte[] catalog) {
        try {
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(pair.getPrivate());
            signer.update(catalog);
            return Base64.getEncoder().encodeToString(signer.sign()).getBytes(StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] catalog(long sequence, String... entries) {
        StringBuilder text = new StringBuilder("catalog.format=1\ncatalog.sequence=" + sequence + "\n");
        for (String entry : entries) {
            text.append(entry).append('\n');
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** The four required fields for {@code id}, with {@code sha256}. */
    static String entry(String id, String sha256) {
        return "pimi." + id + ".name=" + id + "\n"
                + "pimi." + id + ".version=1.0.0\n"
                + "pimi." + id + ".sha256=" + sha256 + "\n"
                + "pimi." + id + ".file=" + id + "-1.0.0.pimi";
    }
}
