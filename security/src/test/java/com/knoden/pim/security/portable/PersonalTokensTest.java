package com.knoden.pim.security.portable;

import com.knoden.pim.security.MovingSecrets;
import com.knoden.pim.security.key.KeyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PersonalTokensTest {

    private final KeyService keys = mock(KeyService.class);
    /** Names in lower case, as the real key store lists them. */
    private final Map<String, String> stored = new HashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        when(keys.listKeys()).thenAnswer(i -> Set.copyOf(stored.keySet()));
        when(keys.getSecret(anyString())).thenAnswer(i -> stored.get(i.<String>getArgument(0).toLowerCase()));
        doAnswer(i -> stored.put(i.<String>getArgument(0).toLowerCase(), i.getArgument(1))).when(keys).storeSecret(anyString(), anyString());
        doAnswer(i -> stored.remove(i.<String>getArgument(0).toLowerCase())).when(keys).deleteKey(anyString());
        stored.put("pim.im.sam.3", "sam-im");
        stored.put("pim.social.sam.4", "sam-social");
        stored.put("pim.im.samantha.3", "samanthas");
        stored.put("pim.im.sam.x.5", "not an account id");
        stored.put("pim.ai.user-key.sam", "sam-ai");
    }

    @Test
    void onlyThePersonsOwnTokens_goOut() {
        assertThat(PersonalTokens.of(keys, "sam")).containsExactlyInAnyOrder(
                new PersonalSecret("im", 3L, "sam-im"), new PersonalSecret("social", 4L, "sam-social"));
    }

    @Test
    void comingIn_aTokenIsStaged_andWhatNothingTookIsDropped() {
        PersonalTokens.stage(keys, "bob", new PersonalSecret("im", 3L, "bob-im"));
        assertThat(stored).containsEntry(MovingSecrets.stagedAlias("im", "bob", 3), "bob-im");

        PersonalTokens.dropStaged(keys, "bob");

        assertThat(stored).doesNotContainKey(MovingSecrets.stagedAlias("im", "bob", 3));
        assertThatThrownBy(() -> PersonalTokens.stage(keys, "bob", new PersonalSecret("ai-key", null, "k")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void replacing_dropsThePersonsTokens_andNobodyElses() {
        PersonalTokens.dropAll(keys, "sam");

        assertThat(stored).containsOnlyKeys("pim.im.samantha.3", "pim.im.sam.x.5", "pim.ai.user-key.sam");
    }
}
