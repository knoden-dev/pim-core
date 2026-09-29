package com.knoden.pim.workspaces;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfoService;

import javax.sql.DataSource;
import java.util.List;
import java.util.Locale;

/**
 * Runs each loaded pimi's own database migrations, so installing a pimi brings its tables with it
 * and no application has to know any app's schema.
 * <p>
 * A pimi keeps its Flyway scripts at {@code db/pimi/<pimi id>/} inside its package, e.g.
 * {@code db/pimi/notes/V1__notes.sql}: outside {@code db/migration}, which an application's own
 * Flyway scans recursively by default and would otherwise run a second time, into its own history
 * (where the pimi's V1 collides with the application's). Each pimi gets its own history table,
 * {@code pimi_<id>_schema_history}, so pimis version their schemas independently and one pimi
 * added later never collides with another's version numbers or with the application's own
 * migrations. A pimi without scripts is skipped (no history table is created for it).
 * <p>
 * Runs before JPA starts (see {@link PimiMigrationsConfiguration}), so an application whose
 * Hibernate only validates the schema finds the pimi's tables already there. A failing or edited
 * migration stops startup, as the application's own Flyway does: the data must never be used
 * with a schema that doesn't match its code.
 * <p>
 * Scripts must run on every database the application uses (PostgreSQL, and H2 in PostgreSQL mode
 * on the desktop). Tables holding user data carry a {@code profile_id} column mapped with
 * {@code @TenantId}, like pim-core's own entities.
 */
@Slf4j
public class PimiMigrations {

    static final String LOCATION_PREFIX = "db/pimi/";

    /** Where pimis built for pim-core 0.10 and earlier kept their scripts; no longer run. */
    static final String FORMER_LOCATION_PREFIX = "db/migration/pimi/";

    private final List<PimiDescriptor> pimis;
    private final DataSource dataSource;
    private final ClassLoader classLoader;

    public PimiMigrations(List<PimiDescriptor> pimis, DataSource dataSource, ClassLoader classLoader) {
        this.pimis = List.copyOf(pimis);
        this.dataSource = dataSource;
        this.classLoader = classLoader;
    }

    public void migrate() {
        for (PimiDescriptor pimi : pimis) {
            if (classLoader.getResource(FORMER_LOCATION_PREFIX + pimi.id() + "/") != null) {
                log.warn("[pimi] '{}' keeps database migrations at {}{}/, which is no longer run; "
                        + "rebuild it with them at {}{}/.", pimi.id(), FORMER_LOCATION_PREFIX, pimi.id(),
                        LOCATION_PREFIX, pimi.id());
            }
            Flyway flyway = Flyway.configure(classLoader)
                    .dataSource(dataSource)
                    .locations("classpath:" + LOCATION_PREFIX + pimi.id())
                    .table(historyTable(pimi.id()))
                    // The schema already holds the application's tables; version 0 as the baseline
                    // keeps the pimi's own V1 from being skipped.
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .load();
            MigrationInfoService info = flyway.info();
            if (info.all().length == 0) {
                continue;
            }
            int applied = flyway.migrate().migrationsExecuted;
            log.info("[pimi] Database migrations for '{}': {} applied now, schema at version {}.",
                    pimi.id(), applied, flyway.info().current() == null ? "none" : flyway.info().current().getVersion());
        }
    }

    /** Pimi ids are plain names (see the loader); a hyphen isn't valid in an unquoted SQL name. */
    static String historyTable(String pimiId) {
        return "pimi_" + pimiId.toLowerCase(Locale.ROOT).replace('-', '_') + "_schema_history";
    }
}
