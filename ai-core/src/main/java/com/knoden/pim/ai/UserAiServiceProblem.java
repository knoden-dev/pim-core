package com.knoden.pim.ai;

/**
 * The remote AI service refused a person's own key or account. Its message is written for that
 * person and says nothing of the service's reply, so it can be shown as it is.
 */
class UserAiServiceProblem extends RuntimeException {

    private static final long serialVersionUID = 1L;

    UserAiServiceProblem(String message, Throwable cause) {
        super(message, cause);
    }
}
