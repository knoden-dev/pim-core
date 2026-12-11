package com.knoden.pim.workspaces.catalog;

import java.security.PublicKey;
import java.util.List;

/**
 * Checks a licence's detached signature against the licence keys before anything in it is read
 * ({@link P256Signatures}: ECDSA on P-256 with SHA-256, the same check as the catalog's).
 * <p>
 * The licence keys are not the catalog's: the catalog key says which builds are genuine, the
 * licence key says who paid, and a leak of one leaves the other intact. Several may be configured
 * so either can be rolled over. With none, every licence is refused.
 */
public final class PimiLicenceVerifier {

    private final List<PublicKey> keys;

    /**
     * @param base64Keys the licence issuer's public keys
     * @throws IllegalArgumentException if a key can't be read or isn't a P-256 key
     */
    public PimiLicenceVerifier(List<String> base64Keys) {
        this.keys = P256Signatures.keys(base64Keys, "licence");
    }

    /**
     * @return the licence, once a configured key has verified {@code signature} over {@code licence}
     * @throws PimiLicenceException if no key verifies it, or the verified bytes aren't a valid licence
     */
    public PimiLicence verify(byte[] licence, byte[] signature) {
        byte[] der = P256Signatures.der(signature).orElseThrow(() ->
                new PimiLicenceException("The licence's signature isn't base64"));
        if (P256Signatures.verifiedByAny(keys, licence, der)) {
            return PimiLicence.parse(licence);
        }
        throw new PimiLicenceException(keys.isEmpty()
                ? "No licence key is configured, so no licence can be trusted"
                : "The licence's signature doesn't match a trusted licence key");
    }
}
