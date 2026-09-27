package com.knoden.pim.ai.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Default implementation of {@link ChatClientBuilder}.
 *
 * <p>Provides a fluent API for building {@link ChatClient} instances pre-configured
 * with domain-specific system prompts, advisor chains (RAG, memory, validation),
 * and model options (temperature, model ID).
 *
 * <p><b>Lifecycle:</b> This builder is stateful and not thread-safe. Each call to
 * {@link #forDomain} creates a fresh builder instance scoped to that domain.
 * Use a new builder for each client you need to construct.
 *
 * <p><b>Usage:</b>
 * <pre>{@code
 * @Autowired DefaultChatClientBuilder clientBuilder;
 *
 * ChatClient client = clientBuilder
 *         .forDomain("product-enrichment")
 *         .withRag()
 *         .withMemory()
 *         .withTemperature(0.7)
 *         .build();
 * }</pre>
 */
@Slf4j
@Component
public class DefaultChatClientBuilder implements ChatClientBuilder {

    private final ChatModel chatModel;
    private final ApplicationContext applicationContext;

    // Builder state (reset per domain)
    @Nullable private String domain;
    @Nullable private PromptRegistry promptRegistry;
    @Nullable private AdvisorChainFactory advisorChainFactory;
    private final List<Advisor> advisors = new ArrayList<>();
    private final List<String> advisorBeanNames = new ArrayList<>();
    @Nullable private Double temperature;
    @Nullable private String modelId;
    private boolean includeMemory = false;
    private boolean includeRag = false;

    @Autowired
    public DefaultChatClientBuilder(ChatModel chatModel,
                                    ApplicationContext applicationContext) {
        this.chatModel = chatModel;
        this.applicationContext = applicationContext;
    }

    // ── Optional dependency injection ──────────────────────────────────────────

    @Autowired(required = false)
    public void setPromptRegistry(PromptRegistry promptRegistry) {
        this.promptRegistry = promptRegistry;
    }

    @Autowired(required = false)
    public void setAdvisorChainFactory(AdvisorChainFactory advisorChainFactory) {
        this.advisorChainFactory = advisorChainFactory;
    }

    // ── ChatClientBuilder ──────────────────────────────────────────────────────

    @Override
    public ChatClientBuilder forDomain(String domain) {
        // Create a new instance for this domain to avoid shared state
        DefaultChatClientBuilder builder = new DefaultChatClientBuilder(chatModel, applicationContext);
        builder.domain = domain;
        builder.promptRegistry = this.promptRegistry;
        builder.advisorChainFactory = this.advisorChainFactory;
        log.debug("Created ChatClientBuilder for domain: {}", domain);
        return builder;
    }

    @Override
    public ChatClientBuilder withMemory() {
        this.includeMemory = true;
        log.debug("[{}] Memory enabled", domain);
        return this;
    }

    @Override
    public ChatClientBuilder withRag() {
        this.includeRag = true;
        log.debug("[{}] RAG enabled", domain);
        return this;
    }

    @Override
    public ChatClientBuilder withTemperature(double temperature) {
        this.temperature = temperature;
        log.debug("[{}] Temperature set to {}", domain, temperature);
        return this;
    }

    @Override
    public ChatClientBuilder withModel(String modelId) {
        this.modelId = modelId;
        log.debug("[{}] Model override: {}", domain, modelId);
        return this;
    }

    @Override
    public ChatClientBuilder withAdvisor(String advisorBeanName) {
        this.advisorBeanNames.add(advisorBeanName);
        log.debug("[{}] Added advisor bean: {}", domain, advisorBeanName);
        return this;
    }

    @Override
    public ChatClient build() {
        if (domain == null) {
            throw new IllegalStateException(
                    "Domain must be set via forDomain() before calling build()");
        }

        ChatClient.Builder builder = ChatClient.builder(chatModel);

        // 1. System prompt from registry (if available)
        String systemPromptKey = "ai." + domain + ".system";
        if (promptRegistry != null && promptRegistry.contains(systemPromptKey)) {
            String systemPrompt = promptRegistry.getPrompt(systemPromptKey).render();
            builder.defaultSystem(systemPrompt);
            log.debug("[{}] Applied system prompt: {}", domain, systemPromptKey);
        } else if (promptRegistry != null) {
            log.warn("[{}] No system prompt found for key: {}", domain, systemPromptKey);
        }

        // 2. Advisor chain (if factory available)
        if (advisorChainFactory != null) {
            AdvisorChainFactory.AdvisorChainConfig config =
                    new AdvisorChainFactory.AdvisorChainConfig(
                            true,           // includeSystemPrompt
                            includeRag,
                            includeMemory,
                            false,          // includeOutputValidation
                            advisorBeanNames
                    );
            List<Advisor> chain = advisorChainFactory.build(config);
            builder.defaultAdvisors(chain);
            log.debug("[{}] Applied {} advisor(s)", domain, chain.size());
        } else {
            log.debug("[{}] No AdvisorChainFactory configured, skipping advisors", domain);
        }

        // 3. Chat options (temperature, model override)
        if (temperature != null || modelId != null) {
            ChatOptions.Builder<?> optionsBuilder = ChatOptions.builder();
            if (temperature != null) {
                optionsBuilder.temperature(temperature);
            }
            if (modelId != null) {
                optionsBuilder.model(modelId);
            }
            builder.defaultOptions(optionsBuilder);
            log.debug("[{}] Applied options: temperature={}, model={}",
                    domain, temperature, modelId);
        }

        ChatClient client = builder.build();
        log.info("[{}] ChatClient built successfully", domain);
        return client;
    }
}
