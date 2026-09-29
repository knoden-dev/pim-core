package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class AislModelDefaultEnvironmentPostProcessorTest {

    private final AislModelDefaultEnvironmentPostProcessor processor = new AislModelDefaultEnvironmentPostProcessor();

    private MockEnvironment run(MockEnvironment environment) {
        processor.postProcessEnvironment(environment, new SpringApplication());
        return environment;
    }

    @Test
    void skillsUseTheConfiguredChatModel() {
        MockEnvironment environment = run(new MockEnvironment()
                .withProperty(AislModelDefaultEnvironmentPostProcessor.CHAT_MODEL, "mistral-nemo:latest"));

        assertThat(environment.getProperty(AislModelDefaultEnvironmentPostProcessor.AISL_MODEL)).isEqualTo("mistral-nemo:latest");
    }

    @Test
    void anExplicitAislModel_wins() {
        MockEnvironment environment = run(new MockEnvironment()
                .withProperty(AislModelDefaultEnvironmentPostProcessor.CHAT_MODEL, "mistral-nemo:latest")
                .withProperty(AislModelDefaultEnvironmentPostProcessor.AISL_MODEL, "llama3.1:8b"));

        assertThat(environment.getProperty(AislModelDefaultEnvironmentPostProcessor.AISL_MODEL)).isEqualTo("llama3.1:8b");
    }

    @Test
    void noChatModel_leavesAislItsOwnDefault() {
        MockEnvironment environment = run(new MockEnvironment());

        assertThat(environment.containsProperty(AislModelDefaultEnvironmentPostProcessor.AISL_MODEL)).isFalse();
    }
}
