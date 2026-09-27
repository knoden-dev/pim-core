package com.knoden.pim.apps;

/**
 * Pushes an event to whichever STOMP session(s) belong to a given tenant profile - see
 * DefaultClientSessionBroadcaster (engine module, com.knoden.pim.engine.bridge) for the actual
 * SimpMessagingTemplate-backed implementation. Defined here rather than in engine, per CLAUDE.md's
 * Capability Interface pattern: ui depends on this abstraction only, and engine (which owns the
 * websocket infrastructure and already depends on ui) supplies the implementation as a Spring bean
 * in the same ApplicationContext - avoids a ui -> engine dependency, which would be circular.
 * <p>
 * A no-op when no session is subscribed for that profile (e.g. Local mode, where nothing ever
 * connects over STOMP) - safe to call unconditionally alongside the existing in-process JavaFX
 * push, not a replacement for it.
 */
public interface ClientSessionBroadcaster {

    void sendToUser(String profileId, Object event);
}
