package com.knoden.pim.events;

import java.util.Set;

/**
 * A Messenger that handles one or more slash commands off the shared
 * {@link com.knoden.pim.events.messages.SystemMessage.SystemCommandRequest} fan-out. Declaring them
 * here is what stops {@code engine.system}'s "Unknown command" fallback from replying on top of
 * this Messenger's own reply: the fallback asks every active owner whether it claims a command's
 * leading token before deciding nobody does.
 * <p>
 * Replaces a hand-maintained list of every app's commands inside the engine, which silently
 * drifted stale each time an app added a command (live-caught three times, most recently
 * 2026-09-24). Declare the set right next to the handler that matches it, so a new command and
 * its claim change together. An inactive or unloaded app's commands are no longer claimed at all -
 * the user gets an honest "Unknown command" instead of silence.
 */
public interface SlashCommandOwner extends EventService {

    /** The lowercase leading tokens this Messenger handles, e.g. {@code "/set-budget"} for
     * {@code "/set-budget Groceries 300"}. Shared tokens (e.g. {@code "/show"}, which several apps
     * disambiguate by a trailing keyword) may be claimed by more than one owner. */
    Set<String> ownedSlashCommands();
}
