package com.knoden.pim.ai.routing;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import java.util.List;

/**
 * A short side call to the chat model, for the routing steps that run before an answer (sorting a
 * question, finding the answer in what was looked up): deterministic, capped, and without thinking
 * where the backend has it - with it, gemma4:latest took several seconds per question instead of
 * one, for the same result.
 */
final class ShortModelCall {

    private ShortModelCall() {
    }

    /** The model's reply text, or null when it gave none. */
    static String ask(ChatModel chatModel, String system, String user, int maxTokens) {
        ChatResponse response = chatModel.call(new Prompt(
                List.of(new SystemMessage(system), new UserMessage(user)), options(chatModel, maxTokens)));
        return response == null || response.getResult() == null ? null : response.getResult().getOutput().getText();
    }

    private static ChatOptions options(ChatModel chatModel, int maxTokens) {
        ChatOptions defaults = chatModel.getOptions();
        if (defaults instanceof OllamaChatOptions ollama) {
            return ollama.mutate().disableThinking().temperature(0.0).numPredict(maxTokens).build();
        }
        // Elsewhere thinking can't be switched off, and a thinking model spends its reasoning from the
        // same cap: at 120 tokens gemma4 returned no text at all (finish_reason "length", 2026-11-05),
        // as reasoning models at cloud providers do. A model that doesn't think stops long before.
        return defaults == null ? null
                : defaults.mutate().temperature(0.0).maxTokens(Math.max(maxTokens, REMOTE_MIN_TOKENS)).build();
    }

    /** The least a short call may use where thinking can't be turned off. */
    static final int REMOTE_MIN_TOKENS = 1000;
}
