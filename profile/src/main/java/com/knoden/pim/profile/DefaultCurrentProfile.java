package com.knoden.pim.profile;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves the active tenant profile id per call. A value bound via {@link ProfileContext} for the
 * lifetime of one client connection wins when present (multi-user Remote mode); otherwise falls
 * back to the profile id resolved by ProfileSelectionOrchestrator (engine module) before
 * SpringApplication.run() was called, via the {@code pim.profile.id} System property it sets -
 * same flow already used by DatabaseSetupOrchestrator/OllamaLocationOrchestrator to hand
 * pre-boot-resolved values to ordinary Spring beans. Local/embedded mode never calls
 * {@code ProfileContext.set(...)}, so this is byte-for-byte the single-profile behavior for that
 * flow.
 */
@Component
public class DefaultCurrentProfile implements CurrentProfile {

    private final String fallbackProfileId;

    public DefaultCurrentProfile(@Value("${pim.profile.id}") String fallbackProfileId) {
        this.fallbackProfileId = fallbackProfileId;
    }

    @Override
    public String profileId() {
        String contextual = ProfileContext.get();
        return contextual != null ? contextual : fallbackProfileId;
    }
}
