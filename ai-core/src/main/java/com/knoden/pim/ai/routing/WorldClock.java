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

    /** Each city's zone by its name, longest names first so "New York" wins over "York". */
    private static final Map<String, ZoneId> CITIES = cities();
    private static final Pattern CITY = Pattern.compile("\\b(" + String.join("|",
            CITIES.keySet().stream().map(Pattern::quote).toList()) + ")\\b", Pattern.CASE_INSENSITIVE);

    private WorldClock() {
    }

    /** What the model is told: the time here, then how far each named city is from here and its time now. */
    public static String note(String question, ZonedDateTime now) {
        StringBuilder note = new StringBuilder("The time here is ").append(now.format(TIME))
                .append(" (time zone ").append(now.getZone().getId()).append(").");
        Map<String, ZoneId> named = new LinkedHashMap<>();
        Matcher found = CITY.matcher(question == null ? "" : question);
        while (found.find()) {
            ZoneId zone = CITIES.get(found.group(1).toLowerCase(Locale.ROOT));
            named.putIfAbsent(zone.getId(), zone);
        }
        for (ZoneId zone : named.values()) {
            ZonedDateTime there = now.withZoneSameInstant(zone);
            note.append(' ').append(city(zone)).append(" is ").append(difference(now, there))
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

    private static Map<String, ZoneId> cities() {
        Map<String, ZoneId> cities = new TreeMap<>(Comparator.comparingInt(String::length).reversed()
                .thenComparing(Comparator.naturalOrder()));
        for (String id : ZoneId.getAvailableZoneIds()) {
            int slash = id.indexOf('/');
            if (slash < 0 || !REGIONS.contains(id.substring(0, slash))) {
                continue;
            }
            ZoneId zone = ZoneId.of(id);
            String name = city(zone).toLowerCase(Locale.ROOT);
            if (!WORDS.contains(name)) {
                cities.putIfAbsent(name, zone);
            }
        }
        return cities;
    }
}
