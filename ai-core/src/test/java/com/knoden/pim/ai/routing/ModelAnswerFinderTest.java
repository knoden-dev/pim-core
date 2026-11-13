package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModelAnswerFinderTest {

    private static final List<SourcePassage> MILFORD = List.of(
            new SourcePassage("Wikipedia: Milford, Delaware", "Milford is a city in Kent and Sussex counties. "
                    + "The population was 11,190 at the 2020 census."),
            new SourcePassage("Wikipedia: Delaware River", "The Delaware River is a major river in the Mid-Atlantic."));

    private static final SortedQuestion ANY = new SortedQuestion(QuestionKind.WORLD, null, null);
    private static final SortedQuestion ABOUT_MILFORD = new SortedQuestion(QuestionKind.WORLD, "Milford, Delaware", "river Milford, Delaware");

    @Test
    void aSentenceCopiedFromAPassage_answers() {
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Delaware]\n"
                + "sentence: The population was 11,190 at the 2020 census.", MILFORD, ANY))
                .isEqualTo(new SourceCheck("Wikipedia: Milford, Delaware", "The population was 11,190 at the 2020 census."));
    }

    // Live, 2026-10-30: asked the population of "Lyon, France", Wikipedia's "Lyon" was thrown away.
    @Test
    void anArticleTitledWithTheNameAlone_namesTheSubject_anotherPlacesDoesNot() {
        var lyon = new SortedQuestion(QuestionKind.WORLD, "Lyon, France", "population of Lyon, France");
        var lyonArticle = new SourcePassage("Wikipedia: Lyon", "Lyon is the third-largest city of France.");
        assertThat(ModelAnswerFinder.titledByTheName(lyonArticle, lyon)).isTrue();
        assertThat(ModelAnswerFinder.titledByTheName(new SourcePassage("Wikidata: Lyon", "country: France"), lyon)).isTrue();
        assertThat(ModelAnswerFinder.titledByTheName(new SourcePassage("Wikipedia: Dover", "Dover is a town in Kent, England."),
                new SortedQuestion(QuestionKind.WORLD, "Dover, Delaware", null))).isFalse();
        assertThat(ModelAnswerFinder.titledByTheName(new SourcePassage("Wikipedia: Milford, Pennsylvania", "Milford, Delaware"),
                ABOUT_MILFORD)).isFalse();
        assertThat(ModelAnswerFinder.titledByTheName(new SourcePassage("Wikipedia: Java", "Java"),
                new SortedQuestion(QuestionKind.WORLD, "Java", null))).isFalse();
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Lyon]\nsentence: The city had 519,127 people in 2023.",
                List.of(new SourcePassage("Wikipedia: Lyon", "The city of France had 519,127 people. The city had 519,127 people in 2023.")),
                lyon).answered()).isTrue();
    }

    // Live, 2026-10-30: asked "Chincoteague", the sorter's "Chincoteague Island" threw the town's article away.
    @Test
    void aPlaceKindTheUserDidNotWrite_isNotRequired_aNameTheSorterAddedIs() {
        var island = new SortedQuestion(QuestionKind.WORLD, "Chincoteague Island", "Chincoteague Island");
        assertThat(ModelAnswerFinder.asAsked(island, "Chincoteague").subject()).isEqualTo("Chincoteague");
        assertThat(ModelAnswerFinder.asAsked(island, "Chincoteague Island").subject()).isEqualTo("Chincoteague Island");
        assertThat(ModelAnswerFinder.asAsked(ABOUT_MILFORD, "what river runs through it?")).isSameAs(ABOUT_MILFORD);
        assertThat(ModelAnswerFinder.asAsked(new SortedQuestion(QuestionKind.WORLD, "Ocean City, Maryland", null),
                "ocean city md").subject()).isEqualTo("Ocean City, Maryland");
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Chincoteague, Virginia]\n"
                        + "sentence: Chincoteague is a town in Accomack County, Virginia.",
                List.of(new SourcePassage("Wikipedia: Chincoteague, Virginia",
                        "Chincoteague is a town in Accomack County, Virginia.")),
                ModelAnswerFinder.asAsked(island, "Chincoteague")).answered()).isTrue();
    }

    // Dry run, 2026-11-11: a question using a word twice failed the whole check, so the reply went out unchecked.
    @Test
    void aQuestionRepeatingAWord_isStillChecked() {
        var telescope = new SortedQuestion(QuestionKind.WORLD, "James Webb Space Telescope",
                "latest news about James Webb Space Telescope this month");
        assertThat(ModelAnswerFinder.asAsked(telescope,
                "What is the latest news about the James Webb Space Telescope this month?")).isSameAs(telescope);
        var island = new SortedQuestion(QuestionKind.WORLD, "Chincoteague Island", null);
        assertThat(ModelAnswerFinder.asAsked(island, "what is the population of the town of Chincoteague?")
                .subject()).isEqualTo("Chincoteague");
    }

    // Live, 2026-10-29: the sorter gave a description as the subject, and the list article's
    // sentence was thrown away for not holding it as a phrase.
    @Test
    void aDescribedSubject_isNamedByMostOfItsWords_aNameStillAsAPhrase() {
        var eclipse = new SortedQuestion(QuestionKind.WORLD, "total solar eclipse visibility in the United States",
                "next total solar eclipse visible in the US");
        assertThat(ModelAnswerFinder.namesTheSubject("List of solar eclipses visible from the United States The next total "
                + "eclipse will be on August 22, 2044.", eclipse)).isTrue();
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: Lunar eclipse A lunar eclipse happens at full moon.", eclipse))
                .isFalse();
    }

    @Test
    void theAnswerWords_areKeptOnlyWhenTheSentenceHoldsThem() {
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Delaware]\n"
                + "sentence: The population was 11,190 at the 2020 census.\nanswer: 11,190", MILFORD, ANY).answer())
                .isEqualTo("11,190");
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Delaware]\n"
                + "sentence: The population was 11,190 at the 2020 census.\nanswer: about 11,000", MILFORD, ANY).answer())
                .isNull();
    }

    @Test
    void aNearCopy_answers_underTheRightPassage_evenWhenTheModelNamesTheWrongOne() {
        assertThat(ModelAnswerFinder.check("source: Wikipedia: Delaware River\n"
                + "sentence: \"The population was 11190 at the 2020 census\"", MILFORD, ANY))
                .isEqualTo(new SourceCheck("Wikipedia: Milford, Delaware", "The population was 11190 at the 2020 census"));
    }

    @Test
    void aSentenceNoPassageHolds_orAChangedNumber_isNotFound() {
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Delaware]\n"
                + "sentence: The Mispillion River runs through Milford.", MILFORD, ANY)).isEqualTo(SourceCheck.NOT_FOUND);
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Delaware]\n"
                + "sentence: The population was 12,190 at the 2020 census.", MILFORD, ANY)).isEqualTo(SourceCheck.NOT_FOUND);
    }

    @Test
    void aSentenceThatNeverNamesTheSubject_isNotFound_evenFromTheSources() {
        // Live: "what river runs through Milford, Delaware?" was answered with the Delaware River.
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Delaware River]\n"
                + "sentence: The Delaware River is a major river in the Mid-Atlantic.", MILFORD, ABOUT_MILFORD))
                .isEqualTo(SourceCheck.NOT_FOUND);
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Delaware]\n"
                + "sentence: The population was 11,190 at the 2020 census.", MILFORD, ABOUT_MILFORD).answered()).isTrue();
        // Same first word, another place: Milford, Pennsylvania doesn't answer about Milford, Delaware.
        assertThat(ModelAnswerFinder.check("source: [Wikipedia: Milford, Pennsylvania]\n"
                + "sentence: Situated near the upper Delaware River, Milford is part of the New York area.",
                List.of(new SourcePassage("Wikipedia: Milford, Pennsylvania",
                        "Situated near the upper Delaware River, Milford is part of the New York area.")),
                ABOUT_MILFORD).answered()).isFalse();
    }

    @Test
    void theSubject_isNamedAsAPhrase_withoutParenthesesOrCompanySuffix_orByEveryNameInTheLookup() {
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: John Ternus He has been the CEO of Apple since 2026.",
                new SortedQuestion(QuestionKind.WORLD, "Apple Inc.", "CEO of Apple"))).isTrue();
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: Java version history Java 27 was released in 2026.",
                new SortedQuestion(QuestionKind.WORLD, "Java (programming language)", null))).isTrue();
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: English Channel It narrows at the Strait of Dover.",
                new SortedQuestion(QuestionKind.ROUTE, null, "distance between Seaford and Dover"))).isFalse();
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: English Channel It narrows at the Strait of Dover.",
                new SortedQuestion(QuestionKind.ROUTE, null, "distance from [previous subject] to Dover"))).isFalse();
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: Kyle Evans Gay She is the lieutenant governor of Delaware.",
                new SortedQuestion(QuestionKind.WORLD, "Lieutenant Governor of Delaware", null))).isTrue();
        // Live: the answer came from "List of governors of Delaware".
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: List of governors of Delaware The current governor is Matt Meyer.",
                new SortedQuestion(QuestionKind.WORLD, "Governor of Delaware", null))).isTrue();
        assertThat(ModelAnswerFinder.namesTheSubject("Wikipedia: List of presidents of the United States Donald Trump is the 47th.",
                new SortedQuestion(QuestionKind.WORLD, "President of the United States", null))).isTrue();
    }

    @Test
    void none_isNotFound() {
        assertThat(ModelAnswerFinder.check("source: NONE\nsentence: NONE.", MILFORD, ANY)).isEqualTo(SourceCheck.NOT_FOUND);
    }

    @Test
    void nothingLookedUp_isNotFound_withoutAskingTheModel() {
        ChatModel model = mock(ChatModel.class);

        assertThat(new ModelAnswerFinder(model).find("what river runs through Milford?",
                new SortedQuestion(QuestionKind.WORLD, "Milford, Delaware", "river Milford, Delaware"), List.of()))
                .contains(SourceCheck.NOT_FOUND);
    }

    @Test
    void aFailingModel_leavesTheAnswerUnchecked() {
        ChatModel model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("down"));

        assertThat(new ModelAnswerFinder(model).find("q", new SortedQuestion(QuestionKind.WORLD, null, "q"), MILFORD)).isEmpty();
    }

    @Test
    void theModelsSentence_isChecked_againstTheSubject() {
        ChatModel model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(
                "source: [Wikipedia: Delaware River]\nsentence: The Delaware River is a major river in the Mid-Atlantic.")))));

        assertThat(new ModelAnswerFinder(model).find("what river runs through Milford?",
                new SortedQuestion(QuestionKind.WORLD, "Milford, Delaware", "river Milford, Delaware"), MILFORD))
                .contains(SourceCheck.NOT_FOUND);
    }
}
