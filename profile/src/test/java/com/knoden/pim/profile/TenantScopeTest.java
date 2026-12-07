package com.knoden.pim.profile;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantScopeTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID OTHER_HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void callAs_isActiveOnlyForTheWork() {
        assertThat(TenantScope.active()).isEmpty();

        String seen = TenantScope.callAs(HOUSEHOLD, () -> TenantScope.active().orElseThrow());

        assertThat(seen).isEqualTo("household:" + HOUSEHOLD);
        assertThat(TenantScope.active()).isEmpty();
    }

    @Test
    void callAs_clearsEvenWhenTheWorkThrows() {
        assertThatThrownBy(() -> TenantScope.runAs(HOUSEHOLD, () -> {
            throw new IllegalArgumentException("boom");
        })).hasMessage("boom");

        assertThat(TenantScope.active()).isEmpty();
    }

    @Test
    void reenteringTheSameHousehold_isHarmless_andKeepsTheOuterScope() {
        TenantScope.runAs(HOUSEHOLD, () -> {
            TenantScope.runAs(HOUSEHOLD, () -> assertThat(TenantScope.active()).isPresent());
            assertThat(TenantScope.active()).as("inner exit must not clear the outer scope").isPresent();
        });
        assertThat(TenantScope.active()).isEmpty();
    }

    @Test
    void enteringADifferentHouseholdInsideOne_throws() {
        TenantScope.runAs(HOUSEHOLD, () ->
                assertThatThrownBy(() -> TenantScope.runAs(OTHER_HOUSEHOLD, () -> { }))
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    void scopeIsNotVisibleOnOtherThreads_evenThroughTheProfileContextDecorator() throws Exception {
        var executor = Executors.newSingleThreadExecutor();
        try {
            boolean seenElsewhere = TenantScope.callAs(HOUSEHOLD, () -> CompletableFuture
                    .supplyAsync(() -> TenantScope.active().isPresent(),
                            task -> executor.execute(new ProfileContextPropagatingTaskDecorator().decorate(task)))
                    .join());

            assertThat(seenElsewhere).isFalse();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void householdTenantIds_areRecognizableAndNeverNull() {
        assertThat(TenantScope.isHouseholdTenantId(TenantScope.householdTenantId(HOUSEHOLD))).isTrue();
        assertThat(TenantScope.isHouseholdTenantId("alice-1a2b")).isFalse();
        assertThat(TenantScope.isHouseholdTenantId(null)).isFalse();
        assertThatThrownBy(() -> TenantScope.householdTenantId(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void reservedNamespacesCoverHouseholdAndSystemTenants() {
        assertThat(TenantScope.isReservedTenantId(TenantScope.UNBOUND_TENANT_ID)).isTrue();
        assertThat(TenantScope.isReservedTenantId("system:anything")).isTrue();
        assertThat(TenantScope.isReservedTenantId(TenantScope.householdTenantId(HOUSEHOLD))).isTrue();
        assertThat(TenantScope.isReservedTenantId("alice-1a2b")).isFalse();
        assertThat(TenantScope.isReservedTenantId(null)).isFalse();
    }

    // ── Spaces ──────────────────────────────────────────────────────────────

    private static final UUID SPACE = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID OTHER_SPACE = UUID.fromString("00000000-0000-0000-0000-00000000000d");

    @Test
    void callAsSpace_isActiveOnlyForTheWork_underTheSpaceTenant() {
        String seen = TenantScope.callAsSpace(SPACE, () -> TenantScope.active().orElseThrow());

        assertThat(seen).isEqualTo("space:" + SPACE);
        assertThat(TenantScope.active()).isEmpty();
    }

    @Test
    void enteringAnotherSharedTenantInsideOne_throws_whateverTheKinds() {
        TenantScope.runAsSpace(SPACE, () -> {
            assertThatThrownBy(() -> TenantScope.runAsSpace(OTHER_SPACE, () -> { }))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> TenantScope.runAs(HOUSEHOLD, () -> { }))
                    .isInstanceOf(IllegalStateException.class);
            TenantScope.runAsSpace(SPACE, () -> { });
            assertThat(TenantScope.active()).as("inner exit must not clear the outer scope").isPresent();
        });
        TenantScope.runAs(HOUSEHOLD, () -> assertThatThrownBy(() -> TenantScope.runAsSpace(SPACE, () -> { }))
                .isInstanceOf(IllegalStateException.class));
        assertThat(TenantScope.active()).isEmpty();
    }

    @Test
    void spaceTenantIds_areReserved_andNeverAHouseholds() {
        String tenant = TenantScope.spaceTenantId(SPACE);
        assertThat(TenantScope.isSpaceTenantId(tenant)).isTrue();
        assertThat(TenantScope.isHouseholdTenantId(tenant)).isFalse();
        assertThat(TenantScope.isSpaceTenantId(TenantScope.householdTenantId(HOUSEHOLD))).isFalse();
        assertThat(TenantScope.isReservedTenantId(tenant)).isTrue();
        assertThat(TenantScope.isReservedTenantId("space:anything")).isTrue();
        assertThat(TenantScope.isSpaceTenantId(null)).isFalse();
        assertThatThrownBy(() -> TenantScope.spaceTenantId(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void dataOwner_isTheSpaceInsideOne_andThePersonOtherwise_evenInAHousehold() {
        java.util.UUID space = java.util.UUID.randomUUID();
        org.assertj.core.api.Assertions.assertThat(TenantScope.dataOwner("alice")).isEqualTo("alice");
        org.assertj.core.api.Assertions.assertThat(TenantScope.callAsSpace(space, () -> TenantScope.dataOwner("alice")))
                .isEqualTo("space:" + space);
        org.assertj.core.api.Assertions.assertThat(TenantScope.callAs(java.util.UUID.randomUUID(),
                () -> TenantScope.dataOwner("alice"))).isEqualTo("alice");
    }

    @Test
    void activeSpace_isOnlyEverASpace() {
        java.util.UUID space = java.util.UUID.randomUUID();
        org.assertj.core.api.Assertions.assertThat(TenantScope.activeSpace()).isEmpty();
        org.assertj.core.api.Assertions.assertThat(TenantScope.callAsSpace(space, TenantScope::activeSpace)).contains(space);
        org.assertj.core.api.Assertions.assertThat(TenantScope.callAs(java.util.UUID.randomUUID(), TenantScope::activeSpace)).isEmpty();
    }
}
