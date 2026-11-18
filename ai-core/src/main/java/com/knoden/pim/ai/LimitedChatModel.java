package com.knoden.pim.ai;

import com.knoden.pim.profile.ProfileContext;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * The application's chat model within today's AI limits ({@link AiUsageCounter}): every request
 * counts, whatever answers it (the local model, a shared remote key or a person's own key), and
 * one over the limit fails with a message for the person before it reaches the model. Outermost,
 * so one request counts once, however many tool rounds the model takes inside it.
 * <p>
 * The person comes from {@link ProfileContext}, never {@code CurrentProfile}, which falls back to
 * the application's profile and would count someone else. It's read on the calling thread: a
 * stream runs elsewhere, so it's counted when it's asked for.
 */
public class LimitedChatModel implements ChatModel {

    private final ChatModel delegate;
    private final AiUsageCounter counter;

    public LimitedChatModel(ChatModel delegate, AiUsageCounter counter) {
        this.delegate = delegate;
        this.counter = counter;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        counter.take(ProfileContext.get());
        return delegate.call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        counter.take(ProfileContext.get());
        return delegate.stream(prompt);
    }

    @Override
    public ChatOptions getOptions() {
        return delegate.getOptions();
    }

    /** The model within the limits, for tests that check which backend was chosen. */
    ChatModel delegate() {
        return delegate;
    }
}
