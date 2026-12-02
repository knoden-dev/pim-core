package com.knoden.pim.security;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MovingSecretsTest {

    @Test
    void aStagedTokenIsFoundAgain_byKindAndProfile_whateverTheCase() {
        String alias = MovingSecrets.stagedAlias("im", "Bob", 7);

        assertThat(MovingSecrets.oldAccountId(alias, "im", "bob")).contains(7L);
        assertThat(MovingSecrets.oldAccountId(alias.toUpperCase(), "im", "bob")).contains(7L);
        assertThat(MovingSecrets.oldAccountId(alias, "social", "bob")).isEmpty();
        assertThat(MovingSecrets.oldAccountId(alias, "im", "bobby")).isEmpty();
        assertThat(MovingSecrets.stagedFor(alias, "bob")).isTrue();
        assertThat(MovingSecrets.stagedFor(alias, "bo")).isFalse();
    }

    @Test
    void realTokens_andOtherNames_areNeverStaged() {
        assertThat(MovingSecrets.stagedFor("pim.im.bob.7", "bob")).isFalse();
        assertThat(MovingSecrets.oldAccountId("pim.im.bob.7", "im", "bob")).isEmpty();
        assertThat(MovingSecrets.oldAccountId("pim.moving.im.bob.x", "im", "bob")).isEqualTo(Optional.empty());
    }
}
