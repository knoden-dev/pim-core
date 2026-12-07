package com.knoden.pim.storage.space;

import com.knoden.pim.events.SpaceAuditObserver;
import com.knoden.pim.events.SpaceAuditObserver.Action;
import com.knoden.pim.events.SpaceDirectory;
import com.knoden.pim.events.SpacePolicy;
import com.knoden.pim.events.data.Space;
import com.knoden.pim.events.messages.SpaceMessage;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.profile.Profile;
import com.knoden.pim.profile.ProfileContext;
import com.knoden.pim.profile.ProfileContextPropagatingTaskDecorator;
import com.knoden.pim.profile.ProfileRoster;
import com.knoden.pim.storage.config.TenantConfiguration;
import com.knoden.pim.storage.database.TenantRowPurger;
import com.knoden.pim.storage.file.DefaultFileStorage;
import com.knoden.pim.storage.file.FileRefused;
import com.knoden.pim.storage.file.FileStorage;
import com.knoden.pim.storage.household.tenanttest.TenantProbeRecord;
import com.knoden.pim.storage.household.tenanttest.TenantProbeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Shared spaces (docs/SHARED_SPACES.md), proven against a real Hibernate session (H2) with storage's
 * production {@link TenantConfiguration}: a space's rows and files are kept apart from personal data,
 * from households' and from every other space's; only someone on it gets in, a screen keeps them out
 * whatever else is true, a removal or screen counts from the very next entry, and deleting a space
 * purges exactly what it kept. Same approach as HouseholdTenantScopeIntegrationTest.
 */
@SpringBootTest(classes = SpaceTenantScopeIntegrationTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:spacetenanttest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "pim.profile.id=fallback-unused"
})
@org.springframework.test.context.event.RecordApplicationEvents
class SpaceTenantScopeIntegrationTest {

    @Autowired
    private org.springframework.test.context.event.ApplicationEvents events;

    /** Who is on this installation, as the edition's roster says; each test adds its own people. */
    static final Set<String> PEOPLE = ConcurrentHashMap.newKeySet();

    static final Path FILES = createFilesFolder();

    /** What the edition's audit log was told, in order; {@code failNext} makes the next entry fail to store. */
    static final List<SpaceAuditObserver.Entry> AUDITED = new java.util.concurrent.CopyOnWriteArrayList<>();
    static final java.util.concurrent.atomic.AtomicBoolean FAIL_NEXT = new java.util.concurrent.atomic.AtomicBoolean();

    @Autowired
    private TenantProbeRepository repository;

    @Autowired
    private SpaceTenantScope scope;

    @Autowired
    private SpaceDatabaseHandler handler;

    @Autowired
    private SpaceDirectory directory;

    @Autowired
    private SpacePersistenceEventService persistence;

    @Autowired
    private FileStorage files;

    @Autowired
    private SpaceDataPurger purger;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcTemplate jdbc;

    // Fresh ids per test: the database is shared across this class's tests.
    private final String alice = person("alice");
    private final String bob = person("bob");
    private final String carol = person("carol");
    private final String admin = person("admin");
    private UUID matter;

    private static String person(String name) {
        String id = name + "-" + UUID.randomUUID();
        PEOPLE.add(id);
        return id;
    }

    /** Alice opens a matter (its manager) and puts Bob on it. Carol is on the installation but not on it. */
    @BeforeEach
    void aliceAndBobAreOnAMatter() {
        matter = UUID.randomUUID();
        assertThat(handler.open(alice, matter, "Smith v. Jones")).isNull();
        assertThat(handler.addMember(alice, matter, bob, false)).isNull();
        AUDITED.clear();
        FAIL_NEXT.set(false);
    }

    private List<SpaceAuditObserver.Entry> audited(Action action) {
        return AUDITED.stream().filter(e -> e.action() == action && matter.equals(e.spaceId())).toList();
    }

    @AfterEach
    void clearProfile() {
        ProfileContext.clear();
    }

    private List<String> labels() {
        return repository.findAll().stream().map(TenantProbeRecord::getLabel).sorted().toList();
    }

    private List<String> matterLabels() {
        return scope.callAs(matter, this::labels);
    }

