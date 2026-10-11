package com.knoden.pim.ai.vector;

import java.util.List;

/**
 * Worker for the assistant's memory of app records (pim-core's {@code MemoryMessage}): keeps each
 * record as one {@link MemoryDocument.MemoryType#APP_RECORD} document in long-term memory, where
 * general chat recalls it, under an id made from the acting profile, the app and the app's key.
 * Called by the AI module's Messenger; unaware of the event bus.
 */
public interface AppMemoryService {

    /** Keeps {@code text} as record {@code key} of {@code source}, replacing an earlier version. */
    void remember(String source, String key, String text);

    /** Drops these records of {@code source} for the acting profile. */
    void forget(String source, List<String> keys);
}
