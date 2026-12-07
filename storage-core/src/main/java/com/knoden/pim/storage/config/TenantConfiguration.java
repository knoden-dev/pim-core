package com.knoden.pim.storage.config;

import com.knoden.pim.storage.space.ClosedSpaceWriteGuard;
import org.hibernate.cfg.AvailableSettings;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.hibernate.cfg.MultiTenancySettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


/**
 * Wires Hibernate's native discriminator-based multi-tenancy (a {@code @TenantId} column on each
 * owned entity, see e.g. DiaryRecord) to the app's own CurrentProfile — once registered, every
 * query against a {@code @TenantId}-annotated entity gets a {@code WHERE profile_id = ?} appended
 * by Hibernate itself (including existing, unmodified Spring Data derived query methods), and
 * every insert gets the column auto-stamped. No Repository/Worker code needs to filter by profile
 * itself.
 * <p>
 * Spring Boot does not auto-detect a {@link CurrentTenantIdentifierResolver} bean by type — it
 * must be supplied via {@link HibernatePropertiesCustomizer}, setting
 * {@code hibernate.tenant_identifier_resolver} to the resolver instance directly (Hibernate's
 * bootstrap accepts an instance here, not just a class name/string).
 * <p>
 * Households (see HOUSEHOLD_DESIGN.md): inside a {@link TenantScope}, the tenant is the
 * household's rather than the person's, so shared data uses the same tables and filtering as
 * personal data. The owner rule itself is {@link StorageOwner}'s, shared with file storage.
 */
@Configuration
public class TenantConfiguration {

    @Bean
    public CurrentTenantIdentifierResolver<String> currentTenantIdentifierResolver(CurrentProfile currentProfile) {
        return new ProfileTenantIdentifierResolver(currentProfile);
    }

    @Bean
    public HibernatePropertiesCustomizer tenantIdentifierResolverCustomizer(
            CurrentTenantIdentifierResolver<String> resolver) {
        return hibernateProperties ->
                hibernateProperties.put(MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
    }

    /**
     * Closed spaces are read-only where data is written ({@link ClosedSpaceWriteGuard}). It takes the
     * session factory's one interceptor; an edition that sets its own is refused rather than silently
     * losing the guard.
     */
    @Bean
    public HibernatePropertiesCustomizer closedSpaceWriteGuardCustomizer(ObjectProvider<JdbcTemplate> jdbc) {
        return hibernateProperties -> {
            if (hibernateProperties.get(AvailableSettings.INTERCEPTOR) != null) {
                throw new IllegalStateException("A Hibernate interceptor is already set; storage needs that slot "
                        + "for its closed-space guard");
            }
            hibernateProperties.put(AvailableSettings.INTERCEPTOR, new ClosedSpaceWriteGuard(jdbc));
        };
    }

    private record ProfileTenantIdentifierResolver(
            CurrentProfile currentProfile) implements CurrentTenantIdentifierResolver<String> {

        @Override
        public String resolveCurrentTenantIdentifier() {
            // No authenticated profile (e.g. a login being checked): a tenant no user owns, never a
            // fallback user's.
            return StorageOwner.current(currentProfile).orElse(TenantScope.UNBOUND_TENANT_ID);
        }

        @Override
        public boolean validateExistingCurrentSessions() {
            return true;
        }
    }
}
