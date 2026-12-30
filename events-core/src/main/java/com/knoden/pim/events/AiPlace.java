package com.knoden.pim.events;

import java.util.Optional;

/**
 * Capability interface answering "does what the acting person asks the AI leave their own computer or network?"
 * without the asking module depending on the AI stack, which implements it. An app that puts private details in a
 * question can say so first, or leave out what it need not send.
 * <p>
 * Asked anew each time, never kept: a person can change to their own key, or an administrator the model, while PIM
 * runs. Without an implementation nobody can say, so take it as leaving.
 */
@FunctionalInterface
public interface AiPlace {

    /**
     * The service that answers the acting person's requests now, named for people ("Ollama Cloud", "api.openai.com"),
     * when it is outside; empty when the AI runs on this computer or on a server of their own network.
     */
    Optional<String> outside();
}
