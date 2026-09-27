package com.knoden.pim.storage.config;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.hibernate.cfg.MultiTenancySettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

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
 * personal data. A PROFILE id in the reserved household namespace is refused outright - otherwise a
 * profile named e.g. "household:&lt;id&gt;" (a free-form PIM_PROFILE_ID, a hand-edited profiles file, a
 * Remote account name) would simply BE that household's tenant, with no membership involved.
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

    private record ProfileTenantIdentifierResolver(
            CurrentProfile currentProfile) implements CurrentTenantIdentifierResolver<String> {

        @Override
        public String resolveCurrentTenantIdentifier() {
            Optional<String> household = TenantScope.active();
            if (household.isPresent()) {
                return household.get();
            }
            Optional<String> profileId = currentProfile.boundProfileId();
            if (profileId.isEmpty()) {
                // No authenticated profile (e.g. a login being checked): a tenant no user owns,
                // never a fallback user's.
                return TenantScope.UNBOUND_TENANT_ID;
            }
            if (TenantScope.isReservedTenantId(profileId.get())) {
                throw new IllegalStateException("Profile id '" + profileId.get() + "' is in a reserved "
                        + "tenant namespace - refusing to use it as a tenant");
            }
            return profileId.get();
        }

        @Override
        public boolean validateExistingCurrentSessions() {
            return true;
        }
    }
}
