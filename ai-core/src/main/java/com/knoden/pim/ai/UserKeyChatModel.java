package com.knoden.pim.ai;

import com.knoden.pim.profile.ProfileContext;
import com.openai.errors.OpenAIServiceException;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.util.Assert;
import reactor.core.publisher.Flux;

import java.util.Map;
import java.util.Optional;

/**
 * Answers each request on the signed-in person's own remote AI key, or on the local model when
 * they have none. There is no shared key to fall back on, so nobody's use is paid for by anybody
 * else and nothing needs metering.
 * <p>
 * The person comes from {@link ProfileContext}, never {@code CurrentProfile}: that falls back to
 * the application's profile, which would be someone else's key. Work with no signed-in person
 * stays local. The key is read on the calling thread for every request, so a changed key applies
 * at once and none is held here.
 */
public class UserKeyChatModel implements ChatModel {

    /**
     * The client's own key, never meant to be accepted anywhere. It can't be empty: Spring AI
     * 2.0.1 then drops the per-request header too, and every request would go out with no key.
     * A per-request {@code apiKey} option isn't an alternative: the client ignores it and sends
     * this one (both found by proof 2026-11-08; UserKeyChatModelTest holds them to it).
     */
    static final String NO_SHARED_KEY = "no-shared-key";

    private final ChatModel local;
    private final ChatModel remote;
    private final RemoteModelChatModel onRemoteModel;
    private final UserAiKeys keys;

    UserKeyChatModel(ChatModel local, ChatModel remote, UserAiKeys keys) {
        this.local = local;
        this.remote = remote;
        this.onRemoteModel = new RemoteModelChatModel(remote);
        this.keys = keys;
    }

    /** With an OpenAI-compatible service at {@code baseUrl}, every key answering on {@code model}. */
    public static UserKeyChatModel forService(ChatModel local, String baseUrl, String model, UserAiKeys keys) {
        Assert.hasText(baseUrl, "pim.ai.user-keys.base-url is required with pim.ai.user-keys.enabled");
        Assert.hasText(model, "pim.ai.user-keys.model is required with pim.ai.user-keys.enabled");
        return new UserKeyChatModel(local, OpenAiChatModel.builder()
                .options(OpenAiChatOptions.builder().baseUrl(baseUrl).apiKey(NO_SHARED_KEY).model(model).build())
                .build(), keys);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        Optional<String> key = signedInKey();
        if (key.isEmpty()) {
            return local.call(prompt);
        }
        try {
            return remote.call(withKey(prompt, key.get()));
        } catch (OpenAIServiceException e) {
            throw explained(e);
        }
    }

    /** Chooses here, on the calling thread: the stream itself runs where {@link ProfileContext} isn't set. */
    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        Optional<String> key = signedInKey();
        return key.isPresent()
                ? remote.stream(withKey(prompt, key.get())).onErrorMap(UserKeyChatModel::explainedWherever)
                : local.stream(prompt);
    }

    /** What this person's requests run on: callers shape their requests by it (ShortModelCall). */
    @Override
    public ChatOptions getOptions() {
        return signedInKey().isPresent() ? remote.getOptions() : local.getOptions();
    }

    /** A stream's failure can arrive wrapped, so a refusal is looked for all the way down. */
    private static Throwable explainedWherever(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof OpenAIServiceException refusal) {
                return explained(refusal);
            }
        }
        return failure;
    }

    /** What a refusal means to the person whose key it was; any other failure stays as it is. */
    private static RuntimeException explained(OpenAIServiceException refusal) {
        return switch (refusal.statusCode()) {
            case 401, 403 -> new UserAiServiceProblem("Your AI service refused your key. Check it on your AI Key page.", refusal);
            case 402 -> new UserAiServiceProblem("Your AI service account needs credits or a subscription before it can answer.", refusal);
            case 429 -> new UserAiServiceProblem("Your AI service is limiting your requests right now. Try again in a minute.", refusal);
            default -> refusal;
        };
    }

    private Optional<String> signedInKey() {
        String profile = ProfileContext.get();
        return profile == null ? Optional.empty() : keys.key(profile).filter(key -> !key.isBlank());
    }

    private Prompt withKey(Prompt prompt, String key) {
        Prompt onRemote = onRemoteModel.onRemoteModel(prompt.getOptions() != null ? prompt
                : new Prompt(prompt.getInstructions(), ChatOptions.builder().build()));
        if (!(onRemote.getOptions() instanceof OpenAiChatOptions options)) {
            throw new IllegalStateException("The remote AI service's options can't carry a person's key");
        }
        return new Prompt(onRemote.getInstructions(),
                options.mutate().customHeaders(Map.of("Authorization", "Bearer " + key)).build());
    }
}
