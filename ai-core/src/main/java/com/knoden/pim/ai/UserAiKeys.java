package com.knoden.pim.ai;

import java.util.Optional;

/**
 * Each person's own key for the remote AI service, for an edition that lets people bring one
 * ({@code pim.ai.user-keys.enabled}; off by default). The edition keeps the keys and is the only
 * thing that knows where.
 */
public interface UserAiKeys {

    /** The key {@code profileId} saved, or empty when they have none. */
    Optional<String> key(String profileId);
}
