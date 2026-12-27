package com.knoden.pim.ai;

import com.knoden.aisl.config.EnableAislSkills;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;

@Configuration
// com.knoden.aisl.generated is included here (not left to @EnableAislSkills's own meta
// @ComponentScan) because a directly-declared @ComponentScan on this class shadows the one
// @EnableAislSkills supplies via meta-annotation — Spring collapses both down to this one, so
// omitting it here means the aisl-runtime-generated skill beans are never scanned at all.
@org.springframework.context.annotation.ComponentScan(
        basePackages = {"com.knoden.pim.ai", "com.knoden.aisl.runtime", "com.knoden.aisl.generated"})
// The headless edition has no pimis, so only core's own hand-written skill interfaces are scanned;
// the full edition adds com.knoden.pim.pimi back.
@EnableAislSkills(basePackages = {"com.knoden.pim.ai.skill"})
public class AiConfiguration {

    @Value("${spring.ai.ollama.base-url:http://localhost:11434}")
    private String baseUrl;

    @Value("${spring.ai.ollama.chat.options.model:mistral-nemo:latest}")
    private String model;

    @Value("${spring.ai.ollama.embedding.options.model:nomic-embed-text:latest}")
    private String embeddingModel;

    // Local "thinking" models can spend most of their token budget on chain-of-thought before
    // ever emitting the requested output, so both the token budget and the HTTP read timeout
    // need generous headroom — the previous defaults (unset num_predict, default client timeout)
    // caused truncated JSON and ReadTimeoutException retry loops against gemma4:26b.
    @Value("${spring.ai.ollama.chat.options.num-predict:4096}")
    private Integer numPredict;

    @Value("${spring.ai.ollama.chat.options.temperature:0.1}")
    private Double temperature;

    // Ollama's own default context window (4096 tokens) is small enough that a long-running
    // conversation (the graduated DefaultAiOrchestrationService.chat() path resends the full
    // accumulated history every turn - see ConversationStore) can silently lose its earliest
    // turns once the cumulative prompt exceeds it, even though mistral-nemo:latest itself supports
    // far more (1024000, confirmed via `ollama show`). 16384 comfortably covers a 50+ turn
    // conversation without the much larger KV-cache memory footprint the full architectural max
    // would need.
    @Value("${spring.ai.ollama.chat.options.num-ctx:16384}")
    private Integer numCtx;

    @Value("${spring.ai.ollama.read-timeout:5m}")
    private Duration readTimeout;

    // Only Ollama Cloud (or another auth-requiring "hosted, another machine" target) needs this -
    // a plain local `ollama serve` or an unauthenticated self-hosted box leaves it blank, which
    // omits the header entirely below rather than sending an empty Bearer token.
    @Value("${spring.ai.ollama.api-key:}")
    private String apiKey;

    // "Remote model" backend type (pim.ai.backend.type=REMOTE) - a single external API-key
    // credential against a generic OpenAI-compatible endpoint (OpenAI itself, Azure OpenAI,
    // OpenRouter, Groq, Together, etc. all expose one), as opposed to "Hosted model"
    // (pim.ai.backend.type=HOSTED, the default - local Ollama, Ollama Cloud, or a self-hosted box,
    // all the same Ollama-native protocol above). See remoteChatModel() below.
    @Value("${spring.ai.openai.base-url:}")
    private String remoteBaseUrl;

    @Value("${spring.ai.openai.api-key:}")
    private String remoteApiKey;

    @Value("${spring.ai.openai.chat.options.model:}")
    private String remoteModel;

    // Each person's own key for a remote service (see UserKeyChatModel): off unless the operator
    // turns it on and the edition provides UserAiKeys, and then local stays the default for
    // anyone without a key.
    @Value("${pim.ai.user-keys.enabled:false}")
    private boolean userKeysEnabled;

    @Value("${pim.ai.user-keys.base-url:}")
    private String userKeysBaseUrl;

    @Value("${pim.ai.user-keys.model:}")
    private String userKeysModel;

    @Value("${pim.ai.limit.per-person-per-day:0}")
    private int perPersonPerDay;

    @Value("${pim.ai.limit.total-per-day:0}")
    private int totalPerDay;

