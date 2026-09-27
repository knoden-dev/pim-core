package com.knoden.pim.apps;

import org.springframework.stereotype.Component;

/**
 * Fallback for deployments with no STOMP server infrastructure at all - a Remote-mode client
 * (client-launcher module) has no other clients to broadcast to (it isn't a server), so it never
 * gets engine's real DefaultClientSessionBroadcaster (com.knoden.pim.engine.bridge) on its
 * classpath in the first place - in that deployment this is the only ClientSessionBroadcaster
 * candidate at all. In engine's all-in-one deployment, both this and the real implementation are
 * on the classpath; DefaultClientSessionBroadcaster is marked @Primary there so Spring picks it
 * deterministically, rather than relying on @ConditionalOnMissingBean's component-scan-order
 * sensitivity across two plain @Component classes.
 */
@Component
public class NoOpClientSessionBroadcaster extends BaseClientSessionBroadcaster {

    @Override
    protected void doSendToUser(String profileId, Object event) {
        // No other clients to broadcast to from here - see class Javadoc.
    }
}
