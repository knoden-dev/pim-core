package com.knoden.pim.ai.routing;

import java.util.regex.Pattern;

/**
 * Whether a question asks what someone wrote or told the user, or the user them: "what did Albert IM
 * me?", "what did I text Marta?", "any new texts?". Such a question is the user's own, whoever it names,
 * and never goes outside PIM: gemma4 sorted "what did albert im me?" as a world fact, and the answer was
 * Wikipedia's about Albert Einstein (live, 2026-12-30).
 * <p>
 * English only, and only what is said plainly. "Tell me", "text me" and the like count only after "did":
 * "tell me about Lisbon" is an order to PIM. "Im" alone is left out: people write it for "I'm".
 */
public final class AskedMessages {

    private static final String SEND = "(?:im|dm|pm|text|message|e-?mail|write|send|ping|whats-?app)";
    private static final String SENT = "(?:im'?e?d|dm'?e?d|pm'?e?d|texted|messaged|e-?mailed|pinged|whats-?app(?:'?e)?d)";

    private static final Pattern ASKS = Pattern.compile(
            // "what did Albert IM me?", "did Marta or Bo tell me when?"
            "\\b(?:did|didn't|has|hasn't)\\b[^.?!\\n]{1,60}?\\b(?:" + SEND + "|tell|told|ask|asked|answer|answered|say\\s+to)\\s+me\\b"
            + "|\\b(?:did|didn't)\\b[^.?!\\n]{1,60}?\\b(?:im|dm|text|message|e-?mail)\\s+us\\b"
            // "who texted me?", "what Albert IM'd me"
            + "|\\b" + SENT + "\\s+(?:me|us)\\b"
            // "Albert sent me an IM, what did he say?"
            + "|\\b(?:sent|wrote|left)\\s+(?:me|us)\\s+(?:an?|the|some|two|this|that)\\s+(?:\\w+\\s+)?(?:im|dm|texts?|messages?|e-?mails?)\\b"
            // "what did I text Marta?"
            + "|\\b(?:did|didn't|have|haven't)\\s+I\\s+(?:ever\\s+|last\\s+|just\\s+)?(?:" + SEND + "|tell|" + SENT + "|told|sent|written)\\b"
            + "|\\bI\\s+(?:just\\s+)?" + SENT + "\\b"
            // "any new texts?", "my last IM", "the text message from Marta"
            + "|\\b(?:any|new|unread|latest|last)\\s+(?:new\\s+|unread\\s+)?(?:ims?|dms?|texts?|text\\s+messages?|messages)(?=\\s*(?:$|[?.!,]|(?:from|for|today|yesterday|since)\\b))"
            + "|\\b(?:ims?|dms?|text\\s+messages?)\\s+(?:from|with)\\b",
            Pattern.CASE_INSENSITIVE);

    private AskedMessages() {}

    public static boolean asksWhatWasWritten(String question) {
        return question != null && ASKS.matcher(question.replace('\u2019', '\'')).find();
    }
}
