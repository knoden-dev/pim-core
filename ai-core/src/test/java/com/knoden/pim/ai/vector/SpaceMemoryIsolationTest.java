package com.knoden.pim.ai.vector;

import com.knoden.pim.ai.AiService;
import com.knoden.pim.ai.DefaultAiEventService;
import com.knoden.pim.ai.skill.AislSkillAdapter;
import com.knoden.pim.ai.skill.ConversationSkillGate;
import com.knoden.pim.events.SpaceDirectory;
import com.knoden.pim.events.data.ConversationResponse;
import com.knoden.pim.events.data.ConversationTurn;
import com.knoden.pim.events.data.Space;
import com.knoden.pim.events.data.SpaceScreen;
import com.knoden.pim.events.messages.MemoryMessage;
import com.knoden.pim.events.messages.SkillMessage;
import com.knoden.pim.events.messages.SpaceMessage;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Shared spaces' memory (docs/SHARED_SPACES.md, rule 6), against a real vector store that filters
 * ({@link SimpleVectorStore}) and the AI module's real memory services and Messenger: what is
 * remembered in a space is the space's, recalled only in it, never in anyone's own memory, and a
 * person taken off or screened from the space reaches none of it from their next message on.
 */
class SpaceMemoryIsolationTest {

    private final AtomicReference<String> profile = new AtomicReference<>("alice");
    private final CurrentProfile currentProfile = () -> {
        String id = profile.get();
        if (id == null) throw new IllegalStateException("no profile");
        return id;
    };
    private final FakeSpaces spaces = new FakeSpaces();
    private final UUID matter = UUID.randomUUID();
    private final UUID otherMatter = UUID.randomUUID();

    private final List<com.knoden.pim.events.SpaceAuditObserver.Entry> audited = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final AislSkillAdapter adapter = mock(AislSkillAdapter.class);

    private DefaultVectorStoreService store;
    private DefaultSavedMemoryRecall recall;
    private SpaceMemoryScope scope;
    private DefaultAiEventService ai;
    private WordEmbeddings embeddings;

    @BeforeEach
    void aliceAndBobAreOnTheMatter_carolIsNot() {
        embeddings = new WordEmbeddings();
        SimpleVectorStore vectors = SimpleVectorStore.builder(embeddings).build();
        store = new DefaultVectorStoreService(vectors, currentProfile);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("vectorStoreService", store);
        beans.addBean("spaceDirectory", spaces);
        DefaultAppMemoryService memory = new DefaultAppMemoryService(beans.getBeanProvider(VectorStoreService.class), currentProfile);
        recall = new DefaultSavedMemoryRecall(beans.getBeanProvider(VectorStoreService.class), currentProfile);
        beans.addBean("audit", (com.knoden.pim.events.SpaceAuditObserver) audited::add);
        scope = new SpaceMemoryScope(beans.getBeanProvider(SpaceDirectory.class), currentProfile,
                beans.getBeanProvider(com.knoden.pim.events.SpaceAuditObserver.class));
        ai = new DefaultAiEventService(publisher, new MockEnvironment(), mock(AiService.class), mock(ConversationSkillGate.class),
                adapter, memory, recall, scope);
        spaces.put(matter, "alice", "bob");
        spaces.put(otherMatter, "alice");
    }

    private void as(String person, Runnable work) {
        profile.set(person);
        work.run();
    }

    private String recallAs(String person, String words) {
        profile.set(person);
        return recall.closestTo(words);
    }

    private String recallInSpaceAs(String person, UUID space, String words) {
        profile.set(person);
        return scope.callAs(space, () -> recall.closestTo(words));
    }

    private void rememberInMatter(String person, String key, String text) {
        as(person, () -> ai.onMemoryInSpace(new MemoryMessage.InSpace(matter,
                new MemoryMessage.Remember("matters", key, text))));
    }

    // ── Kept apart ─────────────────────────────────────────────────────────

    @Test
    void rememberedInASpace_isTheSpaces_andNeverInThePersonsOwnMemory() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");
        as("alice", () -> ai.onRemember(new MemoryMessage.Remember("notes", "n1", "dentist appointment friday")));

