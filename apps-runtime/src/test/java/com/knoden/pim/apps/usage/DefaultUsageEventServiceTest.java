package com.knoden.pim.apps.usage;

import com.knoden.pim.apps.ClientSessionBroadcaster;
import com.knoden.pim.apps.LiveModuleDirectory;
import com.knoden.pim.events.StorageAvailable;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.events.messages.UsageMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The ranking's Messenger asks storage over the bus and passes its answer on. */
class DefaultUsageEventServiceTest {

    private final LiveModuleDirectory modules = mock(LiveModuleDirectory.class);
    private final ClientSessionBroadcaster broadcaster = mock(ClientSessionBroadcaster.class);
    private final List<Object> sent = new ArrayList<>();
    private final ApplicationEventPublisher publisher = sent::add;
    /** The profile bound to the thread; a test switches it to act as another. */
    private String profileId = "rivera";
    private final CurrentProfile currentProfile = () -> profileId;
    private final DefaultUsageEventService service;

    DefaultUsageEventServiceTest() {
        when(modules.all()).thenReturn(List.of(descriptor("notes"), descriptor("diary"), descriptor("mail")));
        service = new DefaultUsageEventService(publisher, new MockEnvironment(), modules, broadcaster, currentProfile,
                storage(new StorageAvailable() {}));
    }

    /** The context's StorageAvailable: {@code null} is an application without storage (a client). */
    private static ObjectProvider<StorageAvailable> storage(StorageAvailable bean) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (bean != null) beans.addBean("storage", bean);
        return beans.getBeanProvider(StorageAvailable.class);
    }

    private static ModuleDescriptor descriptor(String id) {
        return new ModuleDescriptor(id, id.toUpperCase(), List.of(), true, false, true, List.of(), true, false, "", null, null);
    }

    private <T> List<T> sent(Class<T> type) {
        return sent.stream().filter(type::isInstance).map(type::cast).toList();
    }

    @Test
    void aSwitchIntoAnActiveApp_isSentToStorage_anythingElseIsnt() {
        service.onRecorded(new UsageMessage.Recorded("diary"));
        service.onRecorded(new UsageMessage.Recorded("../../etc"));

        assertThat(sent(StorageMessage.RecordUsage.class)).extracting(StorageMessage.RecordUsage::moduleId)
                .containsExactly("diary");
    }

    @Test
    void theSignInQuestion_asksStorage_andPassesOnItsRankingOfActiveApps() {
        UUID question = UUID.randomUUID();

        service.onRankingRequested(new UsageMessage.RankingRequested(question));
        UUID requestId = sent(StorageMessage.RankUsage.class).getFirst().requestId();
        service.onUsageRanked(new StorageMessage.UsageRanked(requestId, List.of("mail", "retired-app", "notes")));

        UsageMessage.RankedModules answer = new UsageMessage.RankedModules(question, List.of("mail", "notes"));
        assertThat(sent(UsageMessage.RankedModules.class)).containsExactly(answer);
        verify(broadcaster).sendToUser("rivera", answer);
    }

    // A ranking goes only to whoever asked, once; and storage failing still gets the bar shown.
    @Test
    void anAnswer_reachesOnlyItsQuestion_andAFailureIsAnEmptyRanking() {
        UUID question = UUID.randomUUID();
        service.onRankingRequested(new UsageMessage.RankingRequested(question));
        UUID requestId = sent(StorageMessage.RankUsage.class).getFirst().requestId();

        service.onUsageRanked(new StorageMessage.UsageRanked(UUID.randomUUID(), List.of("mail")));
        profileId = "someone-else";
        service.onUsageRanked(new StorageMessage.UsageRanked(requestId, List.of("mail")));
        assertThat(sent(UsageMessage.RankedModules.class)).isEmpty();

        profileId = "rivera";
        service.onRankingRequested(new UsageMessage.RankingRequested(question));
        UUID again = sent(StorageMessage.RankUsage.class).getLast().requestId();
        service.onUsageRankFailed(new StorageMessage.UsageRankFailed(again, "no"));

        ArgumentCaptor<UsageMessage.RankedModules> answer = ArgumentCaptor.forClass(UsageMessage.RankedModules.class);
        verify(broadcaster).sendToUser(org.mockito.ArgumentMatchers.eq("rivera"), answer.capture());
        assertThat(answer.getValue()).isEqualTo(new UsageMessage.RankedModules(question, List.of()));
    }

    @Test
    void withoutStorage_nothingIsSent_andTheRankingIsEmpty() {
        DefaultUsageEventService client = new DefaultUsageEventService(publisher, new MockEnvironment(), modules,
                broadcaster, currentProfile, storage(null));
        UUID question = UUID.randomUUID();

        client.onRecorded(new UsageMessage.Recorded("diary"));
        client.onRankingRequested(new UsageMessage.RankingRequested(question));

        assertThat(sent(StorageMessage.class)).isEmpty();
        assertThat(sent(UsageMessage.RankedModules.class)).containsExactly(new UsageMessage.RankedModules(question, List.of()));
    }

    // Spring builds it (live-caught: with two constructors and none marked, an application didn't start).
    @Test
    void springCreatesIt() {
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.registerBean(LiveModuleDirectory.class, () -> modules);
            context.registerBean(ClientSessionBroadcaster.class, () -> broadcaster);
            context.registerBean(CurrentProfile.class, () -> currentProfile);
            context.register(DefaultUsageEventService.class);
            context.refresh();
            UUID question = UUID.randomUUID();

            // No storage in this context, so the sign-in question is answered at once, and empty.
            context.getBean(DefaultUsageEventService.class).onRankingRequested(new UsageMessage.RankingRequested(question));
            verify(broadcaster).sendToUser(org.mockito.ArgumentMatchers.eq("rivera"),
                    org.mockito.ArgumentMatchers.eq(new UsageMessage.RankedModules(question, List.of())));
        }
    }

    @Test
    void aQuestionWithoutAnId_isNotAnswered() {
        service.onRankingRequested(new UsageMessage.RankingRequested(null));

        assertThat(sent).isEmpty();
        verify(broadcaster, never()).sendToUser(anyString(), org.mockito.ArgumentMatchers.any());
    }
}
