package com.knoden.pim.storage.portable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Tables whose rows must stay out of every copy of a person's data: an export here, an edition's own
 * backups there. An app says so in its migration, with a comment on the table that begins with
 * {@value #MARK}:
 * <pre>COMMENT ON TABLE shift_note IS 'Not backed up: gone when the shift is over';</pre>
 * In the database, not on the entity, so a backup that runs without the app (or without Java) sees it
 * too. The rows are deleted with the account like any others.
 */
public final class NotBackedUp {

    /** How the comment on such a table begins. */
    public static final String MARK = "Not backed up";

    private NotBackedUp() {
    }

    /** The names, in lower case, of the tables marked in {@code connection}'s database. */
    public static Set<String> tables(Connection connection) throws SQLException {
        Set<String> marked = new TreeSet<>();
        try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null, null, null)) {
            while (tables.next()) {
                String comment = tables.getString("REMARKS");
                if (comment != null && comment.startsWith(MARK)) {
                    marked.add(tables.getString("TABLE_NAME").toLowerCase(Locale.ROOT));
                }
            }
        }
        return marked;
    }
}