    private void saveInMatter(String label) {
        scope.runAs(matter, () -> repository.save(TenantProbeRecord.labelled(label)));
    }

    // ── Isolation ───────────────────────────────────────────────────────────

    @Test
    void spaceAndPersonalData_neverSeeEachOther() {
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        saveInMatter("motion");

        assertThat(labels()).containsExactly("alice-personal");
        assertThat(matterLabels()).containsExactly("motion");
    }

    @Test
    void spaceRows_areStampedWithTheSpaceTenant_notThePerson() {
        ProfileContext.set(alice);
        TenantProbeRecord saved = scope.callAs(matter, () -> repository.save(TenantProbeRecord.labelled("motion")));

        assertThat(saved.getProfileId()).isEqualTo("space:" + matter);
    }

    @Test
    void twoMembers_shareTheSpace_butNeverEachOthersPersonalRows() {
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        saveInMatter("from-alice");
        ProfileContext.set(bob);
        repository.save(TenantProbeRecord.labelled("bob-personal"));
        saveInMatter("from-bob");

        assertThat(matterLabels()).containsExactly("from-alice", "from-bob");
        assertThat(labels()).containsExactly("bob-personal");
    }

    @Test
    void onePersonOnManySpaces_seesEachOnlyInsideIt() {
        UUID other = UUID.randomUUID();
        assertThat(handler.open(alice, other, "Estate of Brown")).isNull();
        ProfileContext.set(alice);
        saveInMatter("smith-file");
        scope.runAs(other, () -> repository.save(TenantProbeRecord.labelled("brown-file")));

        assertThat(matterLabels()).containsExactly("smith-file");
        assertThat(scope.callAs(other, this::labels)).containsExactly("brown-file");
        assertThat(directory.spacesOf(alice)).extracting(Space::name).containsExactly("Estate of Brown", "Smith v. Jones");
        assertThat(directory.spacesOf(bob)).extracting(Space::name).containsExactly("Smith v. Jones");
    }

    @Test
    void scopeEndsWithItsWork_evenWhenTheWorkThrows() {
        ProfileContext.set(alice);
        assertThatThrownBy(() -> scope.runAs(matter, () -> {
            repository.save(TenantProbeRecord.labelled("motion"));
            throw new IllegalArgumentException("boom");
        })).hasMessage("boom");

        repository.save(TenantProbeRecord.labelled("after"));
        assertThat(labels()).containsExactly("after");
    }

    @Test
    void workHandedToAnotherThread_runsAsThePerson_notTheSpace() {
        ProfileContext.set(alice);
        var executor = Executors.newSingleThreadExecutor();
        try {
            scope.runAs(matter, () -> CompletableFuture
                    .runAsync(() -> repository.save(TenantProbeRecord.labelled("from-listener")),
                            task -> executor.execute(new ProfileContextPropagatingTaskDecorator().decorate(task)))
                    .join());
        } finally {
            executor.shutdownNow();
        }

        assertThat(labels()).containsExactly("from-listener");
        assertThat(matterLabels()).isEmpty();
    }

    // ── Who gets in ─────────────────────────────────────────────────────────

    @Test
    void someoneNotOnIt_isRefused_evenWithTheRightId_andLearnsNothing() {
        ProfileContext.set(alice);
        saveInMatter("motion");
        ProfileContext.set(carol);

        assertThatThrownBy(this::matterLabels).isInstanceOf(SpaceEntryRefused.class);
        assertThat(directory.space(matter, carol)).isEmpty();
        assertThat(directory.spacesOf(carol)).isEmpty();
        assertThat(handler.addMember(carol, matter, carol, true)).isEqualTo(SpaceDatabaseHandler.NOT_ON);
        assertThat(handler.addMember(carol, UUID.randomUUID(), carol, true)).isEqualTo(SpaceDatabaseHandler.NOT_ON);
    }

    @Test
    void aRemovedMember_isRefused_fromTheirNextEntry() {
        ProfileContext.set(bob);
        saveInMatter("from-bob");
        assertThat(handler.removeMember(alice, matter, bob)).isNull();

        assertThatThrownBy(this::matterLabels).isInstanceOf(SpaceEntryRefused.class);
        ProfileContext.set(alice);
        assertThat(matterLabels()).containsExactly("from-bob");
    }

