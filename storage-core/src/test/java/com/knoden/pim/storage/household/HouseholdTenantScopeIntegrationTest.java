package com.knoden.pim.storage.household;

import com.knoden.pim.events.messages.HouseholdMessage;
import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.profile.ProfileContextPropagatingTaskDecorator;
import com.knoden.pim.storage.config.TenantConfiguration;
import com.knoden.pim.storage.household.tenanttest.TenantProbeChildRecord;
import com.knoden.pim.storage.household.tenanttest.TenantProbeChildRepository;
import com.knoden.pim.storage.household.tenanttest.TenantProbeRecord;
import com.knoden.pim.storage.household.tenanttest.TenantProbeRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PIM's household design (tenant scope and membership), proven against a real Hibernate session (H2) with storage's
 * production {@link TenantConfiguration} and membership tables: a household scope reads and writes
 * only the household's tenant, personal data and household data never see each other, the scope
 * never outlives its work or crosses threads, only members get in, and the ways it could be
 * bypassed or silently ignored fail closed. Deleting a household purges exactly its own shared
 * rows - including child rows and element collections - and nobody else's. Same approach as ai's
 * AiUsageQuotaServiceIntegrationTest, which proves plain per-profile isolation the same way.
 */
@SpringBootTest(classes = HouseholdTenantScopeIntegrationTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:householdtenanttest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "pim.profile.id=fallback-unused"
})
class HouseholdTenantScopeIntegrationTest {

    @Autowired
    private TenantProbeRepository repository;

    @Autowired
    private TenantProbeChildRepository children;

    @Autowired
    private HouseholdTenantScope householdScope;

    @Autowired
    private HouseholdDatabaseHandler handler;

    @Autowired
    private DefaultHouseholdDirectory directory;

    @Autowired
    private HouseholdPersistenceEventService persistence;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    // Fresh ids per test: the in-memory database is shared across this class's tests, so fixed
    // names would let one test's rows show up in another's (same tenant, correctly visible).
    private final String alice = "alice-" + UUID.randomUUID();
    private final String bob = "bob-" + UUID.randomUUID();
    private final String carol = "carol-" + UUID.randomUUID();
    private UUID household;

    /** Alice starts a household and Bob joins it through a real invite + accept. */
    @BeforeEach
    void aliceAndBobShareAHousehold() {
        assertThat(handler.create(alice, "The Probes")).isNull();
        household = directory.householdOf(alice).orElseThrow().id();
        assertThat(handler.invite(alice, household, bob)).isNull();
        assertThat(handler.accept(bob, household)).isNull();
    }

    @AfterEach
    void clearProfile() {
        ProfileContext.clear();
    }

    private List<String> labels() {
        return repository.findAll().stream().map(TenantProbeRecord::getLabel).sorted().toList();
    }

    private List<String> householdLabels() {
        return householdScope.callAs(household, this::labels);
    }

