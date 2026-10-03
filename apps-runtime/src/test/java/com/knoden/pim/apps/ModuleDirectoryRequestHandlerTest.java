package com.knoden.pim.apps;

import com.knoden.pim.events.messages.ModuleDirectoryMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModuleDirectoryRequestHandlerTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private Environment environment;
    @Mock private ClientSessionBroadcaster clientSessionBroadcaster;
    @Mock private CurrentProfile currentProfile;
    @Mock private LiveModuleDirectory liveModuleDirectory;

    private ModuleDirectoryRequestHandler handler;

    @BeforeEach
    void setUp() {
        handler = new ModuleDirectoryRequestHandler(publisher, environment, clientSessionBroadcaster,
                currentProfile, liveModuleDirectory);
    }

    @Test
    void onModuleDirectoryRequest_repliesWithLiveModuleDirectoryContents() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(true);
        List<ModuleDescriptor> modules = List.of(
                new ModuleDescriptor("contacts", "CONTACTS", List.of(), true, false, true, List.of(), true, false, "", null, null));
        when(liveModuleDirectory.all()).thenReturn(modules);
        when(currentProfile.profileId()).thenReturn("verify-test");
        UUID correlationId = UUID.randomUUID();

        handler.onModuleDirectoryRequest(new ModuleDirectoryMessage.Request(correlationId));

        verify(clientSessionBroadcaster).sendToUser("verify-test",
                new ModuleDirectoryMessage.Response(correlationId, modules));
    }

    @Test
    void onModuleDirectoryRequest_whenInactive_doesNotReply() {
        when(environment.getProperty(anyString(), eq(Boolean.class), anyBoolean())).thenReturn(false);

        handler.onModuleDirectoryRequest(new ModuleDirectoryMessage.Request(UUID.randomUUID()));

        verify(clientSessionBroadcaster, never()).sendToUser(anyString(), any());
    }
}
