package com.knoden.pim.workspaces.catalog;

import java.security.PublicKey;
import java.util.List;

/**
 * Checks a catalog's detached signature against the publishers' public keys before anything in it
 * is read ({@link P256Signatures}: ECDSA on P-256 with SHA-256).
 * <p>
 * Several keys may be configured so a publisher can roll its key over; a catalog passes if any of
 * them verifies it. There is no way to skip the check: with no key configured, every catalog is
 * refused.
 * <p>
 * The signature is the DER ECDSA signature over the catalog's exact bytes, base64.
 */
public final class PimiCatalogVerifier {

    private final List<PublicKey> keys;

    /**
     * @param base64Keys the publishers' public keys
     * @throws IllegalArgumentException if a key can't be read or isn't a P-256 key - a configuration
     *                                  mistake, reported at start-up rather than at the first catalog
     */
    public PimiCatalogVerifier(List<String> base64Keys) {
        this.keys = P256Signatures.keys(base64Keys, "catalog");
    }

    /**
     * @return the catalog, once a configured key has verified {@code signature} over {@code catalog}
     * @throws PimiCatalogException if no key verifies it, or the verified bytes aren't a valid catalog
     */
    public PimiCatalog verify(byte[] catalog, byte[] signature) {
        byte[] der = P256Signatures.der(signature).orElseThrow(() ->
                new PimiCatalogException("The catalog's signature isn't base64"));
        if (P256Signatures.verifiedByAny(keys, catalog, der)) {
            return PimiCatalog.parse(catalog);
        }
        throw new PimiCatalogException(keys.isEmpty()
                ? "No catalog key is configured, so no catalog can be trusted"
                : "The catalog's signature doesn't match a trusted publisher key");
    }
}
