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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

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

    /** Where an update whose migrations failed is moved, inside the pimis folder it was installed in. */
    public static final String SET_ASIDE_DIR = "set-aside";

    private final List<PimiDescriptor> pimis;
    private final Map<String, WorkspaceLoadResult.InstalledUpdate> updates;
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
        this(pimis, List.of(), base, dataSource, classLoader);
    }

    /**
     * @param updates the loaded builds that are installed updates with an older build to fall back
     *                on: one whose migrations fail is set aside rather than left to fail every start
     */
    public PimiMigrations(List<PimiDescriptor> pimis, List<WorkspaceLoadResult.InstalledUpdate> updates,
                          Configuration base, DataSource dataSource, ClassLoader classLoader) {
        this.updates = updates.stream().collect(Collectors.toUnmodifiableMap(
                WorkspaceLoadResult.InstalledUpdate::id, update -> update, (a, b) -> a));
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
            int applied;
            try {
                applied = flyway.migrate().migrationsExecuted;
            } catch (RuntimeException e) {
                WorkspaceLoadResult.InstalledUpdate update = updates.get(pimi.id());
                if (update == null) {
                    throw e;
                }
                throw setAside(update, flyway, e);
            }
            log.info("[pimi] Database migrations for '{}': {} applied now, schema at version {}.",
                    pimi.id(), applied, flyway.info().current() == null ? "none" : flyway.info().current().getVersion());
        }
    }

    /**
     * An update's migrations failed: removes the failed step from its history (a database without
     * transactional DDL, such as H2, records it, and the older build would refuse to start on it),
     * moves the update out of the pimis folder so the older build loads from the next start, and
     * returns the exception that stops this start. If the update can't be moved, the original
     * failure stands: nothing would change at the next start.
     * <p>
     * On such a database the failed step's earlier statements stay done (a table it created stays),
     * so a pimi's steps should tolerate a repeat ({@code CREATE TABLE IF NOT EXISTS}) for a fixed
     * update to apply over a failed one.
     */
    private RuntimeException setAside(WorkspaceLoadResult.InstalledUpdate update, Flyway flyway, RuntimeException failure) {
        try {
            flyway.repair();
        } catch (RuntimeException e) {
            log.warn("[pimi] Couldn't clean up the failed database step of '{}' {} ({}).", update.id(),
                    update.version(), e.getClass().getSimpleName());
        }
        Path target = setAsidePath(update.source().getParent(), update.id(), update.version());
        try {
            Files.createDirectories(target.getParent());
            Files.move(update.source(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("[pimi] The update of '{}' to {} failed its database migration, and couldn't be set aside "
                    + "({}): remove {} to start with {} again.", update.id(), update.version(),
                    e.getClass().getSimpleName(), update.source(), update.fallbackVersion());
            return failure;
        }
        log.error("[pimi] The update of '{}' to {} failed its database migration; it is set aside at {} and "
                + "{} loads from the next start.", update.id(), update.version(), target, update.fallbackVersion(), failure);
        return new PimiUpdateSetAsideException(update, failure);
    }

    /** Where an update of {@code pimiId} to {@code version} installed in {@code pimisDir} is set aside. */
    public static Path setAsidePath(Path pimisDir, String pimiId, String version) {
        return pimisDir.resolve(SET_ASIDE_DIR).resolve(pimiId + "-" + version + ".pimi");
    }

    /** Pimi ids are plain names (see the loader); a hyphen isn't valid in an unquoted SQL name. */
    static String historyTable(String pimiId) {
        return "pimi_" + pimiId.toLowerCase(Locale.ROOT).replace('-', '_') + "_schema_history";
    }
}
