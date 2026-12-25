package com.knoden.pim.ai.orchestration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class StandInTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "Based on my training data, the mayor of Dover is [Mayor's Name], and this may be out of date.",
            "The mayor is **[Name]**.",
            "The mayor is [insert name here].",
            "It opened in [year].",
            "The number is [phone number]."})
    void aBlankWhereTheAnswerBelongs(String response) {
        assertThat(StandIn.leftIn(response, "Who is the mayor of Dover?")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Dover is the capital of Delaware [Wikipedia: Dover, Delaware].",
            "It was founded in 1683 [1].",
            "See [the full name](https://example.org).",
            "The list [1, 2, 3] has three numbers.",
            "I couldn't look that up just now."})
    void notABlank(String response) {
        assertThat(StandIn.leftIn(response, "Who is the mayor of Dover?")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Write a letter to the mayor of Dover", "What does a resignation email look like?"})
    void blanksToFillInAreRightInSomethingWritten(String question) {
        assertThat(StandIn.leftIn("Dear [Mayor's Name],", question)).isFalse();
    }
}
