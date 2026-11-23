package com.knoden.pim.events.wire;

import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.form.TextFormField;
import com.knoden.pim.events.messages.ActionRelayMessage;
import com.knoden.pim.events.messages.AppUiMessage;
import com.knoden.pim.events.messages.ClientRequest;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.messages.ModuleDirectoryMessage;
import com.knoden.pim.events.messages.UploadMessage;
import com.knoden.pim.events.module.MenuOption;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.events.messages.UiMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppWireCodecTest {

    @Test
    void deserializesConcreteEventMessageSubtypeViaTypeInfo() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());

        ActionRelayMessage.Submit original = new ActionRelayMessage.Submit("contacts", UUID.randomUUID(), "hello");

        String json = mapper.writeValueAsString(original);
        EventMessage roundTripped = mapper.readValue(json, EventMessage.class);

        assertInstanceOf(ActionRelayMessage.Submit.class, roundTripped);
        assertEquals(original, roundTripped);
    }

    @Test
    void carriesAFormSubmitWithItsConversation() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        ActionRelayMessage.FormSubmit original =
                new ActionRelayMessage.FormSubmit("documents", UUID.randomUUID(), java.util.Map.of("title", "Lease"));

        assertEquals(original, mapper.readValue(mapper.writeValueAsString(original), EventMessage.class));
    }

    @Test
    void carriesAnAdHocFormAndItsAnswers() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        AppUiMessage.AdHocForm form = new AppUiMessage.AdHocForm(UUID.randomUUID(), UUID.randomUUID(),
                "New meeting", "<div class=\"pf\"></div>", "Send");
        ActionRelayMessage.AdHocFormSubmit answers = new ActionRelayMessage.AdHocFormSubmit("calendar",
                form.conversationId(), form.formId(), java.util.Map.of("title", "Dentist"));

        assertEquals(form, mapper.readValue(mapper.writeValueAsString(form), UiMessage.class));
        assertEquals(answers, mapper.readValue(mapper.writeValueAsString(answers), EventMessage.class));
    }

    @Test
    void carriesASaveWithItsConversation() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        ActionRelayMessage.SaveInConversation original =
                new ActionRelayMessage.SaveInConversation("compliance", UUID.randomUUID(), "AC-7");

        assertEquals(original, mapper.readValue(mapper.writeValueAsString(original), EventMessage.class));
    }

    @Test
    void carriesAnUploadTicketRequestAndItsTicket() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        UploadMessage.TicketRequested request = new UploadMessage.TicketRequested(UUID.randomUUID());
        UploadMessage.TicketIssued issued = new UploadMessage.TicketIssued(request.correlationId(), "t0k3n", null);

        assertEquals(request, mapper.readValue(mapper.writeValueAsString(request), EventMessage.class));
        assertEquals(issued, mapper.readValue(mapper.writeValueAsString(issued), EventMessage.class));
        // Only the request is client-sendable: a client can't hand itself a ticket.
        assertTrue(ClientRequest.class.isAssignableFrom(UploadMessage.TicketRequested.class));
        assertFalse(ClientRequest.class.isAssignableFrom(UploadMessage.TicketIssued.class));
    }

    @Test
    void carriesADownloadTicket_whichOnlyTheServerSends() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        AppUiMessage.FileDownload download = new AppUiMessage.FileDownload(UUID.randomUUID(), "t0k3n", "Lease.pdf");

        assertEquals(download, mapper.readValue(mapper.writeValueAsString(download), EventMessage.class));
        assertFalse(ClientRequest.class.isAssignableFrom(AppUiMessage.FileDownload.class));
        assertFalse(ClientRequest.class.isAssignableFrom(AppUiMessage.OpenFile.class));
        assertFalse(ClientRequest.class.isAssignableFrom(AppUiMessage.ShowFile.class));
    }

    // A server and a PIM Client may be a release apart: an offer without showOnly opens, as
    // before, and an older client simply ignores the flag.
    @Test
    void aDownloadOfferWithoutShowOnly_opens_andAnUnknownFieldIsIgnored() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        AppUiMessage.FileDownload show = new AppUiMessage.FileDownload(UUID.randomUUID(), "t0k3n", "contacts.vcf", true);
        String json = mapper.writeValueAsString(show);
        assertEquals(show, mapper.readValue(json, EventMessage.class));

        String older = json.replace(",\"showOnly\":true", "");
        assertFalse(older.contains("showOnly"), older);
        AppUiMessage.FileDownload fromOlderServer = (AppUiMessage.FileDownload) mapper.readValue(older, EventMessage.class);
        assertFalse(fromOlderServer.showOnly());

        String newer = json.replace("\"showOnly\":true", "\"showOnly\":true,\"later\":\"x\"");
        assertEquals(show, mapper.readValue(newer, EventMessage.class));
    }

    @Test
    void deserializesARichReplyAsAUiMessage() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());

        AppUiMessage.FormView original = new AppUiMessage.FormView(UUID.randomUUID(), "<form></form>", "Save");

        UiMessage roundTripped = mapper.readValue(mapper.writeValueAsString(original), UiMessage.class);

        assertEquals(original, roundTripped);
    }

    @Test
    void carriesAFormDialogAndAFormRejection() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        AppUiMessage.FormDialog dialog = new AppUiMessage.FormDialog(UUID.randomUUID(), "Add Chapter", "<div></div>", "Save Chapter");
        AppUiMessage.FormRejected rejected = new AppUiMessage.FormRejected(UUID.randomUUID(), "Chapter title is required");

        assertEquals(dialog, mapper.readValue(mapper.writeValueAsString(dialog), UiMessage.class));
        assertEquals(rejected, mapper.readValue(mapper.writeValueAsString(rejected), UiMessage.class));
    }

    @Test
    void theKernelCodecRefusesFormFields() {
        ModuleDirectoryMessage.Response withForm = new ModuleDirectoryMessage.Response(UUID.randomUUID(), List.of(
                new ModuleDescriptor("contacts", "CONTACTS", List.of(), true, false, true,
                        List.of(new TextFormField("name", "Name", true, false)), true, false, null, null, null)));
        String json = AppWireCodec.build().writeValueAsString(withForm);

        assertThrows(JacksonException.class, () -> EventMessageWireCodec.build().readValue(json, EventMessage.class));
    }

    @Test
    void deserializesModuleDirectoryResponseWithNestedFormField() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());

        ModuleDescriptor descriptor = new ModuleDescriptor("contacts", "CONTACTS",
                List.of(new MenuOption("Add Contact", "/show contacts new")), true, false, true,
                List.of(new TextFormField("name", "Name", true, false)), true, true, "/show contacts",
                "ADD CONTACT", true);
        ModuleDirectoryMessage.Response original =
                new ModuleDirectoryMessage.Response(UUID.randomUUID(), List.of(descriptor));

        String json = mapper.writeValueAsString(original);
        EventMessage roundTripped = mapper.readValue(json, EventMessage.class);

        // FormField's concrete leaves are plain classes (not records - see AbstractFormField's own
        // Javadoc for why), so they use identity equals; asserted field-by-field here instead of via
        // ModuleDirectoryMessage.Response's own record equals, which would otherwise always fail
        // across a deserialize round trip regardless of whether the data actually matches.
        assertInstanceOf(ModuleDirectoryMessage.Response.class, roundTripped);
        ModuleDirectoryMessage.Response response = (ModuleDirectoryMessage.Response) roundTripped;
        assertEquals(original.correlationId(), response.correlationId());
        assertEquals(1, response.modules().size());
        ModuleDescriptor roundTrippedDescriptor = response.modules().get(0);
        assertEquals(descriptor.moduleId(), roundTrippedDescriptor.moduleId());
        assertEquals(descriptor.options(), roundTrippedDescriptor.options());
        assertEquals("/show contacts", roundTrippedDescriptor.onOpenCommand());
        assertTrue(roundTrippedDescriptor.keepsConversationOnSave());
        assertEquals("ADD CONTACT", roundTrippedDescriptor.saveLabel());
        assertTrue(roundTrippedDescriptor.closeSkipsToNext());
        assertEquals(1, roundTrippedDescriptor.formFields().size());
        FormField roundTrippedField = roundTrippedDescriptor.formFields().get(0);
        assertInstanceOf(TextFormField.class, roundTrippedField);
        assertEquals("name", roundTrippedField.key());
        assertTrue(roundTrippedField.required());
    }

    @Test
    void readsADescriptorWithoutKeepsConversationOnSaveAsFalse() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        ModuleDescriptor descriptor = new ModuleDescriptor("diary", "DIARY", List.of(), true, false, false,
                List.of(), true, true, "", "SAVE", false);
        String json = mapper.writeValueAsString(new ModuleDirectoryMessage.Response(UUID.randomUUID(), List.of(descriptor)))
                .replace(",\"keepsConversationOnSave\":true", "");

        ModuleDirectoryMessage.Response response = (ModuleDirectoryMessage.Response) mapper.readValue(json, EventMessage.class);

        assertFalse(response.modules().get(0).keepsConversationOnSave());
    }

    @Test
    void readsADescriptorWithoutLabelFieldsAsTheDefaults() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        ModuleDescriptor descriptor = new ModuleDescriptor("mail", "MAIL", List.of(), true, false, false,
                List.of(), false, false, "", "SEND", true);
        String json = mapper.writeValueAsString(new ModuleDirectoryMessage.Response(UUID.randomUUID(), List.of(descriptor)))
                .replace(",\"saveLabel\":\"SEND\"", "")
                .replace(",\"closeSkipsToNext\":true", "");

        ModuleDirectoryMessage.Response response = (ModuleDirectoryMessage.Response) mapper.readValue(json, EventMessage.class);

        assertEquals("SAVE", response.modules().get(0).saveLabel());
        assertFalse(response.modules().get(0).closeSkipsToNext());
    }

    @Test
    void carriesTheNavLabelAndReadsItsAbsenceAsBlank() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        ModuleDescriptor descriptor = new ModuleDescriptor("rss", "RSS", List.of(), true, false, false,
                List.of(), false, true, "", "SAVE", true, "RSS");
        String json = mapper.writeValueAsString(new ModuleDirectoryMessage.Response(UUID.randomUUID(), List.of(descriptor)));

        ModuleDirectoryMessage.Response response = (ModuleDirectoryMessage.Response) mapper.readValue(json, EventMessage.class);
        ModuleDirectoryMessage.Response older = (ModuleDirectoryMessage.Response) mapper.readValue(
                json.replace(",\"navLabel\":\"RSS\"", ""), EventMessage.class);

        assertEquals("RSS", response.modules().get(0).navLabel());
        assertEquals("", older.modules().get(0).navLabel());
    }

    @Test
    void carriesTheAdministrationFlagAndReadsItsAbsenceAsFalse() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        ModuleDescriptor descriptor = new ModuleDescriptor("models", "MODELS", List.of(), false, false, false,
                List.of(), false, false, "", "SAVE", false, "Models", true);
        String json = mapper.writeValueAsString(new ModuleDirectoryMessage.Response(UUID.randomUUID(), List.of(descriptor)));

        ModuleDirectoryMessage.Response response = (ModuleDirectoryMessage.Response) mapper.readValue(json, EventMessage.class);
        ModuleDirectoryMessage.Response older = (ModuleDirectoryMessage.Response) mapper.readValue(
                json.replace(",\"administration\":true", ""), EventMessage.class);

        assertTrue(response.modules().get(0).administration());
        assertFalse(older.modules().get(0).administration());
    }

    @Test
    void roundTripsAnItemView() {
        JsonMapper mapper = AppWireCodec.build(JsonMapper.builder().build());
        AppUiMessage.ItemView view = new AppUiMessage.ItemView(UUID.randomUUID(), "<p>An article</p>");

        EventMessage read = mapper.readValue(mapper.writeValueAsString(view), EventMessage.class);

        assertEquals(view, read);
    }
}
