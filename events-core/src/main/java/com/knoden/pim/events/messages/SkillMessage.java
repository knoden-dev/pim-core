package com.knoden.pim.events.messages;

import com.knoden.pim.events.data.ConversationTurn;
import com.knoden.pim.events.data.FormRequest;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * AISL skills, for apps that aren't the AI module: ask the AI module to run a named skill on a
 * conversation ({@link Invoke}) and get its answer back ({@link Reply}), plus the broadcast that a
 * conversation's active skill changed ({@link SkillChanged}). An app's skills are compiled into
 * its own pimi; the AI module registers every generated skill it finds and answers {@link Invoke}
 * for any of them, so apps never depend on the AI stack and the AI module holds no app code.
 * <p>
 * Server-side only: none of these is client-sendable.
 */
public sealed interface SkillMessage extends EventMessage
        permits SkillMessage.Invoke, SkillMessage.InvokeInSpace, SkillMessage.Reply, SkillMessage.SkillChanged {

    /**
     * Run {@code skill} (the generated skill bean's name, e.g. "diaristSkill") on the conversation
     * so far. {@code params} fill the skill's declared {@code param(...)}s by name; an absent one
     * takes the skill's own default. Answered by exactly one {@link Reply} with the same
     * {@code conversationId}, also when the skill fails.
     */
    record Invoke(UUID conversationId, String skill, List<ConversationTurn> conversationHistory,
                  Map<String, String> params) implements SkillMessage {}

    /**
     * {@code invoke} for work in the shared space {@code spaceId} (a law firm's matter): the skill's
     * {@code saved} memories come from the space's memory only, never the person's own, so nothing
     * private to them is put into the space's work. Refused, with a {@link Reply} saying so, when the
     * acting person may not enter the space now.
     */
    record InvokeInSpace(UUID spaceId, Invoke invoke) implements SkillMessage {
        public InvokeInSpace {
            java.util.Objects.requireNonNull(spaceId, "spaceId");
            java.util.Objects.requireNonNull(invoke, "invoke");
        }
    }

    /**
     * The skill's answer in the shared skill envelope: {@code text} for the user, up to a few
     * {@code followUpQuestions}, and whether the skill considers its task {@code finished}. On a
     * failure, {@code text} is a short message the app can show as is.
     * <p>
     * {@code skillJson} is the skill's whole answer as JSON, for a skill whose .aisl contract adds
     * fields of its own beyond the envelope (Worklog's {@code proposedIntent}, say): the app that
     * owns the skill reads them, so the AI module never needs an app's types. Null when the skill
     * didn't answer in JSON (a failure, or plain prose kept as {@code text}).
     * <p>
     * {@code form} is set when the skill needs several details from the user: an ad hoc form
     * asking for all of them at once, which the app layer shows and whose answers come back as the
     * user's next turn. A reply with a form has no {@code followUpQuestions}: the form asks them.
     */
    record Reply(UUID conversationId, String skill, String text, List<String> followUpQuestions,
                 boolean finished, String skillJson, FormRequest form) implements SkillMessage {

        /** A reply with no JSON: the envelope fields only. */
        public Reply(UUID conversationId, String skill, String text, List<String> followUpQuestions, boolean finished) {
            this(conversationId, skill, text, followUpQuestions, finished, null, null);
        }

        /** A reply with no form. */
        public Reply(UUID conversationId, String skill, String text, List<String> followUpQuestions,
                     boolean finished, String skillJson) {
            this(conversationId, skill, text, followUpQuestions, finished, skillJson, null);
        }
    }

    /**
     * fromSkill/toSkill are the generated skill beans' names (e.g. "factFinderSkill"). toSkill is
     * null when the conversation has left AISL-skill mode entirely.
     */
    record SkillChanged(UUID conversationId, String moduleContext, String fromSkill, String toSkill) implements SkillMessage {}
}
