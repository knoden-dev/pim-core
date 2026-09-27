package com.knoden.pim.events;

import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.messages.UiMessage;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

@Slf4j
@Getter
public abstract class BaseEventService implements EventService{
    private final ApplicationEventPublisher applicationEventPublisher;
    private final Environment environment;

    public BaseEventService(ApplicationEventPublisher applicationEventPublisher, Environment environment) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.environment = environment;
    }

    /**
     * Narrates what this module is doing right now - see CLAUDE.md's "PIM's Voice" section for
     * how to write {@code text}. Not a reply to any specific request (no conversationId/
     * correlationId), so it's safe to call from anywhere a Messenger does user-visible work.
     */
    protected void narrate(String moduleId, String text) {
        log.debug("[{}] narrate: {}", moduleId, text);
        applicationEventPublisher.publishEvent(new UiMessage.Activity(moduleId, text));
    }

    /**
     * Validate-then-forward template - the shared shape of every AI-originated request handler
     * that applies a Worker's validation before forwarding a command to storage: reject with a
     * narrated fallback event on failure, narrate + forward on success. Used across the journal,
     * plan, and records genres, so it lives here on the common base rather than being copied
     * onto each genre's own base EventService.
     */
    protected void validateAndForward(UUID correlationId,
                                      Supplier<String> validate,
                                      String failurePrefix,
                                      Function<UUID, EventMessage> onFailure,
                                      String successNarration,
                                      Supplier<EventMessage> onSuccess) {
        if (!isActive()) return;
        String rejection = validate.get();
        if (rejection != null) {
            log.warn("Rejected {} request {}: {}", getId(), correlationId, rejection);
            narrate(getId(), failurePrefix + rejection);
            send(onFailure.apply(correlationId));
            return;
        }
        narrate(getId(), successNarration);
        send(onSuccess.get());
    }
}
