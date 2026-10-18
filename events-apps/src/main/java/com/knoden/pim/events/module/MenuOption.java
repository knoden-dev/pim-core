package com.knoden.pim.events.module;

import java.util.List;

/**
 * One entry in a context's popup menu - an alternative to typing a `/` command. {@code command}
 * is nullable: null means no real slash command exists for this option yet, so a click falls back
 * to submitting {@code label} as free text into the conversational path (today's behavior,
 * unchanged). Non-null means the literal string sent on click, exactly as if the user had typed it
 * - the UI layer routes a startsWith("/") string to a real SystemMessage.SystemCommandRequest.
 * An "Add ..." option names the command its app answers with a {@code FormDialog}, the same one
 * the app's page button sends - one form, opened through the app's handler.
 * <p>
 * {@code children}: non-empty for a parent option that renders as a one-level submenu instead of
 * being directly actionable itself (e.g. Mail's "Accounts" -&gt; Scan, configured account names, see
 * {@code ContextHandler#getOptionSubmenus()}). A child is a full {@code MenuOption} in its own
 * right (command resolves exactly like a top-level option), but never carries further
 * children of its own - the UI layer doesn't recurse past one level.
 */
public record MenuOption(String label, String command, List<MenuOption> children) {

    public MenuOption(String label, String command) {
        this(label, command, List.of());
    }
}
