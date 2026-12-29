package com.knoden.pim.ai;

import com.knoden.pim.profile.ProfileContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultAiPlaceTest {

    private final MockEnvironment environment = new MockEnvironment();
    private final ChatModelChoice model = new ChatModelChoice("gemma4:latest");
    private final UserAiKeys keys = profile -> "ana".equals(profile) ? Optional.of("ana's key") : Optional.empty();
    private final DefaultAiPlace place = new DefaultAiPlace(environment, model,
            new StaticListableBeanFactory(Map.of("keys", keys)).getBeanProvider(UserAiKeys.class));

    @AfterEach
    void unbind() {
        ProfileContext.clear();
    }

    @Test
    void thisComputersOllama_isNotOutside() {
        assertThat(place.outside()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:11434", "http://127.0.0.1:11434", "http://[::1]:11434", "http://192.168.1.20:11434", "http://10.0.0.5",
            "http://172.20.0.3:11434", "http://[fd00::12]:11434", "http://ollama:11434", "http://den.local:11434", "http://ollama.internal:11434"})
    void aServerOfTheirOwnNetwork_isNotOutside(String address) {
        environment.setProperty("spring.ai.ollama.base-url", address);
        assertThat(place.outside()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"https://ollama.com,Ollama Cloud", "https://ollama.com/v1,Ollama Cloud", "http://8.8.8.8:11434,8.8.8.8",
            "https://ai.example.invalid,ai.example.invalid", "not an address,an AI service", "'',an AI service"})
    void anythingElse_isOutside(String address, String named) {
        environment.setProperty("spring.ai.ollama.base-url", address);
        assertThat(place.outside()).contains(named);
    }

    @ParameterizedTest
    @ValueSource(strings = {"gpt-oss:120b-cloud", "glm-4.6:cloud"})
    void aCloudModelOnThisComputersOllama_isOutside(String cloud) {
        model.choose(cloud);
        assertThat(place.outside()).contains("Ollama Cloud");
    }

    @Test
    void aRemoteService_isOutside_unlessItIsTheirOwnServer() {
        environment.setProperty("pim.ai.backend.type", "REMOTE");
        environment.setProperty("spring.ai.openai.base-url", "https://ollama.com/v1");
        assertThat(place.outside()).contains("Ollama Cloud");
        environment.setProperty("spring.ai.openai.base-url", "http://localhost:8000/v1");
        assertThat(place.outside()).isEmpty();
    }

    @Test
    void aPersonsOwnKey_isOutside_forThemOnly_andOnlyWhileKeysAreAllowed() {
        environment.setProperty("pim.ai.user-keys.base-url", "https://ollama.com/v1");
        ProfileContext.set("ana");
        assertThat(place.outside()).isEmpty();
        environment.setProperty("pim.ai.user-keys.enabled", "true");
        assertThat(place.outside()).contains("Ollama Cloud");
        ProfileContext.set("ben");
        assertThat(place.outside()).isEmpty();
        ProfileContext.clear();
        assertThat(place.outside()).isEmpty();
    }
}
