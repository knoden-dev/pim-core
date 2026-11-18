package com.knoden.pim.security.backup;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class RecoveryKeyTest {

    @Test
    void itIsEightGroupsOfFour_andReadsBackAsTheSameKey() {
        RecoveryKey key = RecoveryKey.generate();
        String shown = key.formatted();
        assertThat(shown).matches("([0-9A-HJKMNP-TV-Z]{4}-){7}[0-9A-HJKMNP-TV-Z]{4}");
        assertThat(RecoveryKey.parse(shown)).get().satisfies(read -> assertThat(read.id()).isEqualTo(key.id()));
        assertThat(RecoveryKey.parse(shown).orElseThrow().formatted()).isEqualTo(shown);
    }

    @Test
    void caseSpacesAndLookalikes_dontMatter() {
        RecoveryKey key = RecoveryKey.generate();
        String typed = key.formatted().toLowerCase(Locale.ROOT).replace("-", " ").replace('0', 'o').replace('1', 'l');
        assertThat(RecoveryKey.parse(typed)).get().satisfies(read -> assertThat(read.id()).isEqualTo(key.id()));
    }

    @Test
    void aMistypedKey_isCaughtByItsCheck() {
        String shown = RecoveryKey.generate().formatted();
        char first = shown.charAt(0);
        String typo = (first == 'A' ? 'B' : 'A') + shown.substring(1);
        assertThat(RecoveryKey.parse(typo)).isEmpty();
        assertThat(RecoveryKey.parse(shown.substring(0, shown.length() - 1))).isEmpty();
        assertThat(RecoveryKey.parse("")).isEmpty();
        assertThat(RecoveryKey.parse(null)).isEmpty();
    }

    @Test
    void itNeverPrintsItself() {
        RecoveryKey key = RecoveryKey.generate();
        assertThat(key.toString()).doesNotContain(key.formatted());
    }
}
