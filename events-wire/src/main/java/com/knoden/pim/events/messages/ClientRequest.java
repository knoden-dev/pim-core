package com.knoden.pim.events.messages;

/**
 * Marks the EventMessage records a client may send - over STOMP, or indirectly through the REST
 * API - which in the headless edition are only the AI conversation requests (submit, clear, close,
 * save). Never an internal command a Messenger emits after validating one (e.g. a storage-level
 * save action) or a server-side fact (e.g. ClientSessionMessage.Started).
 * <p>
 * Enforced structurally: the server's StompCommandBridge takes a ClientRequest, not an EventMessage,
 * so Jackson refuses any other "@type" before a record is even constructed. Adding a type a client
 * genuinely sends means implementing this on that record, nothing else - and it's a decision worth
 * making deliberately, since whatever implements it is reachable by anyone who can open a session.
 */
public interface ClientRequest extends EventMessage {
}
