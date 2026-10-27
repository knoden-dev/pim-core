package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.ThinkOption;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModelQuestionSorterTest {

    @Test
    void parse_aWorldQuestion_keepsItsLookup() {
        assertThat(ModelQuestionSorter.parse("type: world\nsubject: Seaford, Delaware\nlookup: Seaford, Delaware county"))
                .contains(new SortedQuestion(QuestionKind.WORLD, "Seaford, Delaware", "Seaford, Delaware county"));
    }

    @Test
    void parse_toleratesQuotesBoldAndCase() {
        assertThat(ModelQuestionSorter.parse("**Type:** Route\n**Lookup:** \"distance between Seaford and Dover\"."))
                .contains(new SortedQuestion(QuestionKind.ROUTE, null, "distance between Seaford and Dover"));
    }

    @Test
    void parse_otherKindsHaveNoLookup() {
        assertThat(ModelQuestionSorter.parse("type: personal\nsubject: my dog\nlookup: my dog's breed"))
                .contains(new SortedQuestion(QuestionKind.PERSONAL, null, null));
        assertThat(ModelQuestionSorter.parse("type: world\nsubject: none\nlookup: none"))
                .contains(new SortedQuestion(QuestionKind.WORLD, null, null));
    }

    @Test
    void parse_anUnknownTypeOrNoAnswer_isUnsorted() {
        assertThat(ModelQuestionSorter.parse("type: fact\nlookup: x")).isEmpty();
        assertThat(ModelQuestionSorter.parse("I think this is about geography.")).isEmpty();
        assertThat(ModelQuestionSorter.parse(null)).isEmpty();
    }

    @Test
    void sort_sendsThePreviousQuestion_withThinkingOff() {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(OllamaChatOptions.builder().model("gemma4:latest").build());
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(new AssistantMessage("type: world\nsubject: Seaford, Delaware\nlookup: Seaford, Delaware county")))));

        Optional<SortedQuestion> sorted = new ModelQuestionSorter(model).sort("which county is it in?", "seaford delaware");

        assertThat(sorted).contains(new SortedQuestion(QuestionKind.WORLD, "Seaford, Delaware", "Seaford, Delaware county"));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(model).call(prompt.capture());
        assertThat(prompt.getValue().getUserMessage().getText())
                .isEqualTo("Previous question: seaford delaware\nQuestion: which county is it in?");
        OllamaChatOptions options = (OllamaChatOptions) prompt.getValue().getOptions();
        assertThat(options.getThinkOption()).isEqualTo(ThinkOption.ThinkBoolean.DISABLED);
        assertThat(options.getModel()).isEqualTo("gemma4:latest");
    }

    @Test
    void sort_aFailingModel_leavesTheQuestionUnsorted() {
        ChatModel model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("Ollama is down"));

        assertThat(new ModelQuestionSorter(model).sort("hi", null)).isEmpty();
    }
}
