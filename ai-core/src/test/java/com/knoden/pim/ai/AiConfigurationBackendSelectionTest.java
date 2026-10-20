package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the HOSTED/REMOTE {@code @ConditionalOnProperty} pairing used in
 * {@link AiConfiguration#chatModel} / {@link AiConfiguration#remoteChatModel} is genuinely
 * mutually exclusive and that HOSTED really is the default (matchIfMissing = true).
 * <p>
 * Deliberately does NOT {@code @Import(AiConfiguration.class)} directly: that class's own
 * {@code @ComponentScan(basePackages = "com.knoden.pim.ai")} sweeps up every
 * {@code @SpringBootApplication}-annotated nested test class anywhere under that package tree on
 * the test classpath (e.g. {@code SkillWiringSmokeTest$TestConfig}, which also declares a
 * {@code chatModel} bean) - confirmed live as a real {@code BeanDefinitionOverrideException}, not
 * hypothetical. This mirrors the exact same two bean methods/annotations in an isolated
 * {@code @Configuration} instead, using {@link ApplicationContextRunner} (no Duration-typed
 * {@code @Value} field here to trip up its plain conversion service, unlike AiConfiguration
 * itself) - a faithful test of the conditional-selection pattern without that landmine. If
 * AiConfiguration's own conditions on those two methods ever drift from what's mirrored here,
 * update both together.
 */
class AiConfigurationBackendSelectionTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(MirroredBackendBeans.class);

    @Test
    void hostedIsTheDefaultWhenBackendTypeIsUnset() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(ChatModel.class);
            assertThat(context.getBean(ChatModel.class)).isInstanceOf(ChosenModelChatModel.class);
        });
    }

    @Test
    void remoteBackendTypeSelectsOpenAiChatModelInstead() {
        contextRunner
                .withPropertyValues(
                        "pim.ai.backend.type=REMOTE",
                        "remote.base-url=http://fake.example.com",
                        "remote.api-key=fake-key",
                        "remote.model=fake-model")
                .run(context -> {
                    assertThat(context).hasSingleBean(ChatModel.class);
                    assertThat(context.getBean(ChatModel.class)).isInstanceOf(OpenAiChatModel.class);
                });
    }

    @Configuration
    static class MirroredBackendBeans {

        @ConditionalOnProperty(name = "pim.ai.backend.type", havingValue = "HOSTED", matchIfMissing = true)
        @Primary
        @Bean
        ChatModel chatModel() {
            OllamaApi ollamaApi = OllamaApi.builder().baseUrl("http://localhost:11434").build();
            return new ChosenModelChatModel(OllamaChatModel.builder()
                    .ollamaApi(ollamaApi)
                    .options(OllamaChatOptions.builder().model("mistral-nemo:latest").build())
                    .build(), new ChatModelChoice("mistral-nemo:latest"));
        }

        @ConditionalOnProperty(name = "pim.ai.backend.type", havingValue = "REMOTE")
        @Primary
        @Bean
        ChatModel remoteChatModel(
                org.springframework.core.env.Environment env) {
            return OpenAiChatModel.builder()
                    .options(OpenAiChatOptions.builder()
                            .baseUrl(env.getProperty("remote.base-url"))
                            .apiKey(env.getProperty("remote.api-key"))
                            .model(env.getProperty("remote.model"))
                            .build())
                    .build();
        }
    }
}