    @Test
    void aScreen_takesTheMemberOff_atOnce_andKeepsThemOff() {
        assertThat(handler.screen(admin, matter, bob, "represented the other side")).isNull();

        ProfileContext.set(bob);
        assertThatThrownBy(this::matterLabels).isInstanceOf(SpaceEntryRefused.class);
        assertThat(directory.spacesOf(bob)).isEmpty();
        assertThat(handler.addMember(alice, matter, bob, false)).isEqualTo("they're screened from this space");
        assertThat(directory.screensOf(matter, admin)).singleElement()
                .satisfies(s -> assertThat(s.reason()).isEqualTo("represented the other side"));
        assertThat(directory.screensOf(matter, alice)).as("screens are shown only to who may set them").isEmpty();
    }

    @Test
    void aScreen_winsEvenIfAMembershipRowSomehowExists() {
        assertThat(handler.screen(admin, matter, carol, null)).isNull();
        // Past every rule: a membership row written straight into the table.
        jdbc.update("insert into space_member (space_id, profile_id, manager, added_by, added_at) values (?, ?, false, ?, now())",
                matter, carol, alice);

        ProfileContext.set(carol);
        assertThatThrownBy(this::matterLabels).isInstanceOf(SpaceEntryRefused.class);
    }

    @Test
    void liftingAScreen_doesNotPutThemBack() {
        assertThat(handler.screen(admin, matter, bob, null)).isNull();
        assertThat(handler.liftScreen(admin, matter, bob)).isNull();

        assertThat(directory.mayEnter(matter, bob)).isFalse();
        assertThat(handler.addMember(alice, matter, bob, false)).isNull();
        assertThat(directory.mayEnter(matter, bob)).isTrue();
    }

    @Test
    void onlyWhoThePolicyAllows_maySetOrLiftScreens() {
        assertThat(handler.screen(alice, matter, carol, null)).isEqualTo("you can't set screens here");
        assertThat(handler.screen(admin, matter, carol, null)).isNull();
        assertThat(handler.liftScreen(alice, matter, carol)).isEqualTo("you can't set screens here");
    }

    @Test
    void aSpaceNeverLosesItsLastManager() {
        assertThat(handler.leave(alice, matter)).startsWith("you're its last manager");
        assertThat(handler.removeMember(alice, matter, alice)).startsWith("you're its last manager");
        assertThat(handler.addMember(alice, matter, alice, false)).startsWith("it needs at least one manager");
        assertThat(handler.screen(admin, matter, alice, null)).startsWith("they're its last manager");

        assertThat(handler.addMember(alice, matter, bob, true)).isNull();
        assertThat(handler.leave(alice, matter)).isNull();
        assertThat(directory.space(matter, bob).orElseThrow().isManager(bob)).isTrue();
    }

    @Test
    void onlyAManager_changesWhoIsOnIt() {
        assertThat(handler.addMember(bob, matter, carol, false)).isEqualTo("only a manager can do that");
        assertThat(handler.removeMember(bob, matter, alice)).isEqualTo("only a manager can do that");
        assertThat(handler.close(bob, matter)).isEqualTo("only a manager can do that");
        assertThat(handler.leave(bob, matter)).isNull();
    }

    @Test
    void onlyPeopleOnTheInstallation_canBeAdded_neverAReservedId() {
        assertThat(handler.addMember(alice, matter, "stranger", false)).isEqualTo("there's nobody here by that name");
        PEOPLE.add("space:" + UUID.randomUUID());
        String reserved = PEOPLE.stream().filter(p -> p.startsWith("space:")).findFirst().orElseThrow();
        assertThat(handler.addMember(alice, matter, reserved, false)).isEqualTo("there's nobody here by that name");
    }

    @Test
    void aProfileIdInTheSpaceNamespace_isNeverUsedAsATenant() {
        ProfileContext.set("space:" + matter);

        assertThatThrownBy(() -> repository.save(TenantProbeRecord.labelled("sneaky")))
                .hasStackTraceContaining("reserved tenant namespace");
    }

