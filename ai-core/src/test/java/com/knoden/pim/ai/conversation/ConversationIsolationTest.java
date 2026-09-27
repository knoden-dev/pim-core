package com.knoden.pim.ai.conversation;

import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Conversation ids are chosen by clients, so a second profile using the same id must reach a
 * separate, empty conversation - never read, extend, persona-switch or clear the first one's.
 * Regression test for a cross-profile leak found in live verification (upstream PIM keyed this
 * state by conversation id alone).
 */
class ConversationIsolationTest {

    private final AtomicReference<String> profile = new AtomicReference<>();
    private final CurrentProfile currentProfile = () -> {
        String id = profile.get();
        if (id == null) throw new IllegalStateException("No authenticated profile");
        return id;
    };
    private final UUID sharedId = UUID.randomUUID();

    @Test
    void anotherProfileCannotReadOrClearTheConversation() {
        DefaultConversationStore store = new DefaultConversationStore(currentProfile);
        as("alice", () -> store.save(sharedId, new UserMessage("alice's secret question")));

        as("bob", () -> {
            assertThat(store.get(sharedId)).isEmpty();
            assertThat(store.exists(sharedId)).isFalse();
            store.delete(sharedId);
            store.clear(sharedId);
        });

        as("alice", () -> assertThat(store.get(sharedId)).extracting(m -> m.getText())
                .containsExactly("alice's secret question"));
    }

    @Test
    void anotherProfileCannotSetOrSeeThePersona() {
        ConversationSkillGate gate = new ConversationSkillGate(currentProfile);
        as("alice", () -> gate.trySetPersona(sharedId, "/persona a historian"));

        as("bob", () -> {
            assertThat(gate.resolvePersona(sharedId)).isEmpty();
            gate.clear(sharedId);
        });

        as("alice", () -> assertThat(gate.resolvePersona(sharedId)).contains("a historian"));
    }

    @Test
    void withNoAuthenticatedProfileNothingIsReadOrWritten() {
        DefaultConversationStore store = new DefaultConversationStore(currentProfile);

        assertThatThrownBy(() -> store.save(sharedId, new UserMessage("hi"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.get(sharedId)).isInstanceOf(IllegalStateException.class);
    }

    private void as(String profileId, Runnable work) {
        profile.set(profileId);
        try {
            work.run();
        } finally {
            profile.set(null);
        }
    }
}
