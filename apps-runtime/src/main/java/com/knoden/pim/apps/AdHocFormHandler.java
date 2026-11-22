package com.knoden.pim.apps;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.data.FormRequest;
import com.knoden.pim.events.form.AdHocForms;
import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.messages.ActionRelayMessage;
import com.knoden.pim.events.messages.AppUiMessage;
import com.knoden.pim.events.messages.SkillMessage;
import com.knoden.pim.events.view.FormViewRenderer;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Messenger for ad hoc forms: when a skill's reply asks for several details at once
 * ({@link SkillMessage.Reply#form()}), shows the user a form for them instead of a run of
 * questions, and turns the answers into the user's next turn in that conversation, so the app's
 * skill carries on as if they had been typed. No app needs code for this; a skill only has to ask.
 * <p>
 * Work without a profile is refused, both ways: the form's fields are kept per profile
 * ({@link AdHocFormStore}), never in a shared bucket.
 */
@Slf4j
@Component
public class AdHocFormHandler extends BaseEventService {

    static final String DEFAULT_TITLE = "A few details";
    static final String SUBMIT_LABEL = "Send";
    static final String NO_LONGER_OPEN = "This form is no longer open. Please ask again.";

    private final AdHocFormStore store;
    private final CurrentProfile currentProfile;
    private final LiveModuleDirectory liveModuleDirectory;

    public AdHocFormHandler(ApplicationEventPublisher publisher, Environment env, AdHocFormStore store,
                            CurrentProfile currentProfile, LiveModuleDirectory liveModuleDirectory) {
        super(publisher, env);
        this.store = store;
        this.currentProfile = currentProfile;
        this.liveModuleDirectory = liveModuleDirectory;
    }

    @EventListener
    public void onSkillReply(SkillMessage.Reply reply) {
        if (!isActive() || reply.form() == null) return;
        Optional<String> profileId = currentProfile.boundProfileId();
        if (profileId.isEmpty()) {
            log.warn("Skill '{}' asked for a form with no profile bound; not shown", reply.skill());
            return;
        }
        FormRequest request = reply.form();
        List<FormField> fields = AdHocForms.fields(request);
        String title = request.title() == null || request.title().isBlank() ? DEFAULT_TITLE : request.title().strip();
        UUID formId = UUID.randomUUID();
        store.put(profileId.get(), reply.conversationId(), formId, new AdHocFormStore.OpenForm(title, fields));
        send(new AppUiMessage.AdHocForm(reply.conversationId(), formId, title,
                FormViewRenderer.render(title, fields, AdHocForms.values(request), null), SUBMIT_LABEL));
    }

    /** Checked against the fields this profile's form was made from, with the rule every form
     * uses ({@link FormField#firstError}). A refusal sends the same form back (same formId) filled
     * with what was typed and the error above it, so a client only ever shows a form it was given,
     * in the conversation. Answered once only; a form no longer open is a {@code FormRejected}. */
    @EventListener
    public void onSubmit(ActionRelayMessage.AdHocFormSubmit submit) {
        if (!isActive()) return;
        Optional<String> profileId = currentProfile.boundProfileId();
        Optional<AdHocFormStore.OpenForm> form = profileId.flatMap(id -> store.get(id, submit.conversationId(), submit.formId()));
        if (form.isEmpty()) {
            send(new AppUiMessage.FormRejected(submit.conversationId(), NO_LONGER_OPEN));
            return;
        }
        List<FormField> fields = form.get().fields();
        String error = FormField.firstError(fields, submit.fieldValues());
        if (error != null) {
            send(new AppUiMessage.AdHocForm(submit.conversationId(), submit.formId(), form.get().title(),
                    FormViewRenderer.render(form.get().title(), fields, submit.fieldValues(), error), SUBMIT_LABEL));
            return;
        }
        Optional<ClientContextHandler> module = liveModuleDirectory.findShown(submit.moduleId());
        if (module.isEmpty()) {
            log.warn("Refused an ad hoc form's answers for a page this profile isn't shown");
            send(ActionRelayHandler.hiddenPageRefusal());
            return;
        }
        store.remove(profileId.get(), submit.conversationId(), submit.formId());
        log.info("Relaying an ad hoc form's answers to moduleId={} in its conversation", submit.moduleId());
        send(module.get().buildSubmitMessage(submit.conversationId(),
                AdHocForms.answers(fields, submit.fieldValues())));
    }
}
