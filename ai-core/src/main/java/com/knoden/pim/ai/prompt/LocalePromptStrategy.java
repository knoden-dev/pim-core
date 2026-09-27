package com.knoden.pim.ai.prompt;

import org.springframework.ai.chat.prompt.PromptTemplate;

import java.util.Locale;

/**
 * Selects or adjusts prompts based on the active locale and target market.
 *
 * <p>Ensures that system instructions, tone, and output-format directives match
 * locale-specific product data requirements — for example, date formats, units of
 * measure, legal disclaimers, or culturally appropriate phrasing.
 *
 * <p>Spring AI hooks: {@code PromptTemplate}, {@code SystemPromptTemplate},
 * {@code ChatPromptTemplate}
 */
public interface LocalePromptStrategy {

    /**
     * Resolve the best-matching {@link PromptTemplate} for the given prompt ID and locale.
     *
     * <p>Resolution order (most-specific first):
     * <ol>
     *   <li>Exact language + country match (e.g. {@code fr-CA})</li>
     *   <li>Language-only match (e.g. {@code fr})</li>
     *   <li>Configured default locale fallback</li>
     * </ol>
     *
     * @param promptId logical prompt identifier registered in the {@link PromptRegistry}
     * @param locale   target locale for resolution
     * @return the resolved {@link PromptTemplate}; never {@code null}
     * @throws java.util.NoSuchElementException if no template can be resolved for the given ID
     */
    PromptTemplate resolve(String promptId, Locale locale);

    /**
     * Convenience overload using the locale from the current request/thread context.
     *
     * @param promptId logical prompt identifier
     */
    PromptTemplate resolve(String promptId);

    /**
     * Register a locale-specific variant of an existing prompt.
     *
     * @param promptId     base prompt identifier
     * @param locale       locale this variant applies to
     * @param templateText Mustache/SpEL template text
     */
    void registerLocaleVariant(String promptId, Locale locale, String templateText);

    /**
     * Returns {@code true} if a locale-specific variant exists for the given prompt and locale
     * (including language-only fallback), {@code false} if only the default would be used.
     */
    boolean hasVariant(String promptId, Locale locale);
}