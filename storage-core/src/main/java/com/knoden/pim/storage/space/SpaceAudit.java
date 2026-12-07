package com.knoden.pim.storage.space;

import com.knoden.pim.events.SpaceAuditObserver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Hands each space change or refusal to every {@link SpaceAuditObserver} the edition has (pim-server's
 * audit log), in the caller's transaction where there is one. An observer that throws makes the change
 * fail with it. Without observers (an edition with no audit log) nothing is recorded.
 */
@Component
public class SpaceAudit {

    private final ObjectProvider<SpaceAuditObserver> observers;

    public SpaceAudit(ObjectProvider<SpaceAuditObserver> observers) {
        this.observers = observers;
    }

    public void record(SpaceAuditObserver.Action action, String actor, UUID spaceId, String subject, String rejection,
                       String detail) {
        boolean applied = rejection == null;
        String text = applied ? detail : detail == null ? rejection : detail + "; " + rejection;
        SpaceAuditObserver.Entry entry = new SpaceAuditObserver.Entry(action, actor, spaceId, subject, applied, text);
        observers.orderedStream().forEach(o -> o.recorded(entry));
    }
}
