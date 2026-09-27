package com.knoden.pim.ai.prompt;

import org.springframework.ai.chat.client.ChatClient;

/**
 * Fluent builder that pre-wires a {@link ChatClient} with PIM system prompts,
 * active advisors, default model options (temperature, model ID), and conversation
 * memory — providing a single, opinionated entry point for developers.
 *
 * <p>Spring AI hooks: {@code ChatClient.Builder}, {@code Advisors API},
 * {@code PromptTemplate}, {@code ChatMemory}
 *
 * <p>Usage example:
 * <pre>{@code
 * ChatClient client = chatClientBuilder
 *         .forDomain("product-enrichment")
 *         .withMemory()
 *         .withRag()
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
     * Attach conversation memory to the client using the active {@code PimConversationStore}
     * and the conversation ID from the current request context.
     */
    ChatClientBuilder withMemory();

    /**
     * Attach the domain-scoped RAG advisor (vector-store retrieval) to the advisor chain.
     */
    ChatClientBuilder withRag();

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