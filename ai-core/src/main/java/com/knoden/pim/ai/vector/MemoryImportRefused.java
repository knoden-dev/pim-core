package com.knoden.pim.ai.vector;

/** Moving memory in can't go ahead; the message is for the person, and never holds their content. */
public class MemoryImportRefused extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public MemoryImportRefused(String message) {
        super(message);
    }
}