    @Test
    void enteringInsideAnOpenTransaction_isRefused() {
        ProfileContext.set(alice);

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> saveInMatter("lost")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("before starting a transaction");
    }

    @Test
    void closing_keepsEverything_andCanBeUndone() {
        ProfileContext.set(alice);
        saveInMatter("motion");
        assertThat(handler.close(alice, matter)).isNull();

        assertThat(directory.space(matter, bob).orElseThrow().isClosed()).isTrue();
        assertThat(matterLabels()).containsExactly("motion");
        assertThat(handler.reopen(alice, matter)).isNull();
        assertThat(directory.space(matter, bob).orElseThrow().isClosed()).isFalse();
    }

    // ── Deleting ───────────────────────────────────────────────────────────

    @Test
    void deleting_needsConfirmation_andAManager() {
        ProfileContext.set(alice);
        saveInMatter("motion");

        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, false));
        ProfileContext.set(bob);
        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, true));

        ProfileContext.set(alice);
        assertThat(matterLabels()).containsExactly("motion");
    }

    @Test
    void deleting_purgesExactlyItsRowsAndFiles() {
        UUID other = UUID.randomUUID();
        assertThat(handler.open(alice, other, "Estate of Brown")).isNull();
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        files.store("notes", "mine.txt", new byte[]{1});
        saveInMatter("motion");
        scope.runAs(matter, () -> files.store("documents", "complaint.pdf", new byte[]{2}));
        scope.runAs(other, () -> repository.save(TenantProbeRecord.labelled("brown-file")));
        scope.runAs(other, () -> files.store("documents", "will.pdf", new byte[]{3}));

        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, true));

        assertThat(jdbc.queryForObject("select count(*) from tenant_probe where profile_id = ?", Integer.class,
                "space:" + matter)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from tenant_probe_tags t join tenant_probe p on p.id = t.probe_id "
                + "where p.profile_id = ?", Integer.class, "space:" + matter)).isZero();
        assertThat(FILES.resolve("space-" + matter)).doesNotExist();
        assertThat(jdbc.queryForObject("select count(*) from space_member where space_id = ?", Integer.class, matter)).isZero();
        assertThat(directory.spacesOf(bob)).isEmpty();
        assertThat(labels()).containsExactly("alice-personal");
        assertThat(files.read("notes", "mine.txt")).containsExactly(1);
        assertThat(scope.callAs(other, this::labels)).containsExactly("brown-file");
        assertThat(scope.callAs(other, () -> files.read("documents", "will.pdf"))).containsExactly(3);
    }

    @Test
    void aDeletedSpace_isAnnounced_andGone_onlyOnceItIsDeleted() {
        ProfileContext.set(alice);
        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, false));
        assertThat(events.stream(SpaceMessage.Deleted.class)).isEmpty();
        assertThat(directory.isGone(matter)).isFalse();

        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, true));

        assertThat(events.stream(SpaceMessage.Deleted.class)).containsExactly(new SpaceMessage.Deleted(matter));
        assertThat(directory.isGone(matter)).isTrue();
    }

    @Test
    void aSealedSpace_isClosedToEveryone_untilTheDeleteIsFinished() {
        assertThat(handler.sealForDeletion(alice, matter)).isNull();

        ProfileContext.set(alice);
        assertThatThrownBy(this::matterLabels).isInstanceOf(SpaceEntryRefused.class);
        assertThat(directory.spacesOf(bob)).isEmpty();
        assertThat(handler.addMember(alice, matter, carol, false)).isEqualTo(SpaceDatabaseHandler.NOT_ON);

        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, true));
        assertThat(jdbc.queryForObject("select count(*) from space where id = ?", Integer.class, matter)).isZero();
    }

    @Test
    void purging_isRefused_untilAManagerConfirmedDeleting_andToAnyoneButAManager() {
        ProfileContext.set(alice);
        saveInMatter("motion");

        assertThatThrownBy(() -> purger.purge(matter)).isInstanceOf(SpaceEntryRefused.class);
        assertThat(handler.sealForDeletion(alice, matter)).isNull();
        ProfileContext.set(bob);
        assertThatThrownBy(() -> purger.purge(matter)).isInstanceOf(SpaceEntryRefused.class);
        assertThat(jdbc.queryForObject("select count(*) from tenant_probe where profile_id = ?", Integer.class,
                "space:" + matter)).isOne();
    }

    @Test
    void spaceFiles_canOnlyBeClearedAsASpace() {
        ProfileContext.set(alice);
        files.store("notes", "mine.txt", new byte[]{1});

        assertThatThrownBy(() -> files.deleteSpaceFiles()).isInstanceOf(FileRefused.class);
        assertThat(files.read("notes", "mine.txt")).containsExactly(1);
        assertThatThrownBy(() -> scope.callAs(matter, () -> files.deleteHouseholdFiles())).isInstanceOf(FileRefused.class);
    }

    // ── A space's files, asked for over the bus (pim-documents' matter documents) ──

    private final List<Object> answers = new java.util.concurrent.CopyOnWriteArrayList<>();

    private com.knoden.pim.storage.DefaultStorageEventService storageMessenger() {
        org.springframework.beans.factory.support.StaticListableBeanFactory beans =
                new org.springframework.beans.factory.support.StaticListableBeanFactory(java.util.Map.of("scope", scope));
        return new com.knoden.pim.storage.DefaultStorageEventService(answers::add, null, null, null,
                new org.springframework.transaction.support.AbstractPlatformTransactionManager() {
                    @Override protected Object doGetTransaction() { return new Object(); }
                    @Override protected void doBegin(Object t, org.springframework.transaction.TransactionDefinition d) { }
                    @Override protected void doCommit(org.springframework.transaction.support.DefaultTransactionStatus s) { }
                    @Override protected void doRollback(org.springframework.transaction.support.DefaultTransactionStatus s) { }
                }, null, files, null, beans.getBeanProvider(com.knoden.pim.events.SpaceEntry.class));
    }

    private void keepUpload(String person, String name, byte[] content) {
        ProfileContext.set(person);
        files.keep("documents", "uploads", "pdf", name, new java.io.ByteArrayInputStream(content), 1 << 20, 1 << 20);
    }

    private <T> T lastAnswer(Class<T> type) {
        return answers.stream().filter(type::isInstance).map(type::cast).reduce((a, b) -> b).orElseThrow();
    }

    @Test
    void aCopyIntoASpace_isTheSpaces_andOnlyItsMembersFindIt() {
        keepUpload(alice, "brief.pdf", new byte[]{1, 2, 3});
        String own = files.findByShownName("documents", "uploads", "brief.pdf").orElseThrow();

        storageMessenger().onCopyIntoSpace(new StorageMessage.CopyIntoSpace(UUID.randomUUID(), matter,
                "documents", "uploads", "brief.pdf"));

        String copy = lastAnswer(StorageMessage.FileFound.class).location();
        assertThat(copy).isNotNull().isNotEqualTo(own);
        assertThat(files.findByShownName("documents", "uploads", "brief.pdf")).contains(own);
        ProfileContext.set(bob);
        assertThat(scope.callAs(matter, () -> files.findByShownName("documents", "uploads", "brief.pdf"))).contains(copy);
        assertThat(files.findByShownName("documents", "uploads", "brief.pdf")).isEmpty();
    }

    @Test
    void someoneNotOnASpace_cantCopyIntoIt() {
        keepUpload(carol, "planted.pdf", new byte[]{9});

        storageMessenger().onCopyIntoSpace(new StorageMessage.CopyIntoSpace(UUID.randomUUID(), matter,
                "documents", "uploads", "planted.pdf"));

        assertThat(lastAnswer(StorageMessage.FileFindFailed.class).reason())
                .isEqualTo(com.knoden.pim.storage.DefaultStorageEventService.NOT_ON_SPACE);
        ProfileContext.set(alice);
        assertThat(scope.callAs(matter, () -> files.findByShownName("documents", "uploads", "planted.pdf"))).isEmpty();
        assertThat(audited(Action.ENTRY)).isNotEmpty();
    }

    @Test
    void aSpacesFileRequests_seeOnlyItsFiles_andRefuseWhoeverIsntOnIt() {
        keepUpload(alice, "brief.pdf", new byte[]{1, 2, 3});
        com.knoden.pim.storage.DefaultStorageEventService messenger = storageMessenger();
        messenger.onCopyIntoSpace(new StorageMessage.CopyIntoSpace(UUID.randomUUID(), matter, "documents", "uploads", "brief.pdf"));
        String copy = lastAnswer(StorageMessage.FileFound.class).location();

        ProfileContext.set(bob);
        messenger.onFindFile(new StorageMessage.FindFile(UUID.randomUUID(), "documents", "uploads", "brief.pdf"));
        assertThat(lastAnswer(StorageMessage.FileFound.class).location()).isNull();
        messenger.onFileRequestInSpace(new StorageMessage.InSpace(matter,
                new StorageMessage.FindFile(UUID.randomUUID(), "documents", "uploads", "brief.pdf")));
        assertThat(lastAnswer(StorageMessage.FileFound.class).location()).isEqualTo(copy);

        ProfileContext.set(carol);
        UUID asked = UUID.randomUUID();
        messenger.onFileRequestInSpace(new StorageMessage.InSpace(matter,
                new StorageMessage.DescribeFiles(asked, "documents", List.of(copy))));
        assertThat(lastAnswer(StorageMessage.FileDescribeFailed.class).requestId()).isEqualTo(asked);
        messenger.onFileRequestInSpace(new StorageMessage.InSpace(matter,
                new StorageMessage.DeleteFile(UUID.randomUUID(), "documents", "uploads/" + Path.of(copy).getFileName())));
        assertThat(lastAnswer(StorageMessage.FileDeleteFailed.class)).isNotNull();
        ProfileContext.set(bob);
        assertThat(scope.callAs(matter, () -> files.findByShownName("documents", "uploads", "brief.pdf"))).contains(copy);
    }

    @Test
    void anotherSpacesMember_cantReachThisSpacesFiles() {
        keepUpload(alice, "brief.pdf", new byte[]{1, 2, 3});
        com.knoden.pim.storage.DefaultStorageEventService messenger = storageMessenger();
        messenger.onCopyIntoSpace(new StorageMessage.CopyIntoSpace(UUID.randomUUID(), matter, "documents", "uploads", "brief.pdf"));
        UUID other = UUID.randomUUID();
        assertThat(handler.open(carol, other, "Other matter")).isNull();

        ProfileContext.set(carol);
        messenger.onFileRequestInSpace(new StorageMessage.InSpace(other,
                new StorageMessage.FindFile(UUID.randomUUID(), "documents", "uploads", "brief.pdf")));

        assertThat(lastAnswer(StorageMessage.FileFound.class).location()).isNull();
    }

    @Test
    void aClosedSpacesFiles_canBeRead_butNotChanged_andTheAttemptIsAudited() {
        keepUpload(alice, "brief.pdf", new byte[]{1, 2, 3});
        com.knoden.pim.storage.DefaultStorageEventService messenger = storageMessenger();
        messenger.onCopyIntoSpace(new StorageMessage.CopyIntoSpace(UUID.randomUUID(), matter, "documents", "uploads", "brief.pdf"));
        String copy = lastAnswer(StorageMessage.FileFound.class).location();
        keepUpload(alice, "later.pdf", new byte[]{4, 5});
        assertThat(handler.close(alice, matter)).isNull();
        AUDITED.clear();

        messenger.onFileRequestInSpace(new StorageMessage.InSpace(matter,
                new StorageMessage.DeleteFile(UUID.randomUUID(), "documents", "uploads/" + Path.of(copy).getFileName())));
        assertThat(lastAnswer(StorageMessage.FileDeleteFailed.class).reason())
                .isEqualTo(com.knoden.pim.storage.DefaultStorageEventService.CLOSED_SPACE);
        messenger.onCopyIntoSpace(new StorageMessage.CopyIntoSpace(UUID.randomUUID(), matter, "documents", "uploads", "later.pdf"));
        assertThat(lastAnswer(StorageMessage.FileFindFailed.class).reason())
                .isEqualTo(com.knoden.pim.storage.DefaultStorageEventService.CLOSED_SPACE);
        assertThatThrownBy(() -> scope.runAs(matter, () -> files.store("notes", "new.txt", new byte[]{1})))
                .isInstanceOf(ClosedSpaceWriteGuard.ClosedSpaceWriteRefused.class);

        assertThat(scope.callAs(matter, () -> files.findByShownName("documents", "uploads", "brief.pdf"))).contains(copy);
        assertThat(scope.callAs(matter, () -> files.findByShownName("documents", "uploads", "later.pdf"))).isEmpty();
        assertThat(audited(Action.WRITE_CLOSED)).hasSize(3);
        files.store("notes", "mine.txt", new byte[]{1});
    }

    @Test
    void anErasedAccount_isOffEverySpace_butStaysScreened() {
        assertThat(handler.screen(admin, matter, carol, null)).isNull();
        handler.forget(bob);
        handler.forget(carol);

        assertThat(directory.mayEnter(matter, bob)).isFalse();
        assertThat(directory.screensOf(matter, admin)).extracting(s -> s.profileId()).containsExactly(carol);
    }

    // ── Audit ──────────────────────────────────────────────────────────────

    @Test
    void everyChangeAndRefusal_isAudited_withIdsOnly_neverTheNameOrAScreensReason() {
        assertThat(handler.addMember(alice, matter, carol, true)).isNull();
        assertThat(handler.addMember(bob, matter, admin, false)).isNotNull();
        assertThat(handler.screen(admin, matter, bob, "represented the other side")).isNull();
        assertThat(handler.close(alice, matter)).isNull();

        assertThat(audited(Action.ADD_MEMBER)).extracting(SpaceAuditObserver.Entry::actor, SpaceAuditObserver.Entry::subject,
                        SpaceAuditObserver.Entry::applied)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(alice, carol, true),
                        org.assertj.core.groups.Tuple.tuple(bob, admin, false));
        assertThat(audited(Action.ADD_MEMBER).get(1).detail()).contains("only a manager");
        assertThat(audited(Action.SCREEN)).singleElement().satisfies(e -> {
            assertThat(e.actor()).isEqualTo(admin);
            assertThat(e.subject()).isEqualTo(bob);
            assertThat(e.applied()).isTrue();
        });
        assertThat(audited(Action.CLOSE)).hasSize(1);
        assertThat(AUDITED).allSatisfy(e -> assertThat(String.valueOf(e.detail()))
                .doesNotContain("other side").doesNotContain("Smith").doesNotContain("Jones"));
    }

    @Test
    void aChangeWhoseAuditEntryCantBeStored_doesNotHappen() {
        FAIL_NEXT.set(true);

        assertThatThrownBy(() -> handler.addMember(alice, matter, carol, false)).hasMessageContaining("audit store down");

        assertThat(directory.mayEnter(matter, carol)).isFalse();
    }

    @Test
    void aRefusedEntry_isAudited() {
        ProfileContext.set(carol);
        assertThatThrownBy(this::matterLabels).isInstanceOf(SpaceEntryRefused.class);

        assertThat(audited(Action.ENTRY)).singleElement().satisfies(e -> {
            assertThat(e.actor()).isEqualTo(carol);
            assertThat(e.applied()).isFalse();
        });
    }

    @Test
    void openingAndDeleting_areAudited() {
        UUID other = UUID.randomUUID();
        assertThat(handler.open(alice, other, "Estate of Brown")).isNull();
        ProfileContext.set(alice);
        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, true));
        ProfileContext.set(bob);
        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), other, true));

        assertThat(AUDITED).filteredOn(e -> e.action() == Action.OPEN).singleElement()
                .satisfies(e -> assertThat(e.spaceId()).isEqualTo(other));
        assertThat(audited(Action.DELETE)).singleElement().satisfies(e -> assertThat(e.applied()).isTrue());
        assertThat(AUDITED).filteredOn(e -> e.action() == Action.DELETE && other.equals(e.spaceId())).singleElement()
                .satisfies(e -> assertThat(e.applied()).isFalse());
    }

    @Test
    void anErasedAccount_isAudited() {
        handler.forget(bob);

        assertThat(AUDITED).filteredOn(e -> e.action() == Action.ACCOUNT_ERASED)
                .singleElement().satisfies(e -> assertThat(e.subject()).isEqualTo(bob));
    }

    // ── Closed spaces are read-only ─────────────────────────────────────────

    @Test
    void aClosedSpace_canBeRead_butNothingInItWritten_whateverTheKindOfWrite() {
        ProfileContext.set(alice);
        TenantProbeRecord kept = scope.callAs(matter, () -> repository.save(TenantProbeRecord.labelled("motion")));
        assertThat(handler.close(alice, matter)).isNull();

        assertThatThrownBy(() -> saveInMatter("late filing")).hasStackTraceContaining("is closed");
        assertThatThrownBy(() -> scope.runAs(matter, () -> {
            TenantProbeRecord row = repository.findById(kept.getId()).orElseThrow();
            row.setLabel("edited");
            repository.save(row);
        })).hasStackTraceContaining("is closed");
        assertThatThrownBy(() -> scope.runAs(matter, () -> {
            TenantProbeRecord row = repository.findById(kept.getId()).orElseThrow();
            row.getTags().add("more");
            repository.save(row);
        })).hasStackTraceContaining("is closed");
        assertThatThrownBy(() -> scope.runAs(matter, () -> repository.deleteById(kept.getId())))
                .hasStackTraceContaining("is closed");

        assertThat(matterLabels()).containsExactly("motion");
        assertThat(scope.callAs(matter, () -> repository.findById(kept.getId()).orElseThrow().getTags()))
                .containsExactly("motion-tag");
        assertThat(audited(Action.WRITE_CLOSED)).hasSize(4).allSatisfy(e -> assertThat(e.actor()).isEqualTo(alice));
    }

    @Test
    void reopening_allowsWritesAgain_andPersonalDataIsNeverAffected() {
        assertThat(handler.close(alice, matter)).isNull();
        ProfileContext.set(alice);
        repository.save(TenantProbeRecord.labelled("alice-personal"));
        assertThat(handler.reopen(alice, matter)).isNull();

        saveInMatter("after reopening");

        assertThat(matterLabels()).containsExactly("after reopening");
        assertThat(labels()).containsExactly("alice-personal");
    }

    @Test
    void aClosedSpace_canStillBeDeleted() {
        ProfileContext.set(alice);
        saveInMatter("motion");
        assertThat(handler.close(alice, matter)).isNull();

        persistence.onDelete(new SpaceMessage.DeleteAction(UUID.randomUUID(), matter, true));

        assertThat(jdbc.queryForObject("select count(*) from tenant_probe where profile_id = ?", Integer.class,
                "space:" + matter)).isZero();
        assertThat(directory.isGone(matter)).isTrue();
    }

    // -------------------------------------------------------------------------

    private static Path createFilesFolder() {
        try {
            return Files.createTempDirectory("space-files");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SpringBootApplication(scanBasePackages = {"com.knoden.pim.storage.space", "com.knoden.pim.profile"})
    @EntityScan(basePackages = {"com.knoden.pim.storage.space", "com.knoden.pim.storage.household.tenanttest"})
    @EnableJpaRepositories(basePackages = {"com.knoden.pim.storage.space", "com.knoden.pim.storage.household.tenanttest"})
    @Import({TenantConfiguration.class, TenantRowPurger.class})
    static class TestConfig {

        @Bean
        DefaultFileStorage fileStorage(com.knoden.pim.profile.CurrentProfile currentProfile,
                                       org.springframework.beans.factory.ObjectProvider<JdbcTemplate> jdbc) throws IOException {
            return new DefaultFileStorage(FILES.toString(), 1024 * 1024, currentProfile, jdbc);
        }

        @Bean
        ProfileRoster roster() {
            return () -> PEOPLE.stream().map(id -> new Profile(id, id)).toList();
        }

        @Bean
        SpaceAuditObserver auditLog() {
            return entry -> {
                if (FAIL_NEXT.getAndSet(false)) {
                    throw new IllegalStateException("audit store down");
                }
                AUDITED.add(entry);
            };
        }

        /** Like a law firm: only its administrators set screens. */
        @Bean
        SpacePolicy policy() {
            return new SpacePolicy() {
                @Override
                public boolean mayScreen(String profileId) {
                    return profileId.startsWith("admin-");
                }
            };
        }
    }
}