    /** Today's AI requests against the edition's limits, or the configured ones (none by default). */
    @Bean
    public AiUsageCounter aiUsageCounter(ObjectProvider<AiUsageLimits> edition) {
        AiUsageLimits limits = edition.getIfAvailable(() -> new AiUsageLimits() {
            @Override public int perPersonPerDay() { return perPersonPerDay; }
            @Override public int totalPerDay() { return totalPerDay; }
        });
        return new AiUsageCounter(limits, Clock.systemDefaultZone());
    }

    @Bean
    public OllamaApi ollamaApi() {
        ClientHttpRequestFactory requestFactory = ClientHttpRequestFactoryBuilder.detect()
                .build(HttpClientSettings.defaults().withReadTimeout(readTimeout));
        return OllamaApi.builder()
                .baseUrl(baseUrl)
                .restClientBuilder(authorize(RestClient.builder()).requestFactory(requestFactory))
                .build();
    }

    /** Adds a Bearer-token Authorization header when {@code apiKey} is set (Ollama Cloud, or any
     * other "hosted, another machine" target that requires auth); a no-op otherwise. */
    private RestClient.Builder authorize(RestClient.Builder builder) {
        return apiKey == null || apiKey.isBlank() ? builder
                : builder.defaultHeader("Authorization", "Bearer " + apiKey);
    }

    // matchIfMissing = true so every existing deployment/test that never sets
    // pim.ai.backend.type keeps this exact bean, unchanged - "Hosted model" is the default.
    /** The Ollama model PIM answers with, changeable while it runs (see ChosenModelChatModel). */
    @Bean
    public ChatModelChoice chatModelChoice() {
        return new ChatModelChoice(model);
    }

    @ConditionalOnProperty(name = "pim.ai.backend.type", havingValue = "HOSTED", matchIfMissing = true)
    @Primary
    @Bean
    public ChatModel chatModel(OllamaApi ollamaApi, ChatModelChoice chatModelChoice, ObjectProvider<UserAiKeys> userAiKeys,
                               AiUsageCounter usage) {
        ChatModel local = new ChosenModelChatModel(OllamaChatModel.builder()
                .ollamaApi(ollamaApi)
                .retryTemplate(new OllamaRetry())
                .options(OllamaChatOptions.builder().model(model).numPredict(numPredict)
                        .temperature(temperature).numCtx(numCtx).build())
                .build(), chatModelChoice);
        // getObject: turned on with nowhere to keep keys is a refused start, not a silent "off".
        return new LimitedChatModel(userKeysEnabled
                ? UserKeyChatModel.forService(local, userKeysBaseUrl, userKeysModel, userAiKeys.getObject()) : local, usage);
    }

    /**
     * "Remote model" backend type - hand-built (not via spring-ai-starter-model-openai's own
     * autoconfiguration, which isn't on the classpath here - see AiConfiguration's build.gradle.kts
     * comment) exactly the way the Hosted beans above are. Mutually exclusive with chatModel()
     * above via @ConditionalOnProperty, so only one ChatModel bean is ever actually created -
     * Spring never sees two competing @Primary candidates.
     */
    @ConditionalOnProperty(name = "pim.ai.backend.type", havingValue = "REMOTE")
    @Primary
    @Bean
    public ChatModel remoteChatModel(ObjectProvider<RemoteAiKey> remoteAiKey, AiUsageCounter usage) {
        // Every request on the configured remote model: apps name local Ollama models (RemoteModelChatModel).
        return new LimitedChatModel(new RemoteModelChatModel(OpenAiChatModel.builder()
                .options(OpenAiChatOptions.builder()
                        .baseUrl(remoteBaseUrl)
                        .apiKey(remoteKey(remoteApiKey, remoteAiKey.getIfAvailable()))
                        .model(remoteModel)
                        .build())
                .build()), usage);
    }

    /** The configured key when there is one, else the edition's saved one (see RemoteAiKey), else none. */
    static String remoteKey(String configured, RemoteAiKey saved) {
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        return saved == null ? "" : saved.key().orElse("");
    }

    @Primary
    @Bean
    public EmbeddingModel embeddingModel(OllamaApi ollamaApi) {
        return OllamaEmbeddingModel.builder()
                .ollamaApi(ollamaApi)
                .options(OllamaEmbeddingOptions.builder().model(embeddingModel).build())
                .build();
    }
}
