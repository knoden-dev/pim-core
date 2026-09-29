package com.knoden.pim.events.messages;

import com.knoden.pim.events.data.ConversationTurn;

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
        permits SkillMessage.Invoke, SkillMessage.Reply, SkillMessage.SkillChanged {

    /**
     * Run {@code skill} (the generated skill bean's name, e.g. "diaristSkill") on the conversation
     * so far. {@code params} fill the skill's declared {@code param(...)}s by name; an absent one
     * takes the skill's own default. Answered by exactly one {@link Reply} with the same
     * {@code conversationId}, also when the skill fails.
     */
    record Invoke(UUID conversationId, String skill, List<ConversationTurn> conversationHistory,
                  Map<String, String> params) implements SkillMessage {}

    /**
     * The skill's answer in the shared skill envelope: {@code text} for the user, up to a few
     * {@code followUpQuestions}, and whether the skill considers its task {@code finished}. On a
     * failure, {@code text} is a short message the app can show as is.
     */
    record Reply(UUID conversationId, String skill, String text, List<String> followUpQuestions,
                 boolean finished) implements SkillMessage {}

    /**
     * fromSkill/toSkill are the generated skill beans' names (e.g. "factFinderSkill"). toSkill is
     * null when the conversation has left AISL-skill mode entirely.
     */
    record SkillChanged(UUID conversationId, String moduleContext, String fromSkill, String toSkill) implements SkillMessage {}
}
