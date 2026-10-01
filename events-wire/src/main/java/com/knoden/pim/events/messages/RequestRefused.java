package com.knoden.pim.events.messages;

/**
 * Broadcast by a module that refused a request for a security reason - typically a remote user
 * asking for something only the local user may do (naming a file on the server's disk). The server
 * edge audits it as a denial, for the profile bound to the request; a desktop has nothing to do
 * with it. Never a {@link ClientRequest}: a client can't send it.
 *
 * @param module the refusing module's id (e.g. "documents")
 * @param reason short and non-sensitive - never the request's content, which goes into an audit
 *               entry otherwise (no paths, no text the user typed)
 */
public record RequestRefused(String module, String reason) implements EventMessage {}
