package com.knoden.pim.storage.portable;

/** Moving data in can't go ahead; the message is for the person, and never holds their content. */
public class ImportRefused extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ImportRefused(String message) {
        super(message);
    }

    public ImportRefused(String message, Throwable cause) {
        super(message, cause);
    }
}
