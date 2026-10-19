package com.knoden.pim.apps;

import com.knoden.pim.events.form.FormField;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Worker: the title and fields of every ad hoc form still open, so its submit is checked against
 * the fields it was made from and nothing else, and a refusal can show the same form again. Conversation and form ids come from clients, so a form is
 * always kept under its profile too: another profile sending the same ids finds nothing. A form is
 * taken out when it is answered; one left unanswered (cancelled, or the window closed) is dropped
 * once its profile has {@link #MAX_OPEN_PER_PROFILE} newer ones, so the store stays small.
 */
@Component
public class AdHocFormStore {

    static final int MAX_OPEN_PER_PROFILE = 20;

    private record Key(String profileId, UUID conversationId, UUID formId) {}

    /** An open form: its title and the fields it was made from. */
    public record OpenForm(String title, List<FormField> fields) {
        public OpenForm {
            fields = List.copyOf(fields);
        }
    }

    private final Map<Key, OpenForm> open = new LinkedHashMap<>();

    public synchronized void put(String profileId, UUID conversationId, UUID formId, OpenForm form) {
        open.put(new Key(profileId, conversationId, formId), form);
        long count = open.keySet().stream().filter(k -> k.profileId().equals(profileId)).count();
        for (Iterator<Key> oldest = open.keySet().iterator(); count > MAX_OPEN_PER_PROFILE && oldest.hasNext(); ) {
            if (oldest.next().profileId().equals(profileId)) {
                oldest.remove();
                count--;
            }
        }
    }

    /** The form, if this profile has it open in that conversation. */
    public synchronized Optional<OpenForm> get(String profileId, UUID conversationId, UUID formId) {
        return Optional.ofNullable(open.get(new Key(profileId, conversationId, formId)));
    }

    /** The form was answered: it is never accepted again. */
    public synchronized void remove(String profileId, UUID conversationId, UUID formId) {
        open.remove(new Key(profileId, conversationId, formId));
    }
}
