package com.knoden.pim.ai.routing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AskedMessagesTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "what did albert im me?", "What did Albert IM me yesterday?", "what did albert text me", "did Marta message me?",
            "what did Paris tell me about the trip?", "what did Marta and Bo email us?", "who texted me today?",
            "what was it Albert IM'd me?", "what Albert IM’d me", "Victoria messaged me something, what was it?",
            "what did I text Marta?", "did I ever tell Jordan about the lease?", "have I texted Bo back?", "I just texted Bo, what did I say?",
            "any new texts?", "any unread messages from Marta?", "what's the latest text from Chelsea?", "show the last IM from Albert",
            "summarize the text messages with Austin", "what did Florence ask me to bring?", "has Albert answered me?",
            "albert sent me an im. what did he say?", "Marta sent me a long text, summarize it"})
    void whatSomeoneWroteOrToldTheUser_orTheUserThem(String question) {
        assertThat(AskedMessages.asksWhatWasWritten(question)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "who was Albert Einstein?", "tell me about Lisbon", "im going to Paris, what should I see?", "im tired, what helps?",
            "what did Einstein tell us about time?", "what did Einstein say about God?", "did Shakespeare write Macbeth?",
            "who sent the first text message?", "what did Samuel Morse's first telegraph message say?", "text me a joke",
            "what is the latest news from Ireland?", "how do I text someone in Spain?", "who won the last election?",
            "what is the last text of the Old Testament?", "can you tell me who wrote Dracula?", "did Darwin ever meet Lincoln?",
            "how did the Romans send messages?", "write me a poem", "what does DM stand for?"})
    void aWorldQuestion_orAnOrderToPim_isNot(String question) {
        assertThat(AskedMessages.asksWhatWasWritten(question)).isFalse();
    }
}
