package com.knoden.pim.apps.usage;

import com.knoden.pim.apps.ClientSessionBroadcaster;
import com.knoden.pim.apps.LiveModuleDirectory;
import com.knoden.pim.events.messages.UsageMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultUsageEventServiceTest {

    private final AppUsage usage = mock(AppUsage.class);
    private final LiveModuleDirectory modules = mock(LiveModuleDirectory.class);
    private final ClientSessionBroadcaster broadcaster = mock(ClientSessionBroadcaster.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final DefaultUsageEventService service;

    @SuppressWarnings("unchecked")
    DefaultUsageEventServiceTest() {
        ObjectProvider<AppUsage> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(usage);
        CurrentProfile currentProfile = () -> "rivera";
        when(modules.all()).thenReturn(List.of(descriptor("notes"), descriptor("diary"), descriptor("mail")));
        service = new DefaultUsageEventService(publisher, new MockEnvironment(), provider, modules, broadcaster, currentProfile);
    }

    private static ModuleDescriptor descriptor(String id) {
        return new ModuleDescriptor(id, id.toUpperCase(), List.of(), true, false, true, List.of(), true, false, "", null, null);
    }

    @Test
    void aSwitchIntoAnActiveApp_counts_anythingElseDoesnt() {
        service.onRecorded(new UsageMessage.Recorded("diary"));
        service.onRecorded(new UsageMessage.Recorded("../../etc"));

        verify(usage).record("diary");
        verify(usage, never()).record("../../etc");
    }

    @Test
    void theSignInQuestion_getsTheRankingOfActiveApps_onTheBusAndToTheProfilesSessions() {
        UUID question = UUID.randomUUID();
        when(usage.ranking()).thenReturn(List.of("mail", "retired-app", "notes"));

        service.onRankingRequested(new UsageMessage.RankingRequested(question));

        UsageMessage.RankedModules answer = new UsageMessage.RankedModules(question, List.of("mail", "notes"));
        verify(publisher).publishEvent(answer);
        verify(broadcaster).sendToUser("rivera", answer);
    }

    @Test
    void aQuestionWithoutAnId_isNotAnswered() {
        service.onRankingRequested(new UsageMessage.RankingRequested(null));

        verify(broadcaster, never()).sendToUser(anyString(), org.mockito.ArgumentMatchers.any());
    }
}
