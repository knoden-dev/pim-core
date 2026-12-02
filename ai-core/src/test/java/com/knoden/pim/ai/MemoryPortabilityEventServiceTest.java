package com.knoden.pim.ai;

import com.knoden.pim.ai.vector.MemoryImportRefused;
import com.knoden.pim.ai.vector.MemoryPorter;
import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.profile.ProfileContext;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemoryPortabilityEventServiceTest {

    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final MemoryPorter porter = mock(MemoryPorter.class);
    private final MockEnvironment environment = new MockEnvironment();
    private final MemoryPortabilityEventService service = new MemoryPortabilityEventService(publisher, environment, porter);
    private final UUID correlation = UUID.randomUUID();
    private final Path folder = Path.of("/work/export-1");

    @Test
    void itIsSwitchedWithTheAi() {
        assertThat(service.getId()).isEqualTo("ai");
    }

    @Test
    void export_writesTheMemoryAsThePerson_inItsOwnSubfolder() {
        AtomicReference<String> actingFor = new AtomicReference<>();
        when(porter.exportTo(folder.resolve("memory"))).thenAnswer(call -> {
            actingFor.set(ProfileContext.get());
            return 2;
        });

        service.onExport(new ProfileMessage.Export(correlation, "bob", folder.toString()));

        assertThat(actingFor.get()).isEqualTo("bob");
        verify(publisher).publishEvent(new ProfileMessage.Exported(correlation, "bob", ProfileMessage.Erased.MEMORY, null));
    }

    @Test
    void import_readsTheMemoryAsThePerson_andPassesOnWhatWasLeftOut() {
        AtomicReference<String> actingFor = new AtomicReference<>();
        when(porter.importFrom(folder.resolve("memory"))).thenAnswer(call -> {
            actingFor.set(ProfileContext.get());
            return new MemoryPorter.Imported(1, List.of("Memories of a kind this PIM doesn't keep (HOLOGRAM)"));
        });

        service.onImport(new ProfileMessage.Import(correlation, "bob", folder.toString()));

        assertThat(actingFor.get()).isEqualTo("bob");
        verify(publisher).publishEvent(new ProfileMessage.Imported(correlation, "bob", ProfileMessage.Erased.MEMORY, null,
                List.of("Memories of a kind this PIM doesn't keep (HOLOGRAM)")));
    }

    @Test
    void import_saysWhyItWasRefused_butNotAnUnexpectedFailuresDetails() {
        when(porter.importFrom(any())).thenThrow(new MemoryImportRefused("This account's AI memory isn't empty."));
        service.onImport(new ProfileMessage.Import(correlation, "bob", folder.toString()));
        verify(publisher).publishEvent(new ProfileMessage.Imported(correlation, "bob", ProfileMessage.Erased.MEMORY,
                "This account's AI memory isn't empty.", List.of()));

        org.mockito.Mockito.doThrow(new IllegalStateException("Alice likes tea.")).when(porter).importFrom(any());
        service.onImport(new ProfileMessage.Import(correlation, "carol", folder.toString()));
        verify(publisher).publishEvent(new ProfileMessage.Imported(correlation, "carol", ProfileMessage.Erased.MEMORY,
                "The AI's memory couldn't be read in. See the log for details.", List.of()));
    }

    @Test
    void whenTheAiIsOff_nothingHappens() {
        environment.setProperty("pim.ai.active", "false");

        service.onExport(new ProfileMessage.Export(correlation, "bob", folder.toString()));
        service.onImport(new ProfileMessage.Import(correlation, "bob", folder.toString()));

        verify(porter, never()).exportTo(any());
        verify(porter, never()).importFrom(any());
        verify(publisher, never()).publishEvent(any());
    }
}
