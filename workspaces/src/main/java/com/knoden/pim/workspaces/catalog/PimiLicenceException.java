package com.knoden.pim.workspaces.catalog;

import java.io.Serial;

/** A licence file wasn't accepted: its signature doesn't check out, or it isn't a valid licence. */
public class PimiLicenceException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PimiLicenceException(String message) {
        super(message);
    }

    public PimiLicenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
