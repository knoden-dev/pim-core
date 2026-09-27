package com.knoden.pim.events;

import com.knoden.pim.events.messages.EventMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

/**
 * Service mix-in for sending application messages.
 * Implementations should use @EventListener on specific Message records
 * to receive and process data.
 */
public interface EventService {
    Logger logger = LoggerFactory.getLogger(EventService.class);

    /**
     * Sends the message if the service is active.
     */
    default void send(EventMessage message) {
        if (!isActive()) {
            logger.trace("Service {} is disabled. Message dropped: {}", getId(), message.getClass().getSimpleName());
            return;
        }
        try {
            getApplicationEventPublisher().publishEvent(message);
        } catch (Exception e) {
            logger.error("Error broadcasting from {}: {}", getId(), e.getMessage());
        }
    }

    /**
     * Checks 'pim.[module].enabled' in application.properties.
     */
    default boolean isActive() {
        if (getEnvironment() == null) return true;

        String id = getId();
        boolean active = getEnvironment().getProperty("pim." + id + ".active", Boolean.class, true);

        if (!active) {
            logger.warn("Service [{}] is NOT active. Messages will be ignored. (Checked property: pim.{}.active)", id, id);
        }
        return active;
    }

    /**
     * Derive module name from package (e.g., com.knoden.pim.storage -> "storage").
     */
    default String getId() {
        String pkg = this.getClass().getPackageName();
        return pkg.substring(pkg.lastIndexOf('.') + 1).toLowerCase();
    }

    ApplicationEventPublisher getApplicationEventPublisher();
    Environment getEnvironment();

}