    @Test
    void householdAndPersonalData_neverSeeEachOther() {
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("joint")));

        assertThat(labels()).containsExactly("alice-personal");
        assertThat(householdLabels()).containsExactly("joint");
    }

    @Test
    void householdRows_areStampedWithTheHouseholdTenant_notThePerson() {
        ProfileContext.set(alice);
        TenantProbeRecord saved = householdScope.callAs(household,
                () -> repository.save(TenantProbeRecord.labelled("joint")));

        assertThat(saved.getProfileId()).isEqualTo("household:" + household);
    }

    @Test
    void twoMembers_seeTheSameHouseholdRows_butNeverEachOthersPersonalOnes() {
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("from-alice")));

        ProfileContext.set(bob);
        repository.save(TenantProbeRecord.labelled("bob-personal"));
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("from-bob")));

        assertThat(householdLabels()).containsExactly("from-alice", "from-bob");
        assertThat(labels()).containsExactly("bob-personal");
        ProfileContext.set(alice);
        assertThat(labels()).containsExactly("alice-personal");
    }

    @Test
    void anotherHousehold_isInvisible() {
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("ours")));

        handler.create(carol, "Carol's");
        UUID carols = directory.householdOf(carol).orElseThrow().id();
        ProfileContext.set(carol);

        assertThat(householdScope.callAs(carols, this::labels)).isEmpty();
    }

    @Test
    void aNonMember_isRefused_evenWithTheRightHouseholdId() {
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("joint")));

        ProfileContext.set(carol);

        assertThatThrownBy(this::householdLabels).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not a member");
    }

    @Test
    void aMemberWhoLeft_isRefused() {
        ProfileContext.set(bob);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("from-bob")));
        assertThat(handler.leave(bob, household)).isNull();

        assertThatThrownBy(this::householdLabels).isInstanceOf(IllegalStateException.class);
        ProfileContext.set(alice);
        assertThat(householdLabels()).containsExactly("from-bob");
    }

    @Test
    void scopeEndsWithItsWork_evenWhenTheWorkThrows() {
        ProfileContext.set(alice);
        assertThatThrownBy(() -> householdScope.runAs(household, () -> {
            repository.save(TenantProbeRecord.labelled("joint"));
            throw new IllegalArgumentException("boom");
        })).hasMessage("boom");

        repository.save(TenantProbeRecord.labelled("after"));
        assertThat(labels()).containsExactly("after");
        assertThat(householdLabels()).containsExactly("joint");
    }

    @Test
    void workHandedToAnotherThread_runsAsThePerson_notTheHousehold() {
        ProfileContext.set(alice);
        var executor = Executors.newSingleThreadExecutor();
        try {
            householdScope.runAs(household, () -> CompletableFuture
                    .runAsync(() -> repository.save(TenantProbeRecord.labelled("from-listener")),
                            task -> executor.execute(new ProfileContextPropagatingTaskDecorator().decorate(task)))
                    .join());
        } finally {
            executor.shutdownNow();
        }

        assertThat(labels()).containsExactly("from-listener");
        assertThat(householdLabels()).isEmpty();
    }

    @Test
    void enteringInsideAnOpenTransaction_isRejected_ratherThanSilentlyIgnored() {
        ProfileContext.set(alice);

        assertThatThrownBy(() -> transactions.executeWithoutResult(status ->
                householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("lost")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("before starting a transaction");
        assertThat(householdLabels()).isEmpty();
    }

    @Test
    void aProfileIdInTheHouseholdNamespace_isRefused_soItCantAliasAHousehold() {
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("joint")));

        ProfileContext.set("household:" + household);

        assertThatThrownBy(repository::findAll).hasRootCauseInstanceOf(IllegalStateException.class)
                .rootCause().hasMessageContaining("reserved tenant namespace");
    }

    // -------------------------------------------------------------------------
    // Deleting a household - the last member leaving (phase 2)
    // -------------------------------------------------------------------------

    @Test
    void purgeOrder_removesReferringTablesBeforeTheOnesTheyPointAt() {
        List<String> order = com.knoden.pim.storage.database.TenantRowPurger.deletionOrder(entityManager.getMetamodel()).stream()
                .map(com.knoden.pim.storage.database.TenantRowPurger.TenantTable::entityName).toList();

        assertThat(order).containsSubsequence("TenantProbeChildRecord", "TenantProbeRecord")
                .doesNotContain("HouseholdRecord", "HouseholdMemberRecord", "HouseholdInviteRecord");
    }

    @Test
    void lastMemberLeavingWithConfirmation_deletesTheHousehold_andOnlyItsSharedRows() {
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        householdScope.runAs(household, () -> {
            TenantProbeRecord parent = repository.save(TenantProbeRecord.labelled("joint"));
            children.save(TenantProbeChildRecord.of(parent));
        });
        handler.create(carol, "Carol's");
        UUID carols = directory.householdOf(carol).orElseThrow().id();
        ProfileContext.set(carol);
        householdScope.runAs(carols, () -> repository.save(TenantProbeRecord.labelled("carols-joint")));
        assertThat(handler.invite(carol, carols, alice)).isNull();

        ProfileContext.set(bob);
        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, false));
        ProfileContext.set(alice);
        assertThat(handler.invite(alice, household, "dave")).isNull();
        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, true));

        assertThat(directory.householdOf(alice)).isEmpty();
        assertThat(directory.pendingInvitesFor("dave")).isEmpty();
        assertThat(sharedRowsOf(household)).isZero();
        assertThat(labels()).containsExactly("alice-personal");
        ProfileContext.set(carol);
        assertThat(householdScope.callAs(carols, this::labels)).containsExactly("carols-joint");
        assertThat(directory.pendingInvitesFor(alice)).hasSize(1);
    }

    @Test
    void lastMemberLeavingWithoutConfirmation_isRefused_andNothingIsDeleted() {
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("joint")));
        assertThat(handler.leave(bob, household)).isNull();

        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, false));

        assertThat(directory.isMember(household, alice)).isTrue();
        assertThat(householdLabels()).containsExactly("joint");
    }

    @Test
    void aConfirmedDelete_afterSomeoneElseJoined_isRefused_andNothingIsDeleted() {
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("joint")));

        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, true));

        assertThat(directory.isMember(household, alice)).isTrue();
        assertThat(directory.isMember(household, bob)).isTrue();
        assertThat(householdLabels()).containsExactly("joint");
    }

    @Test
    void aPlainLeave_whileOthersAreStillIn_leavesTheSharedDataBehind() {
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("joint")));

        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, false));

        assertThat(directory.isMember(household, alice)).isFalse();
        ProfileContext.set(bob);
        assertThat(householdLabels()).containsExactly("joint");
    }

    // -------------------------------------------------------------------------
    // Removing a member (the organizer only)
    // -------------------------------------------------------------------------

    @Test
    void theOrganizer_canRemoveSomeone_whoThenLosesAccess_butTheirEntriesStay() {
        ProfileContext.set(bob);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("from-bob")));

        assertThat(directory.householdOf(alice).orElseThrow().organizerProfileId()).isEqualTo(alice);
        assertThat(handler.remove(alice, household, bob)).isNull();

        assertThat(directory.isMember(household, bob)).isFalse();
        assertThatThrownBy(this::householdLabels).hasMessageContaining("not a member");
        ProfileContext.set(alice);
        assertThat(householdLabels()).containsExactly("from-bob");
    }

    @Test
    void onlyTheOrganizer_removes_andNeverThemselves() {
        assertThat(handler.remove(bob, household, alice)).isEqualTo("only its organizer can take people out");
        assertThat(handler.remove(alice, household, alice)).isEqualTo("that's you - leave it instead");
        assertThat(handler.remove(alice, household, carol)).isEqualTo("they're not in it any more");
        assertThat(handler.remove(carol, household, bob)).isEqualTo("you're not in that household or team");
        assertThat(directory.householdOf(alice).orElseThrow().memberProfileIds()).containsExactly(alice, bob);
    }

    @Test
    void whenTheCreatorLeaves_theLongestStandingMemberOrganizes() {
        assertThat(handler.invite(alice, household, carol)).isNull();
        assertThat(handler.accept(carol, household)).isNull();
        assertThat(handler.leave(alice, household)).isNull();

        assertThat(directory.householdOf(bob).orElseThrow().organizerProfileId()).isEqualTo(bob);
        assertThat(handler.remove(carol, household, bob)).isEqualTo("only its organizer can take people out");
        assertThat(handler.remove(bob, household, carol)).isNull();
    }

    @Test
    void aRemovedPerson_hasANoticeWaiting_untilTheyveBeenTold() {
        assertThat(handler.remove(alice, household, bob)).isNull();

        assertThat(directory.removalNoticesFor(bob)).singleElement().satisfies(n -> {
            assertThat(n.householdName()).isEqualTo("The Probes");
            assertThat(n.removedByProfileId()).isEqualTo(alice);
        });
        assertThat(directory.removalNoticesFor(alice)).isEmpty();

        handler.acknowledgeRemovals(bob);
        assertThat(directory.removalNoticesFor(bob)).isEmpty();
    }

    @Test
    void rejoining_dropsAnUntoldRemovalFromThatHousehold() {
        assertThat(handler.remove(alice, household, bob)).isNull();
        assertThat(handler.invite(alice, household, bob)).isNull();
        assertThat(handler.accept(bob, household)).isNull();

        assertThat(directory.removalNoticesFor(bob)).isEmpty();
    }

    private int sharedRowsOf(UUID householdId) {
        String tenant = "household:" + householdId;
        Integer probes = jdbc.queryForObject("select count(*) from tenant_probe where profile_id = ?", Integer.class, tenant);
        Integer kids = jdbc.queryForObject("select count(*) from tenant_probe_child where profile_id = ?", Integer.class, tenant);
        Integer orphanTags = jdbc.queryForObject(
                "select count(*) from tenant_probe_tags t where not exists (select 1 from tenant_probe p where p.id = t.probe_id)",
                Integer.class);
        return probes + kids + orphanTags;
    }

    // -------------------------------------------------------------------------
    @SpringBootApplication(scanBasePackages = {"com.knoden.pim.storage.household", "com.knoden.pim.profile"})
    @Import({TenantConfiguration.class, com.knoden.pim.storage.database.TenantRowPurger.class})
    static class TestConfig {

        @org.springframework.context.annotation.Bean
        com.knoden.pim.storage.file.DefaultFileStorage fileStorage(com.knoden.pim.profile.CurrentProfile currentProfile)
                throws java.io.IOException {
            return new com.knoden.pim.storage.file.DefaultFileStorage(FILES.toString(), 1024 * 1024, currentProfile);
        }
    }

    /** The files folder every test shares, like the in-memory database. */
    static final java.nio.file.Path FILES = createFilesFolder();

    private static java.nio.file.Path createFilesFolder() {
        try {
            return java.nio.file.Files.createTempDirectory("household-files");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Autowired
    private com.knoden.pim.storage.file.FileStorage files;

    // Deleting a household removes the files it kept too - and nobody's own, nor another household's.
    @Test
    void deletingAHousehold_removesItsFiles_andOnlyItsFiles() {
        ProfileContext.set(alice);
        files.store("notes", "mine.txt", new byte[]{1});
        householdScope.runAs(household, () -> files.store("lists", "shopping/week.txt", new byte[]{2}));
        handler.create(carol, "Carol's");
        UUID carols = directory.householdOf(carol).orElseThrow().id();
        ProfileContext.set(carol);
        householdScope.runAs(carols, () -> files.store("lists", "theirs.txt", new byte[]{3}));

        ProfileContext.set(bob);
        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, false));
        ProfileContext.set(alice);
        persistence.onLeave(new HouseholdMessage.LeaveAction(UUID.randomUUID(), household, true));

        assertThat(FILES.resolve("household-" + household)).doesNotExist();
        assertThat(files.read("notes", "mine.txt")).containsExactly(1);
        ProfileContext.set(carol);
        assertThat(householdScope.callAs(carols, () -> files.read("lists", "theirs.txt"))).containsExactly(3);
    }

    // Outside a household scope there's nothing to clear: a person's own files can't be reached this way.
    @Test
    void householdFiles_canOnlyBeClearedAsAHousehold() {
        ProfileContext.set(alice);
        files.store("notes", "mine.txt", new byte[]{1});

        assertThatThrownBy(() -> files.deleteHouseholdFiles()).isInstanceOf(com.knoden.pim.storage.file.FileRefused.class);
        assertThat(files.read("notes", "mine.txt")).containsExactly(1);
    }
}
