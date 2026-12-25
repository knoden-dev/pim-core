package com.knoden.pim.ai.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AskedVerdictTest {

    @ParameterizedTest
    @ValueSource(strings = {"Should I go on Sam's New Year hike?", "Am I taking on too much next week?",
            "can i afford a 900 dollar trip in January?", "Is it worth renewing the lease?", "Is that a good idea?",
            "Ana wants two more days. Should I say yes?", "Do you think I should call Victor?",
            "is it too late to answer Elena?", "So should we move the meeting?", "Do I need to go on Tuesday?"})
    void aQuestionForAVerdict(String question) {
        assertThat(AskedVerdict.in(question)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"What should I do first tomorrow?", "What do I have next week?", "Who should I call about the budget?",
            "When is my dentist appointment?", "Draft an email to Victor", "What did Ana say I should bring?",
            "Can I see my tasks?", "Am I free on Tuesday?", "How much did I spend?", "What should I cook for dinner tonight?"})
    void anyOtherQuestion(String question) {
        assertThat(AskedVerdict.in(question)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Should I go on Sam's New Year hike?", "Is it worth renewing the lease?", "Is that a good idea?"})
    void aVerdictOnAChoice(String question) {
        assertThat(AskedVerdict.onAChoice(question)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Am I taking on too much next week?", "Can I afford a 900 dollar trip in January?",
            "Do I need to go on Tuesday?", "What should I do first tomorrow?"})
    void howThingsAre_orNoVerdict_isNoChoice(String question) {
        assertThat(AskedVerdict.onAChoice(question)).isFalse();
    }
}
