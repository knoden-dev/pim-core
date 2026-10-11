package com.knoden.pim.events.messages;

import java.util.List;

/**
 * The assistant's long-term memory of an app's records, for apps that aren't the AI module: keep a
 * record's text where the assistant recalls it in conversation ({@link Remember}), or drop it
 * ({@link Forget}). Each record is named by its app ({@code source}, e.g. "diary") and the app's
 * own {@code key} for it; remembering the same source and key again replaces the earlier text.
 * Records belong to the profile acting when the message is handled, so one profile can neither
 * read nor remove another's. Apps never depend on the AI stack; without an AI module nothing
 * listens and nothing is kept.
 * <p>
 * Server-side only: neither is client-sendable.
 */
public sealed interface MemoryMessage extends EventMessage
        permits MemoryMessage.Remember, MemoryMessage.Forget {

    /** Remember {@code text} as the record {@code key} of {@code source}, replacing an earlier one. */
    record Remember(String source, String key, String text) implements MemoryMessage {}

    /** Forget these records of {@code source}; keys never remembered are ignored. */
    record Forget(String source, List<String> keys) implements MemoryMessage {
        public Forget {
            keys = List.copyOf(keys);
        }
    }
}
