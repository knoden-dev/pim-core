package com.knoden.pim.storage.household;

import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.storage.ProfileDataEraser;
import com.knoden.pim.storage.config.TenantConfiguration;
import com.knoden.pim.storage.database.TenantRowPurger;
import com.knoden.pim.storage.file.DefaultFileStorage;
import com.knoden.pim.storage.file.FileRefused;
import com.knoden.pim.storage.file.FileStorage;
import com.knoden.pim.storage.household.tenanttest.TenantProbeChildRecord;
import com.knoden.pim.storage.household.tenanttest.TenantProbeChildRepository;
import com.knoden.pim.storage.household.tenanttest.TenantProbeRecord;
import com.knoden.pim.storage.household.tenanttest.TenantProbeRepository;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Erasing a person whose account is deleted ({@link ProfileDataEraser}), against a real Hibernate
 * session (H2) with storage's production tenant configuration: every row they own goes, child rows
 * and element collections included, and their files; nobody else's rows or files are touched; their
 * household goes with them only if they were the last one in it; and it can't be pointed at a
 * household or run where the tenant would be wrong.
 */
@SpringBootTest(classes = ProfileErasureIntegrationTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:profileerasuretest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "pim.profile.id=fallback-unused"
})
class ProfileErasureIntegrationTest {

    @Autowired private ProfileDataEraser eraser;
    @Autowired private TenantProbeRepository repository;
    @Autowired private TenantProbeChildRepository children;
    @Autowired private HouseholdTenantScope householdScope;
    @Autowired private HouseholdDatabaseHandler handler;
    @Autowired private DefaultHouseholdDirectory directory;
    @Autowired private FileStorage files;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private com.knoden.pim.storage.space.SpaceDatabaseHandler spaceHandler;
    @Autowired private com.knoden.pim.storage.space.SpaceTenantScope spaceScope;
    @Autowired private com.knoden.pim.events.SpaceDirectory spaceDirectory;

    // Fresh ids per test: the in-memory database and the files folder are shared by this class's tests.
    private final String alice = "alice-" + UUID.randomUUID();
    private final String bob = "bob-" + UUID.randomUUID();
    private final String carol = "carol-" + UUID.randomUUID();

    @AfterEach
    void clearProfile() {
        ProfileContext.clear();
    }

    private List<String> labelsOf(String profileId) {
        ProfileContext.set(profileId);
        try {
            return repository.findAll().stream().map(TenantProbeRecord::getLabel).sorted().toList();
        } finally {
            ProfileContext.clear();
        }
    }

    /** Rows of {@code tenant} in every probe table, and tag rows left without their parent. */
    private int rowsOf(String tenant) {
        Integer probes = jdbc.queryForObject("select count(*) from tenant_probe where profile_id = ?", Integer.class, tenant);
        Integer kids = jdbc.queryForObject("select count(*) from tenant_probe_child where profile_id = ?", Integer.class, tenant);
        Integer orphanTags = jdbc.queryForObject(
                "select count(*) from tenant_probe_tags t where not exists (select 1 from tenant_probe p where p.id = t.probe_id)",
                Integer.class);
        return probes + kids + orphanTags;
    }

    private void keep(String profileId, String label) {
        ProfileContext.set(profileId);
        TenantProbeRecord parent = repository.save(TenantProbeRecord.labelled(label));
        children.save(TenantProbeChildRecord.of(parent));
        files.store("notes", label + ".txt", new byte[]{1});
        ProfileContext.clear();
    }

    private UUID householdOf(String profileId) {
        return directory.householdOf(profileId).orElseThrow().id();
    }

    // An account given the same id later must not inherit a matter: erasing takes the person off
    // every space, while what they wrote there stays with it.
    @Test
    void erasing_takesThePersonOffEverySpace_andLeavesTheSpacesData() {
        UUID matter = UUID.randomUUID();
        assertThat(spaceHandler.open(bob, matter, "Smith v. Jones")).isNull();
        jdbc.update("insert into space_member (space_id, profile_id, manager, added_by, added_at) values (?, ?, false, ?, now())",
                matter, alice, bob);
        ProfileContext.set(alice);
        spaceScope.runAs(matter, () -> repository.save(TenantProbeRecord.labelled("alice-in-matter")));
        ProfileContext.clear();

        eraser.erase(alice);

        assertThat(spaceDirectory.mayEnter(matter, alice)).isFalse();
        assertThat(spaceDirectory.spacesOf(alice)).isEmpty();
        ProfileContext.set(bob);
        assertThat(spaceScope.callAs(matter, () -> repository.findAll().stream().map(TenantProbeRecord::getLabel).toList()))
                .containsExactly("alice-in-matter");
    }

    @Test
    void erasing_removesEveryRowAndFileOfThePerson_andNothingOfAnyoneElse() {
        keep(alice, "alice-note");
        keep(bob, "bob-note");

        eraser.erase(alice);

        assertThat(rowsOf(alice)).isZero();
        assertThat(FILES.resolve("profile-" + alice)).doesNotExist();
        assertThat(labelsOf(bob)).containsExactly("bob-note");
        ProfileContext.set(bob);
        assertThat(files.read("notes", "bob-note.txt")).containsExactly(1);
    }

