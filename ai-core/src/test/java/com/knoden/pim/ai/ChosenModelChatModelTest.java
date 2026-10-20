package com.knoden.pim.ai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChosenModelChatModelTest {

    private final ChatModelChoice choice = new ChatModelChoice("gemma4:latest");
    private final RecordingChatModel delegate = new RecordingChatModel();
    private final ChosenModelChatModel chatModel = new ChosenModelChatModel(delegate, choice);

    @Test
    void untilAnotherIsChosenRequestsKeepTheStartupModel() {
        chatModel.call(new Prompt("hi", OllamaChatOptions.builder().model("gemma4:latest").build()));

        assertThat(delegate.lastModel()).isEqualTo("gemma4:latest");
    }

    @Test
    void aRequestForTheStartupModelOrNoneGetsTheChosenOne() {
        choice.choose("gemma4:e2b");

        chatModel.call(new Prompt("hi", OllamaChatOptions.builder().model("gemma4:latest").temperature(0.3).build()));
        assertThat(delegate.lastModel()).isEqualTo("gemma4:e2b");
        assertThat(delegate.last().getOptions().getTemperature()).isEqualTo(0.3);

        chatModel.call(new Prompt("hi"));
        assertThat(delegate.lastModel()).isEqualTo("gemma4:e2b");
        assertThat(chatModel.getOptions().getModel()).isEqualTo("gemma4:e2b");
    }

    @Test
    void aRequestNamingAnotherModelOnPurposeKeepsIt() {
        choice.choose("gemma4:e2b");

        chatModel.call(new Prompt("hi", OllamaChatOptions.builder().model("gpt-oss:20b").build()));

        assertThat(delegate.lastModel()).isEqualTo("gpt-oss:20b");
    }

    @Test
    void aBlankChoiceIsRefused() {
        assertThatThrownBy(() -> choice.choose(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(choice.current()).isEqualTo("gemma4:latest");
    }

    private static class RecordingChatModel implements ChatModel {

        private final List<Prompt> prompts = new ArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        }

        @Override
        public ChatOptions getOptions() {
            return OllamaChatOptions.builder().model("gemma4:latest").build();
        }

        Prompt last() {
            return prompts.getLast();
        }

        String lastModel() {
            return last().getOptions().getModel();
        }
    }
}
