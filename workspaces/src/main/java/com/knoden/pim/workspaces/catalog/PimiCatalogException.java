package com.knoden.pim.workspaces.catalog;

import java.io.Serial;

/**
 * A catalog, or a pimi installed from one, was refused: a bad signature, an older catalog, a
 * malformed entry, a file whose checksum isn't the catalog's. The message says why in words a
 * person can act on; it never carries key material or file contents.
 */
public class PimiCatalogException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PimiCatalogException(String message) {
        super(message);
    }

    public PimiCatalogException(String message, Throwable cause) {
        super(message, cause);
    }
}