        assertThat(recallAs("alice", "settlement offer")).doesNotContain("settlement");
        assertThat(recallInSpaceAs("alice", matter, "settlement offer")).contains("settlement offer forty thousand");
        assertThat(recallInSpaceAs("alice", matter, "dentist appointment")).doesNotContain("dentist");
        assertThat(recallAs("alice", "dentist appointment")).contains("dentist appointment friday");
    }

    @Test
    void everyoneOnTheSpace_recallsIt_butNoOtherSpaceDoes() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");

        assertThat(recallInSpaceAs("bob", matter, "settlement offer")).contains("settlement");
        assertThat(recallInSpaceAs("alice", otherMatter, "settlement offer")).isEmpty();
        assertThat(recallAs("bob", "settlement offer")).isEmpty();
    }

    @Test
    void storedDocuments_carryTheSpaceAsOwner() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");

        profile.set("alice");
        List<MemoryDocument> inSpace = scope.callAs(matter, () -> store.allOfProfile(10));
        assertThat(inSpace).singleElement().satisfies(d -> assertThat(d.getUserId()).isEqualTo("space:" + matter));
        assertThat(store.allOfProfile(10)).isEmpty();
    }

    // ── Who gets in ─────────────────────────────────────────────────────────

    @Test
    void someoneNotOnTheSpace_canNeitherWriteNorRead_itsMemory() {
        rememberInMatter("carol", "m1", "carol was here");
        rememberInMatter("alice", "m2", "settlement offer forty thousand");

        assertThatThrownBy(() -> recallInSpaceAs("carol", matter, "settlement")).isInstanceOf(SpaceMemoryScope.SpaceMemoryRefused.class);
        assertThat(recallInSpaceAs("alice", matter, "carol was here")).doesNotContain("carol");
        assertThat(recallAs("carol", "carol was here")).as("a refused message never falls back to the person's own memory").isEmpty();
        assertThat(audited).as("every refusal is audited, naming who and which space")
                .hasSize(2).allSatisfy(e -> {
                    assertThat(e.action()).isEqualTo(com.knoden.pim.events.SpaceAuditObserver.Action.MEMORY_ENTRY);
                    assertThat(e.actor()).isEqualTo("carol");
                    assertThat(e.spaceId()).isEqualTo(matter);
                    assertThat(e.applied()).isFalse();
                });
    }

    @Test
    void someoneTakenOff_orScreened_reachesNothingFromTheirNextMessage() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");
        assertThat(recallInSpaceAs("bob", matter, "settlement offer")).contains("settlement");

        spaces.remove(matter, "bob");

        assertThatThrownBy(() -> recallInSpaceAs("bob", matter, "settlement")).isInstanceOf(SpaceMemoryScope.SpaceMemoryRefused.class);
        assertThat(recallAs("bob", "settlement offer")).as("nothing of the matter stayed in their own memory").isEmpty();
        profile.set("bob");
        assertThat(store.allOfProfile(100)).isEmpty();
    }

    @Test
    void forgettingInASpace_forgetsOnlyTheSpacesRecord() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");
        as("alice", () -> ai.onRemember(new MemoryMessage.Remember("matters", "m1", "settlement offer my own note")));

        as("alice", () -> ai.onMemoryInSpace(new MemoryMessage.InSpace(matter, new MemoryMessage.Forget("matters", List.of("m1")))));

        assertThat(recallInSpaceAs("alice", matter, "settlement offer")).isEmpty();
        assertThat(recallAs("alice", "settlement offer")).contains("my own note");
    }

    @Test
    void forgettingAsThePerson_neverReachesTheSpace() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");

        as("alice", () -> ai.onForget(new MemoryMessage.Forget("matters", List.of("m1"))));

        assertThat(recallInSpaceAs("alice", matter, "settlement offer")).contains("settlement");
    }

    @Test
    void aCatchUpInASpace_isAnsweredForTheSpace_andMarkedThere() {
        as("alice", () -> ai.onMemoryInSpace(new MemoryMessage.InSpace(matter, new MemoryMessage.CatchUpCheck("matters", 1))));

        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(sent.capture());
        assertThat(sent.getValue()).isEqualTo(new MemoryMessage.InSpace(matter, new MemoryMessage.CatchUpWanted("matters", 1)));

        as("alice", () -> ai.onMemoryInSpace(new MemoryMessage.InSpace(matter,
                new MemoryMessage.CatchUp("matters", 1, List.of(new MemoryMessage.Record("m1", "settlement offer forty thousand"))))));
        assertThat(recallInSpaceAs("bob", matter, "settlement offer")).contains("settlement");
        // The person's own memory hasn't had the space's catch-up: their own check is still answered.
        as("alice", () -> ai.onCatchUpCheck(new MemoryMessage.CatchUpCheck("matters", 1)));
        verify(publisher).publishEvent(new MemoryMessage.CatchUpWanted("matters", 1));
    }

    @Test
    void movingAPersonsMemory_isRefusedInsideASpace(@org.junit.jupiter.api.io.TempDir Path folder) {
        MemoryPorter porter = new MemoryPorter(beansWith(store), currentProfile, 1000, 10_000);
        profile.set("alice");

        assertThatThrownBy(() -> scope.runAs(matter, () -> porter.exportTo(folder)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside any space");
    }

    // ── Skills ──────────────────────────────────────────────────────────────

    @Test
    void aSkillInASpace_getsTheSpacesMemories_neverThePersons() {
        rememberInMatter("alice", "m1", "opposing counsel is Dana Reyes");
        as("alice", () -> ai.onRemember(new MemoryMessage.Remember("notes", "n1", "opposing team Dana birthday party")));
        List<ConversationTurn> turns = List.of(new ConversationTurn(ConversationTurn.Role.USER, "who is opposing counsel Dana"));
        when(adapter.declaresParam("matterSkill", SavedMemoryRecall.SKILL_PARAM)).thenReturn(true);
        when(adapter.invokeWithJson(eq("matterSkill"), eq(turns), anyMap()))
                .thenReturn(new AislSkillAdapter.SkillOutput(new ConversationResponse("Dana Reyes.", List.of(), true, null), "{}"));

        as("alice", () -> ai.onSkillInvokeInSpace(new SkillMessage.InvokeInSpace(matter,
                new SkillMessage.Invoke(UUID.randomUUID(), "matterSkill", turns, Map.of()))));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> params = ArgumentCaptor.forClass(Map.class);
        verify(adapter).invokeWithJson(eq("matterSkill"), eq(turns), params.capture());
        assertThat(params.getValue().get(SavedMemoryRecall.SKILL_PARAM)).contains("Dana Reyes").doesNotContain("birthday");
    }

    @Test
    void aSkillInASpaceTheyArentOn_isRefused_withAReply_andNeverRuns() {
        UUID conversation = UUID.randomUUID();
        as("carol", () -> ai.onSkillInvokeInSpace(new SkillMessage.InvokeInSpace(matter,
                new SkillMessage.Invoke(conversation, "matterSkill", List.of(), Map.of()))));

        verify(adapter, never()).invokeWithJson(any(), any(), any());
        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(sent.capture());
        assertThat(sent.getValue()).isInstanceOfSatisfying(SkillMessage.Reply.class,
                r -> assertThat(r.conversationId()).isEqualTo(conversation));
    }

    // ── Deleting ───────────────────────────────────────────────────────────

    @Test
    void aDeletedSpacesMemory_goes_butALiveOnesNeverDoes() {
        rememberInMatter("alice", "m1", "settlement offer forty thousand");
        profile.set("alice");
        scope.runAs(otherMatter, () -> ai.onRemember(new MemoryMessage.Remember("matters", "b1", "estate inventory list")));

        as("alice", () -> ai.onSpaceDeleted(new SpaceMessage.Deleted(matter)));
        assertThat(recallInSpaceAs("alice", matter, "settlement offer")).as("still exists: kept").contains("settlement");

        spaces.delete(matter);
        as("alice", () -> ai.onSpaceDeleted(new SpaceMessage.Deleted(matter)));

        spaces.put(matter, "alice");
        assertThat(recallInSpaceAs("alice", matter, "settlement offer")).isEmpty();
        assertThat(recallInSpaceAs("alice", otherMatter, "estate inventory")).contains("estate");
    }

    @Test
    void aMemoryStillBeingWritten_whenTheSpaceIsDeleted_doesntOutliveIt() throws Exception {
        // Embedding takes a while (a second on a local model): the space is deleted, and its memory
        // forgotten, on another thread before this write reaches the store.
        embeddings.whileEmbedding = () -> {
            Thread deleting = new Thread(() -> {
                spaces.delete(matter);
                profile.set("alice");
                ai.onSpaceDeleted(new SpaceMessage.Deleted(matter));
            });
            deleting.start();
            try {
                deleting.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        rememberInMatter("alice", "m1", "settlement offer forty thousand");
        embeddings.whileEmbedding = null;

        spaces.put(matter, "alice");
        assertThat(recallInSpaceAs("alice", matter, "settlement offer")).isEmpty();
    }

    // -------------------------------------------------------------------------

    private static org.springframework.beans.factory.ObjectProvider<VectorStoreService> beansWith(VectorStoreService service) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("vectorStoreService", service);
        return beans.getBeanProvider(VectorStoreService.class);
    }

    /** Who is on which space; entry rules as storage's (on it and not removed). */
    private static final class FakeSpaces implements SpaceDirectory {
        private final Map<UUID, Set<String>> members = new ConcurrentHashMap<>();

        void put(UUID space, String... people) {
            members.put(space, ConcurrentHashMap.newKeySet());
            members.get(space).addAll(List.of(people));
        }

        void remove(UUID space, String person) {
            members.get(space).remove(person);
        }

        void delete(UUID space) {
            members.remove(space);
        }

        @Override public List<Space> spacesOf(String profileId) { return List.of(); }
        @Override public Optional<Space> space(UUID spaceId, String profileId) { return Optional.empty(); }
        @Override public List<SpaceScreen> screensOf(UUID spaceId, String profileId) { return List.of(); }

        @Override
        public boolean mayEnter(UUID spaceId, String profileId) {
            return members.getOrDefault(spaceId, Set.of()).contains(profileId);
        }

        @Override
        public boolean isGone(UUID spaceId) {
            return !members.containsKey(spaceId);
        }
    }

    /**
     * A tiny embedding: one dimension per word hashed into 64 buckets, normalised. Texts sharing words
     * are close; texts sharing none score 0, below every recall threshold.
     */
    private static final class WordEmbeddings implements EmbeddingModel {
        /** Runs once, the next time something is embedded: what happens meanwhile elsewhere. */
        volatile Runnable whileEmbedding;

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            Runnable meanwhile = whileEmbedding;
            whileEmbedding = null;
            if (meanwhile != null) meanwhile.run();
            List<Embedding> out = new ArrayList<>();
            for (String text : request.getInstructions()) {
                out.add(new Embedding(embedText(text), out.size()));
            }
            return new EmbeddingResponse(out);
        }

        @Override
        public float[] embed(Document document) {
            Runnable meanwhile = whileEmbedding;
            whileEmbedding = null;
            if (meanwhile != null) meanwhile.run();
            return embedText(document.getText());
        }

        private static float[] embedText(String text) {
            float[] v = new float[64];
            for (String word : text.toLowerCase().split("[^a-z0-9]+")) {
                if (!word.isEmpty()) v[Math.floorMod(word.hashCode(), 64)] += 1;
            }
            double norm = 0;
            for (float x : v) norm += x * x;
            if (norm == 0) { v[0] = 1; return v; }
            for (int i = 0; i < v.length; i++) v[i] = (float) (v[i] / Math.sqrt(norm));
            return v;
        }

        @Override
        public int dimensions() {
            return 64;
        }
    }
}
