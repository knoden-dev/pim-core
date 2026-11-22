package com.knoden.pim.apps;

import com.knoden.pim.events.data.FormRequest;
import com.knoden.pim.events.messages.ActionRelayMessage;
import com.knoden.pim.events.messages.AppUiMessage;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.messages.RequestRefused;
import com.knoden.pim.events.messages.SkillMessage;
import com.knoden.pim.profile.CurrentProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A skill's ad hoc form: shown, checked against its own fields, answered once, kept per profile. */
@ExtendWith(MockitoExtension.class)
class AdHocFormHandlerTest {

    @Mock private ApplicationEventPublisher publisher;
    @Mock private CurrentProfile currentProfile;
    @Mock private LiveModuleDirectory liveModuleDirectory;

    private AdHocFormHandler handler;
    private final UUID conversationId = UUID.randomUUID();
    private final FormRequest request = new FormRequest("New meeting", List.of(
            new FormRequest.Field("title", "What is it?", "text", true, List.of(), "Dentist"),
            new FormRequest.Field("start", "When?", "datetime", true, List.of(), null)));

    @BeforeEach
    void setUp() {
        handler = new AdHocFormHandler(publisher, new MockEnvironment(), new AdHocFormStore(), currentProfile, liveModuleDirectory);
    }

    private void as(String profileId) {
        when(currentProfile.boundProfileId()).thenReturn(Optional.ofNullable(profileId));
    }

    private <T> T lastSent(Class<T> type) {
        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(publisher, org.mockito.Mockito.atLeastOnce()).publishEvent(sent.capture());
        return type.cast(sent.getValue());
    }

    private AppUiMessage.AdHocForm shown() {
        as("sam");
        handler.onSkillReply(new SkillMessage.Reply(conversationId, "calendarSkill", "A few details are needed.",
                List.of(), false, "{}", request));
        return lastSent(AppUiMessage.AdHocForm.class);
    }

    @Test
    void aReplyWithAForm_showsItPrefilled() {
        AppUiMessage.AdHocForm form = shown();

        assertThat(form.conversationId()).isEqualTo(conversationId);
        assertThat(form.title()).isEqualTo("New meeting");
        assertThat(form.submitLabel()).isEqualTo(AdHocFormHandler.SUBMIT_LABEL);
        assertThat(form.html()).contains("data-k=\"title\"", "value=\"Dentist\"", "YYYY-MM-DD HH:mm");
    }

    @Test
    void aReplyWithNoForm_showsNothing() {
        handler.onSkillReply(new SkillMessage.Reply(conversationId, "calendarSkill", "Done.", List.of(), true));

        verify(publisher, never()).publishEvent(any(Object.class));
    }

    // No fallback identity: with no profile, no form is kept or shown.
    @Test
    void withNoProfile_noFormIsShown() {
        as(null);

        handler.onSkillReply(new SkillMessage.Reply(conversationId, "calendarSkill", "x", List.of(), false, "{}", request));

        verify(publisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void answersNamingAPageThisProfileIsntShown_areRefused() {
        AppUiMessage.AdHocForm form = shown();
        when(liveModuleDirectory.findShown("accounts")).thenReturn(Optional.empty());

        handler.onSubmit(new ActionRelayMessage.AdHocFormSubmit("accounts", conversationId, form.formId(),
                Map.of("title", "Dentist", "start", "2026-10-27 14:30")));

        verify(publisher).publishEvent(new RequestRefused("apps", "an action for a page this profile isn't shown"));
    }

    @Test
    void theAnswersBecomeTheUsersNextTurn_once() {
        AppUiMessage.AdHocForm form = shown();
        ClientContextHandler calendar = mock(ClientContextHandler.class);
        EventMessage turn = mock(EventMessage.class);
        when(liveModuleDirectory.findShown("calendar")).thenReturn(Optional.of(calendar));
        when(calendar.buildSubmitMessage(conversationId, "What is it?: Dentist\nWhen?: 2026-10-27 14:30")).thenReturn(turn);
        Map<String, String> values = Map.of("title", "Dentist", "start", "2026-10-27 14:30");

        handler.onSubmit(new ActionRelayMessage.AdHocFormSubmit("calendar", conversationId, form.formId(), values));
        verify(publisher).publishEvent(turn);

        handler.onSubmit(new ActionRelayMessage.AdHocFormSubmit("calendar", conversationId, form.formId(), values));
        assertThat(lastSent(AppUiMessage.FormRejected.class).error()).isEqualTo(AdHocFormHandler.NO_LONGER_OPEN);
    }

    @Test
    void answersThatBreakTheFormsRules_comeBackAsTheSameFormFilledWithTheError() {
        AppUiMessage.AdHocForm form = shown();

        handler.onSubmit(new ActionRelayMessage.AdHocFormSubmit("calendar", conversationId, form.formId(),
                Map.of("title", "Dentist", "start", "next Tuesday")));

        AppUiMessage.AdHocForm again = lastSent(AppUiMessage.AdHocForm.class);
        assertThat(again).isNotSameAs(form);
        assertThat(again.formId()).isEqualTo(form.formId());
        assertThat(again.title()).isEqualTo(form.title());
        assertThat(again.html()).contains("When? must be a valid date and time").contains("Dentist").contains("next Tuesday");
        verify(liveModuleDirectory, never()).get(any());
    }

    // Ids come from clients: another profile sending the same ids finds no form.
    @Test
    void anotherProfile_cannotAnswerTheForm() {
        AppUiMessage.AdHocForm form = shown();
        as("alex");

        handler.onSubmit(new ActionRelayMessage.AdHocFormSubmit("calendar", conversationId, form.formId(),
                Map.of("title", "x", "start", "2026-10-27 14:30")));

        assertThat(lastSent(AppUiMessage.FormRejected.class).error()).isEqualTo(AdHocFormHandler.NO_LONGER_OPEN);
        verify(liveModuleDirectory, never()).get(any());
    }

    @Test
    void theStoreKeepsOnlyAProfilesNewestForms() {
        AdHocFormStore store = new AdHocFormStore();
        UUID first = UUID.randomUUID();
        UUID others = UUID.randomUUID();
        store.put("sam", conversationId, first, new AdHocFormStore.OpenForm("A", List.of()));
        store.put("alex", conversationId, others, new AdHocFormStore.OpenForm("A", List.of()));
        for (int i = 0; i < AdHocFormStore.MAX_OPEN_PER_PROFILE; i++) {
            store.put("sam", conversationId, UUID.randomUUID(), new AdHocFormStore.OpenForm("A", List.of()));
        }

        assertThat(store.get("sam", conversationId, first)).isEmpty();
        assertThat(store.get("alex", conversationId, others)).isPresent();
    }
}
