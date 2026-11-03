package com.knoden.pim.workspaces;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

/**
 * Registers {@link PimiMigrations} in an application that has Flyway and a {@code DataSource},
 * and makes JPA's {@code EntityManagerFactory} wait for it, so Hibernate's schema validation sees
 * the pimis' tables. The application's own migrations (Spring Boot's {@code flywayInitializer})
 * always run first: on a fresh database, pimi tables created before them would leave a non-empty
 * schema without the application's history table, and its Flyway would refuse to start (seen live
 * in pim-desktop). The pimis migrate with the application's Flyway configuration, so with its role
 * and placeholders. Without Flyway on the class path this configuration is skipped entirely.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.flywaydb.core.Flyway")
public class PimiMigrationsConfiguration {

    static final String BEAN_NAME = "pimiMigrations";

    /** Spring Boot's bean that runs the application's own Flyway migrations. */
    static final String APPLICATION_MIGRATIONS = "flywayInitializer";

    @Bean(name = BEAN_NAME, initMethod = "migrate")
    public PimiMigrations pimiMigrations(Environment environment, ObjectProvider<Flyway> applicationFlyway,
                                         ObjectProvider<DataSource> dataSource, BeanFactory beanFactory) {
        if (beanFactory.containsBean(APPLICATION_MIGRATIONS)) {
            beanFactory.getBean(APPLICATION_MIGRATIONS);
        }
        Optional<WorkspaceLoadResult> result = WorkspaceLoadResult.from(environment);
        List<PimiDescriptor> loaded = result.map(WorkspaceLoadResult::descriptors).orElse(List.of());
        List<WorkspaceLoadResult.InstalledUpdate> updates =
                result.map(WorkspaceLoadResult::installedUpdates).orElse(List.of());
        DataSource source = dataSource.getIfAvailable();
        Flyway flyway = applicationFlyway.getIfAvailable();
        // Pimis sit on the context class loader the loader installed; Flyway finds their scripts there.
        return new PimiMigrations(source == null ? List.of() : loaded, updates,
                flyway == null ? null : flyway.getConfiguration(), source,
                Thread.currentThread().getContextClassLoader());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor")
    static class BeforeJpa {

        @Bean
        static EntityManagerFactoryDependsOnPostProcessor pimiMigrationsBeforeJpa() {
            return new EntityManagerFactoryDependsOnPostProcessor(BEAN_NAME);
        }
    }
}
