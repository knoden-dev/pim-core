package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * Wire contract for slash commands (/reload, /restart-daemons, /status, /reset, /filter, /export,
 * /stats, /save, ...) typed into the same free-text input every app already uses. Deliberately separate
 * from ConversationMessage: these bypass the normal AI/conversation routing entirely (see
 * JavaFxUiService#handleAction).
 * <p>
 * Multiple Messengers listen to this same event and fan out by self-filtering on the command
 * literal - the same pattern ConversationMessage.ConversationSubmit already uses across every
 * journal app, just discriminated by command prefix instead of a moduleContext field (there's no
 * moduleContext field here since a slash command isn't scoped to whatever app happens to be open).
 * engine.system.BaseSystemEventService owns /reload, /restart-daemons, /status plus the "unknown
 * command" fallback for anything no module recognizes; every app Messenger that listens here
 * (Mail's /reset, Finance's /set-budget, ...) declares its own commands via
 * {@link com.knoden.pim.events.SlashCommandOwner}, which is how the fallback knows to stay quiet.
 * Each listener ignores (publishes nothing) commands it doesn't own, deferring to whichever
 * Messenger does - see DefaultSystemOperationsService's Optional&lt;SystemCommandResult&gt; return
 * for exactly how that deferral works. The reply always
 * travels back over the existing UiMessage.Response wire type, the same as every other module's
 * reply.
 * <p>
 * <b>Not client-sendable</b> (unlike upstream PIM, where it implements {@code ClientRequest}): a
 * remote client could otherwise run {@code /reload} and {@code /restart-daemons} on a shared server.
 * It travels only inside one process, from a Local-mode UI to its own embedded engine. A server
 * edition that wants operator commands over the wire needs an administrator-only request type of its
 * own.
 */
public sealed interface SystemMessage extends EventMessage permits SystemMessage.SystemCommandRequest {

    /** {@code command} is the raw trimmed literal the user typed, e.g. "/status". */
    record SystemCommandRequest(UUID conversationId, String command) implements SystemMessage {}
}
