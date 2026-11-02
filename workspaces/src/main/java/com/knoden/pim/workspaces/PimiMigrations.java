package com.knoden.pim.workspaces;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.migration.JavaMigration;

import javax.sql.DataSource;
import java.util.ArrayList;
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
 * The scripts run with the application's own Flyway configuration where it has one, so with the
 * same role as its own migrations: on a server, a migration owner, never the role the application
 * connects as. When that configuration defines the {@value #APP_ROLE} placeholder (the role the
 * application connects as), each pimi must also bring the grants that role needs on its tables, at
 * {@code db/pimi-grants/<pimi id>/} (a repeatable {@code R__} script using {@code ${appRole}}, DML
 * only), run after its migrations and recorded in the same history table; a pimi with tables but no
 * grants stops startup. That folder is outside {@code db/pimi/<id>/} so an edition without the
 * placeholder (PIM Desktop: one role) never runs it.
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

    public static final String LOCATION_PREFIX = "db/pimi/";

    /** Each pimi's grants for the application role, run only when {@value #APP_ROLE} is defined. */
    static final String GRANTS_PREFIX = "db/pimi-grants/";

    /** The placeholder an edition's Flyway configuration names its application role with. */
    static final String APP_ROLE = "appRole";

    /** Where pimis built for pim-core 0.10 and earlier kept their scripts; no longer run. */
    static final String FORMER_LOCATION_PREFIX = "db/migration/pimi/";

    private final List<PimiDescriptor> pimis;
    private final Configuration base;
    private final DataSource dataSource;
    private final ClassLoader classLoader;

    /**
     * @param base       the application's Flyway configuration (its role, its placeholders), or null
     *                   to migrate with {@code dataSource} alone
     * @param dataSource used only without {@code base}
     */
    public PimiMigrations(List<PimiDescriptor> pimis, Configuration base, DataSource dataSource,
                          ClassLoader classLoader) {
        this.pimis = List.copyOf(pimis);
        this.base = base;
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
            ClassicConfiguration configuration = new ClassicConfiguration(classLoader);
            if (base != null) {
                configuration.configure(base);
                // configure() takes the application's class loader too; the pimis' scripts are on this one.
                configuration.setClassLoader(classLoader);
            } else {
                configuration.setDataSource(dataSource);
            }
            boolean grants = configuration.getPlaceholders().containsKey(APP_ROLE);
            List<String> locations = new ArrayList<>(List.of("classpath:" + LOCATION_PREFIX + pimi.id()));
            if (grants) {
                locations.add("classpath:" + GRANTS_PREFIX + pimi.id());
            }
            configuration.setLocationsAsStrings(locations.toArray(String[]::new));
            configuration.setTable(historyTable(pimi.id()));
            // Only the pimi's scripts: none of the application's Java migrations, callbacks or target
            // version apply to them.
            configuration.setJavaMigrations(new JavaMigration[0]);
            configuration.setCallbacks(new Callback[0]);
            configuration.setTarget(MigrationVersion.LATEST);
            // The schema already holds the application's tables; version 0 as the baseline keeps the
            // pimi's own V1 from being skipped.
            configuration.setBaselineOnMigrate(true);
            configuration.setBaselineVersionAsString("0");
            Flyway flyway = new Flyway(configuration);
            MigrationInfoService info = flyway.info();
            if (info.all().length == 0) {
                continue;
            }
            if (grants && classLoader.getResource(GRANTS_PREFIX + pimi.id() + "/") == null) {
                throw new IllegalStateException("Pimi '" + pimi.id() + "' brings database tables but no grants "
                        + "for the application role (" + GRANTS_PREFIX + pimi.id() + "/); it can't be used here.");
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
