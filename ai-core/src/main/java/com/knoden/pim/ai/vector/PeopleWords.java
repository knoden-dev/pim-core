package com.knoden.pim.ai.vector;

import java.text.Normalizer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words a person is found by: each word of their name and each email address, lowercased and
 * without accents ("Marta Lindström &lt;marta@example.org&gt;" is {@code marta}, {@code lindstrom} and
 * {@code marta@example.org}), plus the name-like parts of an address with no name beside it
 * ({@code dana.ruiz@acme.example} also {@code dana}, {@code ruiz}). Kept on a record as
 * {@link MemoryDocument#FIELD_PEOPLE}; a question's words are made the same way (see
 * {@code AskedPeople}), so "Marta", "marta" and "Marta's" all find her.
 */
public final class PeopleWords {

    /** At most this many words per record: a mailing list's hundred recipients aren't its people. */
    static final int MAX_WORDS = 60;

    private static final Pattern ADDRESS = Pattern.compile("[\\p{L}\\p{N}._%+'-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}");
    private static final Pattern WORD = Pattern.compile("[\\p{L}]{2,}");
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    private PeopleWords() {}

    /** The words for these people, in order, each once. */
    public static List<String> of(Collection<String> people) {
        Set<String> words = new LinkedHashSet<>();
        for (String person : people) {
            if (person == null) {
                continue;
            }
            String plain = plain(person);
            Matcher address = ADDRESS.matcher(plain);
            boolean named = false;
            StringBuilder name = new StringBuilder();
            int last = 0;
            while (address.find()) {
                words.add(address.group());
                name.append(plain, last, address.start()).append(' ');
                last = address.end();
            }
            name.append(plain.substring(last));
            Matcher word = WORD.matcher(name);
            while (word.find()) {
                words.add(word.group());
                named = true;
            }
            if (!named) {
                // An address alone: its local part may still be the person's name.
                address.reset();
                while (address.find()) {
                    Matcher part = WORD.matcher(address.group().substring(0, address.group().indexOf('@')));
                    while (part.find()) {
                        if (part.group().length() >= 3) {
                            words.add(part.group());
                        }
                    }
                }
            }
        }
        return words.stream().limit(MAX_WORDS).toList();
    }

    /** Lowercased, without accents. */
    public static String plain(String text) {
        return ACCENTS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
