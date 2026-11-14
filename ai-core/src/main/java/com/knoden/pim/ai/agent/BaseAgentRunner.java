package com.knoden.pim.ai.agent;

import com.knoden.pim.profile.CurrentProfile;
import org.springframework.ai.chat.model.ChatModel;

/** What every agent runner works with: the chat model in use and the signed-in profile. */
public abstract class BaseAgentRunner implements AgentRunner {

    protected final ChatModel chatModel;
    protected final CurrentProfile currentProfile;

    protected BaseAgentRunner(ChatModel chatModel, CurrentProfile currentProfile) {
        this.chatModel = chatModel;
        this.currentProfile = currentProfile;
    }

    /** The signed-in profile; there is no default user to fall back on. */
    protected String requireProfile() {
        return currentProfile.boundProfileId()
                .filter(id -> !id.isBlank())
                .orElseThrow(() -> new IllegalStateException("An agent runs only for a signed-in profile"));
    }
}
