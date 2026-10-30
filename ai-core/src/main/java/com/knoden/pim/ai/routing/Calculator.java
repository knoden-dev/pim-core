package com.knoden.pim.ai.routing;

import java.util.Optional;

/**
 * Works a math question out exactly before it is answered, so the reply gives a computed value
 * rather than the model's own arithmetic (see DefaultAiOrchestrationService).
 */
public interface Calculator {

    /**
     * The question's calculation, given the user's previous question (null for the first) to resolve
     * a follow-up. Empty when it isn't arithmetic on what the question gives (today's date, the time
     * somewhere) or couldn't be worked out: the turn is then answered as before.
     */
    Optional<Calculation> calculate(String question, String previousQuestion);
}
