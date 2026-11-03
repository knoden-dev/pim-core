package com.knoden.pim.workspaces;

/**
 * Stops a start whose pimi update couldn't migrate its tables, after {@link PimiMigrations} has set
 * the update aside: the next start loads the older build. An edition may start again at once (PIM
 * Desktop does, once) and tell the person {@link #getMessage()}, which is written for them.
 */
public class PimiUpdateSetAsideException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final String pimiId;

    public PimiUpdateSetAsideException(WorkspaceLoadResult.InstalledUpdate update, Throwable cause) {
        super(update.name() + " " + update.version() + " couldn't update its data, so the update was set aside; "
                + update.name() + " " + update.fallbackVersion() + " opens instead.",
                cause);
        this.pimiId = update.id();
    }

    public String pimiId() {
        return pimiId;
    }
}
