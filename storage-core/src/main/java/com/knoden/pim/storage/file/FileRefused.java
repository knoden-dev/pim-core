package com.knoden.pim.storage.file;

import java.io.Serial;

/**
 * A file request that can't be carried out as asked. The message is written for the user (see
 * {@link #reason()}): it never holds a file system path outside the app's own files, an exception's
 * text or a stack trace.
 */
public class FileRefused extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public FileRefused(String reason) {
        super(reason, null, false, false);
    }

    /** What to tell the user. */
    public String reason() {
        return getMessage();
    }
}
