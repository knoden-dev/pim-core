package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ModelChoiceWeigherTest {

    private static final String JOB = "I miss working with books, but the pay cut scares me.\nHarbor Books: 52,000 a year.";

    private static String reply(String wish, String worry, String stop, String change, String stay) {
        return "WISH: " + wish + "\nWORRY: " + worry + "\nSTOP: " + stop + "\nCHANGE: " + change + "\nSTAY: " + stay;
    }

    @Test
    void aWishAndAWorryInTheUsersWords_isACloseCall() {
        assertThat(ModelChoiceWeigher.parse(reply("\"I miss working with books\"", "The pay cut scares me.", "none",
                "take the Harbor Books job", "stay at Northwind"), JOB))
                .contains(new WeighedChoice(null, "I miss working with books", "The pay cut scares me.",
                        "take the Harbor Books job", "stay at Northwind"));
    }

    @Test
    void oneSideOnly_orWordsThatArentSaved_orNoOptions_isNot() {
        String books = "I miss working with books";
        String cut = "the pay cut scares me";
        assertThat(ModelChoiceWeigher.parse(reply(books, "none", "none", "take it", "stay"), JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse(reply("none", cut, "none", "take it", "stay"), JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse(reply("I love the shop", cut, "none", "take it", "stay"), JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse(reply(books, books, "none", "take it", "stay"), JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse(reply(books, cut, "none", "none", "stay"), JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse(reply(books, cut, "none", "take it", "Take it."), JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse("It depends.", JOB)).isEmpty();
        assertThat(ModelChoiceWeigher.parse(null, JOB)).isEmpty();
    }

    @Test
    void somethingThatRulesItOut_settlesIt_aQuestionOfTheUsersDoesNot() {
        String saved = "I'd love to go up there again. The knee worries me. Physio says no hiking until January 15. Who drives?";
        assertThat(ModelChoiceWeigher.parse(reply("I'd love to go up there again", "The knee worries me",
                "Physio says no hiking until January 15.", "go on the hike", "skip the hike"), saved))
                .contains(new WeighedChoice("Physio says no hiking until January 15.", null, null, null, null));
        assertThat(ModelChoiceWeigher.parse(reply("I'd love to go up there again", "The knee worries me",
                "Who drives?", "go on the hike", "skip the hike"), saved))
                .hasValueSatisfying(choice -> assertThat(choice.close()).isTrue());
        // Nor does a date to answer by, which gemma4 gave for the job (live, 2026-12-25).
        for (String date : List.of("Answer by 15 January", "I need to know by 15 January", "15 January")) {
            assertThat(ModelChoiceWeigher.parse("DATE: 15 January\n" + reply("I miss books", "The pay scares me",
                    date, "take the job", "stay"), "I miss books. The pay scares me. " + date + "."))
                    .hasValueSatisfying(choice -> assertThat(choice.close()).as(date).isTrue());
        }
        // Words that aren't saved rule nothing out.
        assertThat(ModelChoiceWeigher.parse(reply("none", "none", "The doctor forbids it", "go", "stay"), saved)).isEmpty();
    }

    @Test
    void nothingSaved_asksNoModel_andAFailedCallIsNoCloseCall() {
        ChatModel model = mock(ChatModel.class);
        assertThat(new ModelChoiceWeigher(model).weigh("should I go?", List.of())).isEmpty();
        verifyNoInteractions(model);
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("down"));
        assertThat(new ModelChoiceWeigher(model).weigh("should I go?", List.of(JOB))).isEmpty();
    }
}
