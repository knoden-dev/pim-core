package com.knoden.pim.storage;

import com.knoden.pim.events.messages.ProfileMessage;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ProfileErasureEventServiceTest {

    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final ProfileDataEraser eraser = mock(ProfileDataEraser.class);
    private final MockEnvironment environment = new MockEnvironment();
    private final ProfileErasureEventService service = new ProfileErasureEventService(publisher, environment, eraser);
    private final UUID correlation = UUID.randomUUID();

    @Test
    void itIsSwitchedWithStorage() {
        assertThat(service.getId()).isEqualTo("storage");
    }

    @Test
    void erase_erasesTheProfile_andSaysStoragesPartIsDone() {
        service.onErase(new ProfileMessage.Erase(correlation, "bob"));

        verify(eraser).erase("bob");
        verify(publisher).publishEvent(new ProfileMessage.Erased(correlation, "bob", ProfileMessage.Erased.STORAGE, null));
    }

    // A failure is reported, never swallowed, so the edition keeps the account and tries again.
    @Test
    void erase_whenErasingFails_saysSo_withoutTheDetails() {
        doThrow(new IllegalStateException("row of alice")).when(eraser).erase("bob");

        service.onErase(new ProfileMessage.Erase(correlation, "bob"));

        verify(publisher).publishEvent(new ProfileMessage.Erased(correlation, "bob", ProfileMessage.Erased.STORAGE,
                "IllegalStateException"));
    }

    @Test
    void erase_whenStorageIsOff_doesNothing() {
        environment.setProperty("pim.storage.active", "false");

        service.onErase(new ProfileMessage.Erase(correlation, "bob"));

        verify(eraser, never()).erase(any());
        verify(publisher, never()).publishEvent(any());
    }
}
