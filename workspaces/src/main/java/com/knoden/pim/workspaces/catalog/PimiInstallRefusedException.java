package com.knoden.pim.workspaces.catalog;

import java.io.Serial;

/**
 * A verified build wasn't installed because it can't safely run here: it needs another pim-core,
 * it's older than the build already installed, or it changes database steps that build may have
 * applied. Unlike other catalog refusals, nothing is wrong with the download; the message names the
 * pimi and says why in words meant for the person installing it.
 */
public class PimiInstallRefusedException extends PimiCatalogException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PimiInstallRefusedException(String message) {
        super(message);
    }
}
