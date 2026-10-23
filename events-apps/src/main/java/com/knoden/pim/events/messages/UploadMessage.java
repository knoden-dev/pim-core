package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * A remote client's way to hand a server a file for a form's file field: a path on the client's
 * disk means nothing to the server. The client asks for a ticket over its signed-in connection,
 * sends the file's bytes with that ticket to the server's upload endpoint (an edition's own), and
 * puts the name the endpoint answers with in the field. The ticket stands in for the client's
 * credentials, which it doesn't keep after signing in.
 * <p>
 * Only the request is a {@code ClientRequest}; the edition that serves uploads issues each ticket
 * for the profile the connection signed in as, once, for a short time.
 */
public sealed interface UploadMessage extends EventMessage
        permits UploadMessage.TicketRequested, UploadMessage.TicketIssued {

    // client -> server: "I'm about to upload a file"
    record TicketRequested(UUID correlationId) implements UploadMessage, ClientRequest {}

    /**
     * server -> client: the ticket for one upload, or {@code ticket} null with {@code refusal}
     * (written for the user) when this server takes no uploads.
     */
    record TicketIssued(UUID correlationId, String ticket, String refusal) implements UploadMessage {}
}
