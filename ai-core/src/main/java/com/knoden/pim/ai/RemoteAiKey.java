package com.knoden.pim.ai;

import java.util.Optional;

/**
 * The key for the remote AI service ({@code pim.ai.backend.type=REMOTE}) when an edition keeps it
 * somewhere safer than its configuration files: PIM Desktop keeps it in the key store, as it keeps
 * IM tokens, rather than as plain text in its data folder. {@code spring.ai.openai.api-key}, when
 * set (an environment variable, say), still wins. Optional; an edition without one configures the
 * key as before.
 */
public interface RemoteAiKey {

    /** The saved key, or empty when there is none. */
    Optional<String> key();
}
