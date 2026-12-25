package com.knoden.pim.ai.routing;

import com.knoden.pim.ai.vector.PeopleWords;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words of a question that may name someone the user's records are about, made as
 * {@link PeopleWords} makes a record's ("Marta's" is {@code marta}), so PIM can pick every record
 * about them (see MemoryDocument#FIELD_PEOPLE). Recall by meaning misses such a question: asked
 * "what do I email Marta about?", the four records closest in meaning were older emails, not the one
 * sent that day, since a name is a few words of a long text (live, 2026-12-10).
 * <p>
 * Every word but the everyday ones below counts: a word no record's people have finds nothing, so a
 * question naming no one costs one search. English only, like {@link AskedDays}.
 */
public final class AskedPeople {

    /** At most this many words are looked for: past that, a question isn't about a few people. */
    static final int MAX_WORDS = 12;

    private static final Pattern ADDRESS = Pattern.compile("[\\p{L}\\p{N}._%+'-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}");
    private static final Pattern WORD = Pattern.compile("[\\p{L}]{2,}(?:'s|’s)?");

    /** Words too common to be taken for a name, though some people are called them (Will, May, Mark). */
    private static final Set<String> EVERYDAY = Set.copyOf(java.util.Arrays.asList((
            "a an the and or but nor so yet if then than that this these those there here what which who whom whose "
            + "when where why how whether is am are was were be been being do does did done doing have has had having "
            + "will would shall should can could may might must ought get gets got getting go goes went gone going "
            + "i me my mine myself you your yours yourself he him his himself she her hers herself it its itself we us "
            + "our ours ourselves they them their theirs themselves to of in on at by for with about against between "
            + "into through during before after above below from up down out off over under again further once all "
            + "any both each few more most other some such no not only own same too very just also still ever never "
            + "always often sometimes usually last next first new old good bad great little much many lot lots "
            + "tell told say said ask asked asking know knew think thought want wanted need needed like liked make "
            + "made let see saw seen look looked find found give gave take took send sent sending write wrote written "
            + "email emails emailed mail mails mailed message messages messaged text texted call called calling talk "
            + "talked meet met meeting meetings reply replied answer answered note notes saved save remember "
            + "today tomorrow yesterday tonight week weeks month months year years day days time times morning "
            + "afternoon evening night monday tuesday wednesday thursday friday saturday sunday january february "
            + "march april june july august september october november december recent recently lately ago since "
            + "until while now soon later please thanks thank hi hello hey ok okay yes yeah anything something "
            + "nothing everything anyone someone everyone thing things stuff way back well even really "
            + "going doing plan plans planned work working job project projects contact contacts people person "
            + "family friend friends calendar task tasks diary worklog appointment appointments one two three"
            ).split(" ")));

    /** "Who works at Lakeside?", "does anyone work for Northwind?", and nothing more. */
    private static final Pattern WHO_WORKS_THERE = Pattern.compile(
            "^\\W*(?:(?:so|and|hi|hey|hello|ok|okay|pim)\\W+)*(?:who(?:\\s+(?:else|all))?\\s+(?:works|is\\s+working|worked)"
            + "|(?:does|do)\\s+(?:anyone|anybody|someone|somebody)(?:\\s+else)?\\s+work)\\s+(?:at|for|with|in)\\s+(?:\\S+\\s*){1,5}$",
            Pattern.CASE_INSENSITIVE);

    private AskedPeople() {}

    /**
     * Whether the question asks who works somewhere and nothing else. Said to a personal assistant it is
     * about the people the user knows there: no lookup out in the world lists a company's staff. gemma4
     * sorted "who works at Lakeside?" as a world fact, and with Lakeside Dental in the user's contacts the
     * answer was "is it a company, a town, or something else?" (2026-12-24).
     */
    public static boolean asksWhoWorksThere(String question) {
        return question != null && WHO_WORKS_THERE.matcher(question.strip()).matches();
    }

    /** The question's words that may name someone, in order, each once; empty when none could. */
    public static List<String> in(String question) {
        if (question == null || question.isBlank()) {
            return List.of();
        }
        String plain = PeopleWords.plain(question);
        Set<String> words = new LinkedHashSet<>();
        Matcher address = ADDRESS.matcher(plain);
        while (address.find()) {
            words.add(address.group());
        }
        Matcher word = WORD.matcher(ADDRESS.matcher(plain).replaceAll(" "));
        while (word.find()) {
            String found = word.group().replaceAll("('s|’s)$", "");
            if (found.length() >= 2 && !EVERYDAY.contains(found)) {
                words.add(found);
            }
        }
        return words.stream().limit(MAX_WORDS).toList();
    }
}
