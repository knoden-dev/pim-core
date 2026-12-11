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
import java.util.Optional;

/**
 * The signature check the catalog and licences share: ECDSA on P-256 with SHA-256 only, approved
 * under FIPS 186-5, available from every FIPS 140-3 validated provider, and asked for by its
 * standard JCA names so whichever provider the JVM is configured with does the work.
 * <p>
 * Keys are X.509 SubjectPublicKeyInfo, base64 (the body of a PEM "PUBLIC KEY" block); a signature
 * is the DER ECDSA signature over a file's exact bytes, base64.
 */
final class P256Signatures {

    private static final String ALGORITHM = "SHA256withECDSA";

    private P256Signatures() {
    }

    /**
     * @param what what the keys are for ("catalog", "licence"), for the message
     * @throws IllegalArgumentException if a key can't be read or isn't a P-256 key - a configuration
     *                                  mistake, reported at start-up rather than at the first file
     */
    static List<PublicKey> keys(List<String> base64Keys, String what) {
        return base64Keys.stream().map(key -> p256Key(key, what)).toList();
    }

    /** The DER signature in base64 {@code signature}; empty if it isn't base64. */
    static Optional<byte[]> der(byte[] signature) {
        String text = new String(signature, StandardCharsets.US_ASCII).replaceAll("\\s", "");
        try {
            return Optional.of(Base64.getDecoder().decode(text));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** True if any of {@code keys} verifies the DER signature {@code der} over {@code bytes}. */
    static boolean verifiedByAny(List<PublicKey> keys, byte[] bytes, byte[] der) {
        for (PublicKey key : keys) {
            if (verifies(key, bytes, der)) {
                return true;
            }
        }
        return false;
    }

    private static boolean verifies(PublicKey key, byte[] bytes, byte[] der) {
        try {
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(key);
            verifier.update(bytes);
            return verifier.verify(der);
        } catch (java.security.SignatureException e) {
            // A malformed signature encoding: not this key's signature.
            return false;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(ALGORITHM + " isn't available from this JVM's providers", e);
        }
    }

    private static PublicKey p256Key(String base64, String what) {
        PublicKey key;
        try {
            byte[] encoded = Base64.getDecoder().decode(base64.replaceAll("\\s", ""));
            key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(encoded));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new IllegalArgumentException("A configured " + what + " key isn't a base64 EC public key", e);
        }
        if (!(key instanceof ECPublicKey ec) || !isP256(ec.getParams())) {
            throw new IllegalArgumentException("A configured " + what + " key isn't a P-256 key");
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
