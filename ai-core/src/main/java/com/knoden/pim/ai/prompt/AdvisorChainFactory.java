package com.knoden.pim.ai.prompt;

import org.springframework.ai.chat.client.advisor.api.Advisor;

import java.util.List;

/**
 * Builds ordered {@link Advisor} chains for a given PIM workflow.
 *
 * <p>Advisors are named Spring beans, applied in the order given in {@link AdvisorChainConfig}.
 *
 * <p>There is deliberately no built-in RAG or vector chat-memory advisor: Spring AI's
 * {@code QuestionAnswerAdvisor} and {@code VectorStoreChatMemoryAdvisor} search the one shared
 * vector store with no profile filter (the memory advisor keys by the client-chosen conversation
 * id alone), so on a shared server they would recall other people's memories. Recall goes
 * through the profile-scoped paths instead ({@code SavedMemoryRecall}, {@code AppMemoryService}).
 */
public interface AdvisorChainFactory {

    /**
     * Build a fully ordered advisor chain for the given configuration.
     *
     * @param config declarative description of which advisors to include and their ordering
     * @return immutable list of advisors ready to pass to {@code ChatClient.Builder#defaultAdvisors()}
     */
    List<Advisor> build(AdvisorChainConfig config);

    /**
     * Build the default advisor chain for a named PIM domain, using convention-over-configuration.
     * Equivalent to loading the domain's pre-defined {@link AdvisorChainConfig} and calling
     * {@link #build(AdvisorChainConfig)}.
     *
     * @param domain logical domain name (e.g. "product-enrichment", "taxonomy")
     */
    List<Advisor> buildForDomain(String domain);

    /**
     * Declarative configuration for constructing an advisor chain.
     *
     * <p>All fields are optional; omitting a flag simply excludes that advisor from the chain.
     */
    record AdvisorChainConfig(
            boolean includeSystemPrompt,
            boolean includeOutputValidation,
            List<String> additionalAdvisorBeanNames
    ) {

        /** Sensible defaults: system prompt, no additional advisors. */
        public static AdvisorChainConfig defaults() {
            return new AdvisorChainConfig(true, false, List.of());
        }
    }
}