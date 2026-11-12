package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RemoteAiKeyTest {

    @Test
    void theConfiguredKeyWins_thenTheSavedOne_elseNone() {
        RemoteAiKey saved = () -> Optional.of("saved-key");

        assertThat(AiConfiguration.remoteKey("configured-key", saved)).isEqualTo("configured-key");
        assertThat(AiConfiguration.remoteKey("", saved)).isEqualTo("saved-key");
        assertThat(AiConfiguration.remoteKey(" ", Optional::empty)).isEmpty();
        assertThat(AiConfiguration.remoteKey(null, null)).isEmpty();
    }
}