    @Test
    void erasingAgain_findsNothingLeft_andIsFine() {
        keep(alice, "alice-note");

        eraser.erase(alice);
        eraser.erase(alice);

        assertThat(rowsOf(alice)).isZero();
    }

    @Test
    void theLastOneInAHousehold_takesItAndWhatItSharedAlong() {
        handler.create(alice, "Alice's");
        UUID household = householdOf(alice);
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> {
            repository.save(TenantProbeRecord.labelled("joint"));
            files.store("lists", "shopping.txt", new byte[]{2});
        });
        ProfileContext.clear();

        eraser.erase(alice);

        assertThat(directory.householdOf(alice)).isEmpty();
        assertThat(rowsOf("household:" + household)).isZero();
        assertThat(FILES.resolve("household-" + household)).doesNotExist();
    }

    @Test
    void leavingAHouseholdOthersStayIn_leavesWhatTheyShared() {
        handler.create(alice, "The Probes");
        UUID household = householdOf(alice);
        assertThat(handler.invite(alice, household, bob)).isNull();
        assertThat(handler.accept(bob, household)).isNull();
        ProfileContext.set(alice);
        householdScope.runAs(household, () -> repository.save(TenantProbeRecord.labelled("from-alice")));
        ProfileContext.clear();

        eraser.erase(alice);

        assertThat(directory.isMember(household, alice)).isFalse();
        assertThat(directory.householdOf(bob).orElseThrow().memberProfileIds()).containsExactly(bob);
        ProfileContext.set(bob);
        assertThat(householdScope.callAs(household,
                () -> repository.findAll().stream().map(TenantProbeRecord::getLabel).toList())).containsExactly("from-alice");
    }

    @Test
    void invitationsAndRemovalNoticesForThePerson_go_butInvitationsTheySentStay() {
        handler.create(carol, "Carol's");
        UUID carols = householdOf(carol);
        assertThat(handler.invite(carol, carols, alice)).isNull();
        handler.create(bob, "Bob's");
        UUID bobs = householdOf(bob);
        assertThat(handler.invite(bob, bobs, alice)).isNull();
        assertThat(handler.accept(alice, bobs)).isNull();
        assertThat(handler.remove(bob, bobs, alice)).isNull();
        handler.create(alice, "Alice's");
        UUID alices = householdOf(alice);
        assertThat(handler.invite(alice, alices, "dave")).isNull();
        assertThat(handler.invite(alice, alices, carol)).isNull();
        assertThat(handler.leave(carol, carols)).isEqualTo("you're the last one in it now - leaving would delete it");

        eraser.erase(alice);

        assertThat(directory.pendingInvitesFor(alice)).isEmpty();
        assertThat(directory.removalNoticesFor(alice)).isEmpty();
        // Alice was the last one in her own household, so it and its invitations went with her.
        assertThat(directory.pendingInvitesFor("dave")).isEmpty();
        assertThat(directory.householdOf(carol).orElseThrow().id()).isEqualTo(carols);
    }

    @Test
    void aHouseholdsTenant_cantBeErasedAsIfItWereAPerson() {
        handler.create(alice, "Alice's");
        UUID household = householdOf(alice);

        assertThatThrownBy(() -> eraser.erase("household:" + household)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> eraser.erase("system:unbound")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> eraser.erase(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(directory.householdOf(alice)).isPresent();
    }

    // Inside an open transaction the session already has its tenant, which may be someone else's.
    @Test
    void erasingInsideAnOpenTransaction_isRefused() {
        keep(alice, "alice-note");
        ProfileContext.set(bob);

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> eraser.erase(alice)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(labelsOf(alice)).containsExactly("alice-note");
    }

    // Whoever the thread was acting for before, it is acting for them again afterwards.
    @Test
    void erasing_putsBackWhoeverTheThreadWasActingFor() {
        keep(alice, "alice-note");
        ProfileContext.set(bob);

        eraser.erase(alice);

        assertThat(ProfileContext.get()).isEqualTo(bob);
    }

    @Test
    void aPersonsFiles_cantBeClearedWhileActingAsAHousehold() {
        handler.create(alice, "Alice's");
        UUID household = householdOf(alice);
        ProfileContext.set(alice);

        assertThatThrownBy(() -> householdScope.runAs(household, files::deleteProfileFiles)).isInstanceOf(FileRefused.class);
    }

    // -------------------------------------------------------------------------
    @SpringBootApplication(scanBasePackages = {"com.knoden.pim.storage.household", "com.knoden.pim.storage.space",
            "com.knoden.pim.profile"})
    @org.springframework.boot.persistence.autoconfigure.EntityScan(basePackages = {"com.knoden.pim.storage.household",
            "com.knoden.pim.storage.space"})
    @org.springframework.data.jpa.repository.config.EnableJpaRepositories(basePackages = {
            "com.knoden.pim.storage.household", "com.knoden.pim.storage.space"})
    @Import({TenantConfiguration.class, TenantRowPurger.class, ProfileDataEraser.class})
    static class TestConfig {

        @Bean
        DefaultFileStorage fileStorage(CurrentProfile currentProfile) throws IOException {
            return new DefaultFileStorage(FILES.toString(), 1024 * 1024, currentProfile);
        }
    }

    static final Path FILES = createFilesFolder();

    private static Path createFilesFolder() {
        try {
            return Files.createTempDirectory("erasure-files");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
