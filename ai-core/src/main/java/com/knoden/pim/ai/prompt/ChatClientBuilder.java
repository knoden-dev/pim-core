package com.knoden.pim.ai.prompt;

import org.springframework.ai.chat.client.ChatClient;

/**
 * Fluent builder that pre-wires a {@link ChatClient} with PIM system prompts,
 * active advisors and default model options (temperature, model ID) — providing a single,
 * opinionated entry point for developers. (No vector RAG or memory: see {@link AdvisorChainFactory}.)
 *
 * <p>Spring AI hooks: {@code ChatClient.Builder}, {@code Advisors API},
 * {@code PromptTemplate}, {@code ChatMemory}
 *
 * <p>Usage example:
 * <pre>{@code
 * ChatClient client = chatClientBuilder
 *         .forDomain("product-enrichment")
 *         .build();
 * }</pre>
 */
public interface ChatClientBuilder {

    /**
     * Scope the client to a PIM domain, loading the matching system prompt and
     * default advisor chain for that domain.
     *
     * @param domain logical domain name (e.g. "product-enrichment", "taxonomy", "copywriting")
     */
    ChatClientBuilder forDomain(String domain);

    /**
     * Override the default model temperature for this client instance.
     */
    ChatClientBuilder withTemperature(double temperature);

    /**
     * Override the AI model (e.g. "gpt-4o", "claude-3-5-sonnet") for this client instance.
     */
    ChatClientBuilder withModel(String modelId);

    /**
     * Append a named advisor from the Spring application context to the advisor chain.
     */
    ChatClientBuilder withAdvisor(String advisorBeanName);

    /**
     * Build and return the fully configured {@link ChatClient}.
     */
    ChatClient build();
}