package com.knoden.pim.ai.prompt;

import org.springframework.ai.chat.client.advisor.api.Advisor;

import java.util.List;

/**
 * Builds ordered {@link Advisor} chains for a given PIM workflow.
 *
 * <p>A typical chain follows the pattern:
 * <pre>
 *   system-prompt → RAG → memory → output-validation
 * </pre>
 * Advisors are discovered as Spring beans and ordered via {@code @Order} or
 * explicit configuration in {@link AdvisorChainConfig}.
 *
 * <p>Spring AI hooks: {@code RequestResponseAdvisor}, {@code Advisors API},
 * {@code QuestionAnswerAdvisor}, {@code MessageChatMemoryAdvisor}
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
            boolean includeRag,
            boolean includeMemory,
            boolean includeOutputValidation,
            List<String> additionalAdvisorBeanNames
    ) {

        /** Sensible defaults: system prompt + RAG + memory, no additional advisors. */
        public static AdvisorChainConfig defaults() {
            return new AdvisorChainConfig(true, true, true, false, List.of());
        }
    }
}