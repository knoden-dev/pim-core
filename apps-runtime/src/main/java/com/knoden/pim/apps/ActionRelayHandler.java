package com.knoden.pim.apps;

import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.messages.ActionRelayMessage;
import com.knoden.pim.events.messages.AppUiMessage;
import com.knoden.pim.events.messages.RequestRefused;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Answers a Remote-mode client-launcher's ActionRelayMessage by looking up the real ContextHandler
 * for the named moduleId (via LiveModuleDirectory, genuinely populated here - see its own Javadoc)
 * and re-dispatching the real domain EventMessage it builds, exactly as if the action had been
 * submitted locally. Safe to cross the async event bus a second time this way: ProfileContext
 * (per-connection tenancy) is re-snapshotted at every publishEvent dispatch, not just the original
 * inbound one - the same "receive event, send a different event" pattern BaseTaskEventService/
 * BaseContactEventService already use, and this exact multi-hop chain was live-verified for the
 * original STOMP bridge work.
 * <p>
 * A separate class rather than a new method on ModuleDirectoryRequestHandler - different concern
 * (dispatching an action vs answering a metadata query), same "own class per cross-cutting
 * infrastructure responsibility" shape.
 * <p>
 * A client can name any module id, so each relay goes only to a module shown to the profile asking
 * ({@link LiveModuleDirectory#findShown}); anything else is dropped and broadcast as
 * {@link RequestRefused}, which a server audits as a denial.
 */
@Slf4j
@Component
public class ActionRelayHandler extends BaseEventService {

    private final LiveModuleDirectory liveModuleDirectory;

    public ActionRelayHandler(ApplicationEventPublisher publisher, Environment env,
                               LiveModuleDirectory liveModuleDirectory) {
        super(publisher, env);
        this.liveModuleDirectory = liveModuleDirectory;
    }

    @EventListener
    public void onSave(ActionRelayMessage.Save relay) {
        if (!isActive()) return;
        log.info("Relaying Save action for moduleId={}", relay.moduleId());
        shown(relay.moduleId()).ifPresent(h -> send(h.buildSaveMessage(relay.payload())));
    }

    @EventListener
    public void onSaveInConversation(ActionRelayMessage.SaveInConversation relay) {
        if (!isActive()) return;
        log.info("Relaying Save action for moduleId={} in its conversation", relay.moduleId());
        shown(relay.moduleId()).ifPresent(h -> send(h.buildSaveMessage(relay.conversationId(), relay.payload())));
    }

    @EventListener
    public void onFormSave(ActionRelayMessage.FormSave relay) {
        if (!isActive()) return;
        log.info("Relaying FormSave action for moduleId={}", relay.moduleId());
        shown(relay.moduleId()).ifPresent(h -> send(h.buildFormSaveMessage(relay.fieldValues())));
    }

    /** A remote client's form submit is checked here, with the same rule the desktop applies
     * locally ({@link FormField#firstError}), so the browser carries no copy of the field rules;
     * a refusal goes back to the form as {@link AppUiMessage.FormRejected}. */
    @EventListener
    public void onFormSubmit(ActionRelayMessage.FormSubmit relay) {
        if (!isActive()) return;
        log.info("Relaying FormSubmit action for moduleId={} in its conversation", relay.moduleId());
        Optional<ClientContextHandler> shown = shown(relay.moduleId());
        if (shown.isEmpty()) return;
        ClientContextHandler handler = shown.get();
        String error = FormField.firstError(handler.getFormFields(), relay.fieldValues());
        if (error != null) {
            send(new AppUiMessage.FormRejected(relay.conversationId(), error));
            return;
        }
        send(handler.buildFormSubmitMessage(relay.conversationId(), relay.fieldValues()));
    }

    @EventListener
    public void onSubmit(ActionRelayMessage.Submit relay) {
        if (!isActive()) return;
        log.info("Relaying Submit action for moduleId={}", relay.moduleId());
        shown(relay.moduleId()).ifPresent(h -> send(h.buildSubmitMessage(relay.conversationId(), relay.payload())));
    }

    @EventListener
    public void onClear(ActionRelayMessage.Clear relay) {
        if (!isActive()) return;
        log.info("Relaying Clear action for moduleId={}", relay.moduleId());
        shown(relay.moduleId()).ifPresent(h -> send(h.buildClearMessage(relay.conversationId())));
    }

    @EventListener
    public void onClose(ActionRelayMessage.Close relay) {
        if (!isActive()) return;
        log.info("Relaying Close action for moduleId={}", relay.moduleId());
        shown(relay.moduleId()).ifPresent(h -> send(h.buildCloseMessage(relay.conversationId())));
    }

    private Optional<ClientContextHandler> shown(String moduleId) {
        Optional<ClientContextHandler> handler = liveModuleDirectory.findShown(moduleId);
        if (handler.isEmpty()) {
            log.warn("Refused an action for a page this profile isn't shown");
            send(hiddenPageRefusal());
        }
        return handler;
    }

    /** Without the client's module id, which could be any text. */
    static RequestRefused hiddenPageRefusal() {
        return new RequestRefused("apps", "an action for a page this profile isn't shown");
    }
}
