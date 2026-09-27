package com.knoden.pim.storage.config;

import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.TenantScope;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantConfigurationTest {

    @Test
    void anAuthenticatedProfileIsItsOwnTenant() {
        assertThat(resolverFor("alice").resolveCurrentTenantIdentifier()).isEqualTo("alice");
    }

    @Test
    void noBoundProfileGetsTheUnboundTenantNeverAFallbackUser() {
        assertThat(resolverFor(null).resolveCurrentTenantIdentifier()).isEqualTo(TenantScope.UNBOUND_TENANT_ID);
    }

    @Test
    void aProfileIdInAReservedNamespaceIsRefused() {
        assertThatThrownBy(() -> resolverFor(TenantScope.UNBOUND_TENANT_ID).resolveCurrentTenantIdentifier())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resolverFor(TenantScope.householdTenantId(UUID.randomUUID())).resolveCurrentTenantIdentifier())
                .isInstanceOf(IllegalStateException.class);
    }

    private static CurrentTenantIdentifierResolver<String> resolverFor(String boundProfileId) {
        CurrentProfile profile = new CurrentProfile() {
            @Override
            public String profileId() {
                if (boundProfileId == null) throw new IllegalStateException("unbound");
                return boundProfileId;
            }

            @Override
            public Optional<String> boundProfileId() {
                return Optional.ofNullable(boundProfileId);
            }
        };
        return new TenantConfiguration().currentTenantIdentifierResolver(profile);
    }
}
