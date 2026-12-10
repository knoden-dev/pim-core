package com.knoden.pim.ai.vector;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PeopleWordsTest {

    @Test
    void aPerson_isFoundByEachWordOfTheirName_andTheirAddress() {
        assertThat(PeopleWords.of(List.of("Marta Lindström <Marta@Example.org>", "Marta Lindstrom")))
                .containsExactly("marta@example.org", "marta", "lindstrom");
    }

    @Test
    void anAddressWithoutAName_givesItsNameLikeParts() {
        assertThat(PeopleWords.of(List.of("dana.ruiz@acme.example"))).containsExactly("dana.ruiz@acme.example", "dana", "ruiz");
        assertThat(PeopleWords.of(List.of("j7@x.example"))).containsExactly("j7@x.example");
    }

    @Test
    void aMailingListsHundredRecipients_areCut() {
        List<String> many = java.util.stream.IntStream.range(0, 200).mapToObj(i -> "p" + i + "@x.example").toList();
        assertThat(PeopleWords.of(many)).hasSize(PeopleWords.MAX_WORDS);
    }
}
