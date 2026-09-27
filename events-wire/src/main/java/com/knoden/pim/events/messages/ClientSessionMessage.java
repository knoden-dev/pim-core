package com.knoden.pim.events.messages;

/**
 * Remote-mode client lifecycle on the event bus. Local mode has its own moment for "the user just
 * arrived" ({@code ApplicationStartedEvent}); a Remote user arrives whenever their client connects,
 * long after the server started, so modules that greet the user at launch (e.g. the household
 * module's pending-invitation line) also listen here.
 * <p>
 * Published by engine with the connecting profile bound in {@code ProfileContext}, exactly as for
 * a command from that client - so {@code CurrentProfile} resolves to them, and anything narrated
 * in response is delivered to that client alone.
 */
public sealed interface ClientSessionMessage extends EventMessage permits ClientSessionMessage.Started {

    /** A client has connected and is now listening for its events - anything sent from here on
     * reaches it. */
    record Started() implements ClientSessionMessage {}
}
