package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AskedPeopleTest {

    @Test
    void aNamedPerson_isFound_howeverTheyAreWritten() {
        assertThat(AskedPeople.in("What do I email Marta about?")).containsExactly("marta");
        assertThat(AskedPeople.in("what's going on with marta lindström")).containsExactly("marta", "lindstrom");
        assertThat(AskedPeople.in("When is Marta's extension due?")).containsExactly("marta", "extension", "due");
        assertThat(AskedPeople.in("Did marta@example.org answer?")).containsExactly("marta@example.org");
    }

    @Test
    void everydayWords_areNotTakenForNames() {
        assertThat(AskedPeople.in("What will I do tomorrow?")).isEmpty();
        assertThat(AskedPeople.in("Who did I email last week?")).isEmpty();
        assertThat(AskedPeople.in("")).isEmpty();
        assertThat(AskedPeople.in(null)).isEmpty();
    }

    @Test
    void whoWorksSomewhere_isAskedOfTheUsersOwnPeople() {
        for (String question : new String[] {"Who works at Lakeside?", "so who else works for Harbor Books", "Does anyone work at Northwind?"}) {
            assertThat(AskedPeople.asksWhoWorksThere(question)).as(question).isTrue();
        }
        for (String question : new String[] {"Who is the CEO of Northwind?", "Who won at Lakeside?", "Who founded Microsoft?",
                "How does heat pump work in winter?", "Who works at Lakeside and what is the history of the town of Lakeside, Ohio?", "", null}) {
            assertThat(AskedPeople.asksWhoWorksThere(question)).as(question).isFalse();
        }
    }
}
