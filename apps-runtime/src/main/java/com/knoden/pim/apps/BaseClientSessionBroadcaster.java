package com.knoden.pim.apps;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public abstract class BaseClientSessionBroadcaster implements ClientSessionBroadcaster {

    @Override
    public final void sendToUser(String profileId, Object event) {
        if (profileId == null || profileId.isBlank()) {
            log.trace("No profile id to address; skipping client-session broadcast for {}", event.getClass().getSimpleName());
            return;
        }
        doSendToUser(profileId, event);
    }

    protected abstract void doSendToUser(String profileId, Object event);
}
