package com.knoden.pim.ai.agent;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A chat model that answers from a script, one step per call, and keeps every prompt it got, so
 * agent tests can say exactly what the model does and check what it was shown. Running out of
 * script fails the test rather than inventing an answer.
 */
final class ScriptedChatModel implements ChatModel {

    private final Deque<AssistantMessage> script = new ArrayDeque<>();
    private final List<Prompt> prompts = new ArrayList<>();

    /** Next, the model answers with this text. */
    ScriptedChatModel answers(String text) {
        script.add(new AssistantMessage(text));
        return this;
    }

    /** Next, the model asks for these tool calls (one round). */
    ScriptedChatModel callsTools(ToolCall... calls) {
        script.add(AssistantMessage.builder().content("").toolCalls(List.of(calls)).build());
        return this;
    }

    static ToolCall call(String id, String tool, String arguments) {
        return new ToolCall(id, "function", tool, arguments);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        if (script.isEmpty()) throw new AssertionError("The model was called more often than scripted: " + prompt);
        return new ChatResponse(List.of(new Generation(script.poll())));
    }

    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }

    List<Prompt> prompts() {
        return prompts;
    }

    boolean finished() {
        return script.isEmpty();
    }
}
