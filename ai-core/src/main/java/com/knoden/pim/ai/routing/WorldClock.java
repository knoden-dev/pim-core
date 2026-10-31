package com.knoden.pim.ai.routing;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The time here and in the cities a question names, worked out on this computer for a question
 * sorted as {@link QuestionKind#MATH}: a local model given only the time here gets other places
 * wrong (gemma4:latest, 2026-10-29: Tokyo 6:18 PM instead of 22:18, Los Angeles 2:18 AM instead of
 * 6:18 AM), but relays a worked-out time correctly, and adds the difference right to a time the
 * user names when the difference comes first ("3pm here" in London: 7:30 PM when the note led with
 * the time there now, 7:00 PM with the difference first). A city is known when it has its own entry in
 * the time zone database Java ships (Tokyo, London, Los Angeles, Sydney, ...), so nothing is looked
 * up outside PIM.
 */
public final class WorldClock {

    private static final Set<String> REGIONS = Set.of(
            "Africa", "America", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific");
    /** Zone names that are also everyday words, which a question uses without meaning that zone. */
    private static final Set<String> WORDS = Set.of(
            "north", "south", "east", "west", "easter", "wake", "midway", "current", "jersey", "canary", "knox",
            "general", "eastern", "central", "mountain", "pacific", "atlantic", "yukon");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm EEEE", Locale.ENGLISH);

    /**
     * Places without their own entry, each with the zone it keeps: a state on two takes the one most
     * of its people are on. Bare "Washington" is left out (the state or the capital?); "Georgia" is the
     * US state, for a US desktop's users.
     */
    static final Map<String, String> ALSO = Map.ofEntries(
            // US states (Delaware: "if it's 3pm here in Delaware", from the sorting questions).
            Map.entry("Alabama", "America/Chicago"), Map.entry("Alaska", "America/Anchorage"),
            Map.entry("Arizona", "America/Phoenix"), Map.entry("Arkansas", "America/Chicago"),
            Map.entry("California", "America/Los_Angeles"), Map.entry("Colorado", "America/Denver"),
            Map.entry("Connecticut", "America/New_York"), Map.entry("Delaware", "America/New_York"),
            Map.entry("Florida", "America/New_York"), Map.entry("Georgia", "America/New_York"),
            Map.entry("Hawaii", "Pacific/Honolulu"), Map.entry("Idaho", "America/Boise"),
            Map.entry("Illinois", "America/Chicago"), Map.entry("Indiana", "America/Indiana/Indianapolis"),
            Map.entry("Iowa", "America/Chicago"), Map.entry("Kansas", "America/Chicago"),
            Map.entry("Kentucky", "America/New_York"), Map.entry("Louisiana", "America/Chicago"),
            Map.entry("Maine", "America/New_York"), Map.entry("Maryland", "America/New_York"),
            Map.entry("Massachusetts", "America/New_York"), Map.entry("Michigan", "America/Detroit"),
            Map.entry("Minnesota", "America/Chicago"), Map.entry("Mississippi", "America/Chicago"),
            Map.entry("Missouri", "America/Chicago"), Map.entry("Montana", "America/Denver"),
            Map.entry("Nebraska", "America/Chicago"), Map.entry("Nevada", "America/Los_Angeles"),
            Map.entry("New Hampshire", "America/New_York"), Map.entry("New Jersey", "America/New_York"),
            Map.entry("New Mexico", "America/Denver"), Map.entry("New York State", "America/New_York"),
            Map.entry("North Carolina", "America/New_York"), Map.entry("North Dakota", "America/Chicago"),
            Map.entry("Ohio", "America/New_York"), Map.entry("Oklahoma", "America/Chicago"),
            Map.entry("Oregon", "America/Los_Angeles"), Map.entry("Pennsylvania", "America/New_York"),
            Map.entry("Rhode Island", "America/New_York"), Map.entry("South Carolina", "America/New_York"),
            Map.entry("South Dakota", "America/Chicago"), Map.entry("Tennessee", "America/Chicago"),
            Map.entry("Texas", "America/Chicago"), Map.entry("Utah", "America/Denver"),
            Map.entry("Vermont", "America/New_York"), Map.entry("Virginia", "America/New_York"),
            Map.entry("Washington State", "America/Los_Angeles"), Map.entry("West Virginia", "America/New_York"),
            Map.entry("Wisconsin", "America/Chicago"), Map.entry("Wyoming", "America/Denver"),
            // US cities sharing another's entry.
            Map.entry("Washington, D.C.", "America/New_York"), Map.entry("Washington DC", "America/New_York"),
            Map.entry("Boston", "America/New_York"), Map.entry("Philadelphia", "America/New_York"),
            Map.entry("Baltimore", "America/New_York"), Map.entry("Pittsburgh", "America/New_York"),
            Map.entry("Atlanta", "America/New_York"), Map.entry("Miami", "America/New_York"),
            Map.entry("Orlando", "America/New_York"), Map.entry("Charlotte", "America/New_York"),
            Map.entry("Nashville", "America/Chicago"), Map.entry("Dallas", "America/Chicago"),
            Map.entry("Houston", "America/Chicago"), Map.entry("Austin", "America/Chicago"),
            Map.entry("San Antonio", "America/Chicago"), Map.entry("Minneapolis", "America/Chicago"),
            Map.entry("St. Louis", "America/Chicago"), Map.entry("Kansas City", "America/Chicago"),
            Map.entry("New Orleans", "America/Chicago"), Map.entry("Salt Lake City", "America/Denver"),
            Map.entry("Las Vegas", "America/Los_Angeles"), Map.entry("Seattle", "America/Los_Angeles"),
            Map.entry("San Francisco", "America/Los_Angeles"), Map.entry("San Diego", "America/Los_Angeles"),
            Map.entry("San Jose", "America/Los_Angeles"),
            // Cities elsewhere sharing another's entry.
            Map.entry("Beijing", "Asia/Shanghai"), Map.entry("Mumbai", "Asia/Kolkata"),
            Map.entry("Delhi", "Asia/Kolkata"), Map.entry("New Delhi", "Asia/Kolkata"),
            Map.entry("Bangalore", "Asia/Kolkata"), Map.entry("Osaka", "Asia/Tokyo"),
            Map.entry("Kyoto", "Asia/Tokyo"), Map.entry("Barcelona", "Europe/Madrid"),
            Map.entry("Milan", "Europe/Rome"), Map.entry("Venice", "Europe/Rome"),
            Map.entry("Florence", "Europe/Rome"), Map.entry("Munich", "Europe/Berlin"),
            Map.entry("Frankfurt", "Europe/Berlin"), Map.entry("Hamburg", "Europe/Berlin"),
            Map.entry("Geneva", "Europe/Zurich"), Map.entry("Edinburgh", "Europe/London"),
            Map.entry("Manchester", "Europe/London"), Map.entry("Cape Town", "Africa/Johannesburg"),
            Map.entry("Rio de Janeiro", "America/Sao_Paulo"), Map.entry("St. Petersburg", "Europe/Moscow"),
            Map.entry("Tel Aviv", "Asia/Jerusalem"), Map.entry("Abu Dhabi", "Asia/Dubai"),
            // Countries on one time zone.
            Map.entry("Japan", "Asia/Tokyo"), Map.entry("China", "Asia/Shanghai"),
            Map.entry("India", "Asia/Kolkata"), Map.entry("South Korea", "Asia/Seoul"),
            Map.entry("England", "Europe/London"), Map.entry("Scotland", "Europe/London"),
            Map.entry("United Kingdom", "Europe/London"), Map.entry("the UK", "Europe/London"),
            Map.entry("Ireland", "Europe/Dublin"), Map.entry("France", "Europe/Paris"),
            Map.entry("Germany", "Europe/Berlin"), Map.entry("Italy", "Europe/Rome"),
            Map.entry("Spain", "Europe/Madrid"), Map.entry("Netherlands", "Europe/Amsterdam"),
            Map.entry("Switzerland", "Europe/Zurich"), Map.entry("Greece", "Europe/Athens"),
            Map.entry("Israel", "Asia/Jerusalem"), Map.entry("Egypt", "Africa/Cairo"),
            Map.entry("South Africa", "Africa/Johannesburg"), Map.entry("Philippines", "Asia/Manila"),
            Map.entry("Thailand", "Asia/Bangkok"), Map.entry("Vietnam", "Asia/Ho_Chi_Minh"),
            Map.entry("New Zealand", "Pacific/Auckland"), Map.entry("Peru", "America/Lima"),
            Map.entry("Colombia", "America/Bogota"), Map.entry("Argentina", "America/Argentina/Buenos_Aires"));

    /** A place a question can name, and the zone it keeps. */
    private record Place(String name, ZoneId zone) {}

    /** Each place by its name, lower case, longest names first so "New York" wins over "York". */
    private static final Map<String, Place> PLACES = places();
    // Not \b: "Washington, D.C." ends on a dot, after which \b finds no word boundary.
    private static final Pattern PLACE = Pattern.compile("(?<![\\w])(" + String.join("|",
            PLACES.keySet().stream().map(Pattern::quote).toList()) + ")(?![\\w])", Pattern.CASE_INSENSITIVE);

    private WorldClock() {
    }

    private static final Pattern TIME_QUESTION = Pattern.compile(
            "\\b(what time|time is it|the time (?:in|there|where)|time zone|time difference)\\b", Pattern.CASE_INSENSITIVE);

    /** Whether a question asks the time somewhere, whatever it was sorted as. */
    public static boolean asksTheTime(String question) {
        return question != null && TIME_QUESTION.matcher(question).find();
    }

    // The whole question, so "what year did the war end?" and "what day is the election?" stay world
    // questions.
    private static final Pattern DATE_QUESTION = Pattern.compile(
            "(?:what(?:'s| is)?|tell me) (?:the |today's )?(?:current )?(?:year|month|date|day(?: of the week)?)"
                    + "(?: is it| it is| is today| today)?(?: now| today)?"
                    + "|what(?:'s| is) today(?:'s date)?|today's date|is it [a-z]+day today",
            Pattern.CASE_INSENSITIVE);

    /**
     * Whether a question asks only today's date, year, month or weekday, which the clock answers,
     * whatever it was sorted as: gemma4 sorted "what year is it?" as a world question, and it was
     * looked up on Wikipedia ("Year") and the web (2026-10-30).
     */
    public static boolean asksTheDate(String question) {
        if (question == null) {
            return false;
        }
        String plain = question.strip().replaceAll("[?.!]+$", "").replaceFirst("(?i)^(?:hey|hi|so|ok|okay|pim)\\W+", "")
                .replace('’', '\'').strip();
        return DATE_QUESTION.matcher(plain).matches();
    }

    /** What the model is told: the time here, then how far each named city is from here and its time now. */
    public static String note(String question, ZonedDateTime now) {
        StringBuilder note = new StringBuilder("The time here is ").append(now.format(TIME))
                .append(" (time zone ").append(now.getZone().getId()).append(").");
        Map<String, Place> named = new LinkedHashMap<>();
        Matcher found = PLACE.matcher(question == null ? "" : question);
        while (found.find()) {
            Place place = PLACES.get(found.group(1).toLowerCase(Locale.ROOT));
            named.putIfAbsent(place.name(), place);
        }
        for (Place place : named.values()) {
            ZonedDateTime there = now.withZoneSameInstant(place.zone());
            note.append(' ').append(place.name()).append(" is ").append(difference(now, there))
                    .append(": it is ").append(there.format(TIME)).append(" there now.");
        }
        return note.append(" Use these times and differences; don't work them out yourself.\n\n").toString();
    }

    private static String difference(ZonedDateTime here, ZonedDateTime there) {
        Duration ahead = Duration.ofSeconds(there.getOffset().getTotalSeconds() - here.getOffset().getTotalSeconds());
        if (ahead.isZero()) {
            return "on the same time as here";
        }
        Duration size = ahead.abs();
        String hours = size.toHours() + (size.toMinutesPart() == 0 ? "" : ":" + String.format("%02d", size.toMinutesPart()));
        String unit = size.toHours() == 1 && size.toMinutesPart() == 0 ? " hour " : " hours ";
        return hours + unit + (ahead.isNegative() ? "behind" : "ahead of") + " here";
    }

    private static String city(ZoneId zone) {
        String id = zone.getId();
        return id.substring(id.lastIndexOf('/') + 1).replace('_', ' ');
    }

    private static Map<String, Place> places() {
        Map<String, Place> places = new TreeMap<>(Comparator.comparingInt(String::length).reversed()
                .thenComparing(Comparator.naturalOrder()));
        ALSO.forEach((name, zone) -> places.put(name.toLowerCase(Locale.ROOT), new Place(name, ZoneId.of(zone))));
        for (String id : ZoneId.getAvailableZoneIds()) {
            int slash = id.indexOf('/');
            if (slash < 0 || !REGIONS.contains(id.substring(0, slash))) {
                continue;
            }
            ZoneId zone = ZoneId.of(id);
            String name = city(zone);
            if (!WORDS.contains(name.toLowerCase(Locale.ROOT))) {
                places.putIfAbsent(name.toLowerCase(Locale.ROOT), new Place(name, zone));
            }
        }
        return places;
    }
}
