package com.knoden.pim.storage;

import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.storage.portable.ImportRefused;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProfilePortabilityEventServiceTest {

    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final ProfileDataPorter porter = mock(ProfileDataPorter.class);
    private final MockEnvironment environment = new MockEnvironment();
    private final ProfilePortabilityEventService service = new ProfilePortabilityEventService(publisher, environment, porter);
    private final UUID correlation = UUID.randomUUID();
    private final Path folder = Path.of("/work/export-1");

    @Test
    void itIsSwitchedWithStorage() {
        assertThat(service.getId()).isEqualTo("storage");
    }

    @Test
    void export_writesStoragesPartInItsOwnSubfolder_andSaysSo() {
        service.onExport(new ProfileMessage.Export(correlation, "bob", folder.toString()));

        verify(porter).exportTo("bob", folder.resolve("storage"));
        verify(publisher).publishEvent(new ProfileMessage.Exported(correlation, "bob", ProfileMessage.Erased.STORAGE, null));
    }

    @Test
    void export_whenItFails_saysSo_withoutTheDetails() {
        doThrow(new IllegalStateException("row of alice")).when(porter).exportTo(any(), any());

        service.onExport(new ProfileMessage.Export(correlation, "bob", folder.toString()));

        verify(publisher).publishEvent(new ProfileMessage.Exported(correlation, "bob", ProfileMessage.Erased.STORAGE,
                "IllegalStateException"));
    }

    @Test
    void import_readsStoragesPart_andPassesOnWhatWasLeftOut() {
        when(porter.importFrom("bob", folder.resolve("storage")))
                .thenReturn(new ProfileDataPorter.Imported(3, 1, List.of("Data of GoneRecord, which this PIM doesn't have")));

        service.onImport(new ProfileMessage.Import(correlation, "bob", folder.toString()));

        verify(publisher).publishEvent(new ProfileMessage.Imported(correlation, "bob", ProfileMessage.Erased.STORAGE, null,
                List.of("Data of GoneRecord, which this PIM doesn't have")));
    }

    // A refusal's words are for the person; anything else is only "see the log".
    @Test
    void import_saysWhyItWasRefused_butNotAnUnexpectedFailuresDetails() {
        when(porter.importFrom(any(), any())).thenThrow(new ImportRefused("This account already has data."));
        service.onImport(new ProfileMessage.Import(correlation, "bob", folder.toString()));
        verify(publisher).publishEvent(new ProfileMessage.Imported(correlation, "bob", ProfileMessage.Erased.STORAGE,
                "This account already has data.", List.of()));

        doThrow(new IllegalStateException("row of alice")).when(porter).importFrom(any(), any());
        service.onImport(new ProfileMessage.Import(correlation, "carol", folder.toString()));
        verify(publisher).publishEvent(new ProfileMessage.Imported(correlation, "carol", ProfileMessage.Erased.STORAGE,
                "Storage couldn't read the data in. See the log for details.", List.of()));
    }

    @Test
    void whenStorageIsOff_nothingHappens() {
        environment.setProperty("pim.storage.active", "false");

        service.onExport(new ProfileMessage.Export(correlation, "bob", folder.toString()));
        service.onImport(new ProfileMessage.Import(correlation, "bob", folder.toString()));

        verify(porter, never()).exportTo(any(), any());
        verify(porter, never()).importFrom(any(), any());
        verify(publisher, never()).publishEvent(any());
    }
}
