package com.knoden.pim.workspaces.catalog;

import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

/**
 * Checks a catalog's detached signature against the publishers' public keys before anything in it
 * is read. ECDSA on P-256 with SHA-256 only: approved under FIPS 186-5, available from every
 * FIPS 140-3 validated provider, and asked for by its standard JCA names so whichever provider the
 * JVM is configured with (Bouncy Castle FIPS on a FIPS deployment) does the work.
 * <p>
 * Keys are X.509 SubjectPublicKeyInfo, base64 (the body of a PEM "PUBLIC KEY" block). Several may
 * be configured so a publisher can roll its key over; a catalog passes if any of them verifies it.
 * There is no way to skip the check: with no key configured, every catalog is refused.
 * <p>
 * The signature is the DER ECDSA signature over the catalog's exact bytes, base64.
 */
public final class PimiCatalogVerifier {

    private static final String ALGORITHM = "SHA256withECDSA";

    private final List<PublicKey> keys;

    /**
     * @param base64Keys the publishers' public keys
     * @throws IllegalArgumentException if a key can't be read or isn't a P-256 key - a configuration
     *                                  mistake, reported at start-up rather than at the first catalog
     */
    public PimiCatalogVerifier(List<String> base64Keys) {
        this.keys = base64Keys.stream().map(PimiCatalogVerifier::p256Key).toList();
    }

    /**
     * @return the catalog, once a configured key has verified {@code signature} over {@code catalog}
     * @throws PimiCatalogException if no key verifies it, or the verified bytes aren't a valid catalog
     */
    public PimiCatalog verify(byte[] catalog, byte[] signature) {
        byte[] der = decodeSignature(signature);
        for (PublicKey key : keys) {
            if (verifies(key, catalog, der)) {
                return PimiCatalog.parse(catalog);
            }
        }
        throw new PimiCatalogException(keys.isEmpty()
                ? "No catalog key is configured, so no catalog can be trusted"
                : "The catalog's signature doesn't match a trusted publisher key");
    }

    private static boolean verifies(PublicKey key, byte[] catalog, byte[] der) {
        try {
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(key);
            verifier.update(catalog);
            return verifier.verify(der);
        } catch (java.security.SignatureException e) {
            // A malformed signature encoding: not this key's signature.
            return false;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(ALGORITHM + " isn't available from this JVM's providers", e);
        }
    }

    private static byte[] decodeSignature(byte[] signature) {
        String text = new String(signature, StandardCharsets.US_ASCII).replaceAll("\\s", "");
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw new PimiCatalogException("The catalog's signature isn't base64", e);
        }
    }

    private static PublicKey p256Key(String base64) {
        PublicKey key;
        try {
            byte[] encoded = Base64.getDecoder().decode(base64.replaceAll("\\s", ""));
            key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(encoded));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new IllegalArgumentException("A configured catalog key isn't a base64 EC public key", e);
        }
        if (!(key instanceof ECPublicKey ec) || !isP256(ec.getParams())) {
            throw new IllegalArgumentException("A configured catalog key isn't a P-256 key");
        }
        return key;
    }

    /** Compares the whole domain (curve, generator, order, cofactor): secp256k1 is 256 bits too, and not approved. */
    private static boolean isP256(ECParameterSpec params) {
        ECParameterSpec p256 = p256();
        return params.getCurve().equals(p256.getCurve())
                && params.getGenerator().equals(p256.getGenerator())
                && params.getOrder().equals(p256.getOrder())
                && params.getCofactor() == p256.getCofactor();
    }

    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("P-256 isn't available from this JVM's providers", e);
        }
    }
}
