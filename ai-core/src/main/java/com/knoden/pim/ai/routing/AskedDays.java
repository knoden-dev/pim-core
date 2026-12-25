package com.knoden.pim.ai.routing;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The days a question asks about, worked out here from today's date: "next week", "tomorrow",
 * "on Tuesday, December 8", "in March". Saved records are recalled by meaning, and a date in a
 * question means little to the embedding model: asked "what's on my calendar next week?" with
 * "Appointment: Dentist appointment, 2026-12-08 10:00 to 11:00" saved, recall found nothing, nor for
 * "on Tuesday, December 8", while "when is my dentist appointment?" found it (live demo, 2026-12-05).
 * PIM picks the records dated in these days itself (see MemoryDocument#FIELD_FIRST_DAY).
 * <p>
 * English only, and only what is said plainly; anything else is no range, and recall by meaning
 * answers as before. Every date a question names counts: "today and tomorrow" is both days.
 */
public final class AskedDays {

    /** At most this many days: a longer stretch is no list of what is on, and would bring back everything. */
    static final int MAX_DAYS = 62;
    /** "Coming up", "upcoming", "ahead": the next two weeks. */
    static final int UPCOMING_DAYS = 14;

    private static final String MONTHS = "january|february|march|april|may|june|july|august|september|october|november|december"
            + "|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec";
    private static final String WEEKDAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday";

    private static final Pattern ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    /** "December 8", "Dec 8th", "December 8, 2026". "May" alone is left to MONTH (it is also a verb). */
    private static final Pattern MONTH_DAY = Pattern.compile(
            "\\b(" + MONTHS + ")\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b(?:,?\\s+(\\d{4}))?", Pattern.CASE_INSENSITIVE);
    /** "8 December", "8th of December 2026". */
    private static final Pattern DAY_MONTH = Pattern.compile(
            "\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(" + MONTHS + ")\\b\\.?(?:,?\\s+(\\d{4}))?", Pattern.CASE_INSENSITIVE);
    /** "in March", "during December 2026", "this June"; "may" only after one of these words. */
    private static final Pattern MONTH = Pattern.compile(
            "\\b(in|during|for|this|next|last|of)\\s+(" + MONTHS + ")\\b(?:\\s+(\\d{4}))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEKDAY = Pattern.compile(
            "\\b(?:(next|last|this|coming)\\s+)?(" + WEEKDAYS + ")s?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEK = Pattern.compile("\\b(this|next|last|coming|past)\\s+week\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEKEND = Pattern.compile("\\b(this|next|last|coming|the)\\s+weekend\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH_WORD = Pattern.compile("\\b(this|next|last|coming|past)\\s+month\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEXT_DAYS = Pattern.compile(
            "\\b(?:next|coming|following)\\s+(\\d{1,2}|two|three|four|five|six|seven|ten|few)\\s+days\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAST_DAYS = Pattern.compile(
            "\\b(?:last|past|previous)\\s+(\\d{1,2}|two|three|four|five|six|seven|ten|few)\\s+days\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAY_WORDS = Pattern.compile(
            "\\b(today|tonight|this morning|this afternoon|this evening|tomorrow|day after tomorrow|yesterday|day before yesterday)\\b",
            Pattern.CASE_INSENSITIVE);
    /** A question about what was, for a month and day without a year: "what did I do on March 3?". */
    private static final Pattern PAST = Pattern.compile(
            "\\b(did|was|were|had|went|happened|ago)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern UPCOMING = Pattern.compile(
            "\\b(coming up|upcoming|ahead of me|on my plate|what's next|what is next)\\b", Pattern.CASE_INSENSITIVE);

    /** "My week", "my weekend", "my day": this one's. Only where the word ends the thought or is asked about, so
     * "my week off" and "my day rate" name no days. "My next week" is WEEK's. */
    private static final Pattern MY_DAYS = Pattern.compile(
            "\\bmy\\s+(day|week|weekend|month)\\b(?=\\s*(?:$|[?.!,;]|(?:look|looks|looking|going|shaping|ahead|so\\s+far|and)\\b))",
            Pattern.CASE_INSENSITIVE);

    /** The days "what's on" may be asked about, in words. */
    private static final String DAY_PHRASE = "(?:today|tonight|(?:this|tomorrow)\\s+(?:morning|afternoon|evening)|tomorrow(?:\\s+night)?"
            + "|(?:the\\s+)?day\\s+after\\s+tomorrow|(?:on\\s+)?(?:(?:this|next|coming)\\s+)?(?:" + WEEKDAYS + ")"
            + "|(?:this|next|the\\s+coming|the)\\s+(?:week|weekend|month)"
            + "|(?:in\\s+|over\\s+)?the\\s+(?:next|coming)\\s+(?:\\d{1,2}|two|three|four|five|six|seven|ten|few)\\s+days"
            + "|(?:on\\s+)?(?:" + MONTHS + ")\\.?\\s+\\d{1,2}(?:st|nd|rd|th)?|(?:on\\s+)?\\d{4}-\\d{2}-\\d{2})";
    /** "What's on this week?", alone or with more about the user after it ("..., and what should I do first?"). */
    private static final Pattern WHATS_ON = Pattern.compile(
            "^\\W*(?:(?:so|hi|hey|hello|ok|okay|and|pim)\\W+)*what(?:\\s+is|'?s)\\s+(?:on|due|planned|scheduled)(?:\\s+for)?\\s+" + DAY_PHRASE
            + "(?:\\s+and\\s+" + DAY_PHRASE + ")?\\s*(?:[?.!]*\\s*$|(?:[?.!,;]|\\band\\b)(?=.*\\b(?:I|me|my)\\b).*$)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private AskedDays() {
    }

    /** The first and last day asked about, both included. */
    public record Range(LocalDate first, LocalDate last) {
        public Range {
            if (last.isBefore(first)) {
                throw new IllegalArgumentException("last before first");
            }
        }

        public long days() {
            return last.toEpochDay() - first.toEpochDay() + 1;
        }

        /** "Tuesday, 2026-12-08" or "2026-12-07 (Monday) to 2026-12-13 (Sunday)". */
        public String described() {
            return first.equals(last) ? day(first) : day(first) + " to " + day(last);
        }

        /** "2026-12-08 (Tuesday)". */
        public static String day(LocalDate date) {
            return date + " (" + date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + ")";
        }
    }

    /**
     * Whether the question asks what is on, due or planned in some days and names nothing else: "what's on
     * this week?", said to a personal assistant, is about the user's own calendar, though it never says
     * "my". Not "what's on TV tonight?" or "what's on this weekend in Lisbon?". gemma4 sorted every such
     * question as a world fact, and PIM answered from the web with "YouTube Comedy Week" (2026-12-18).
     */
    public static boolean asksWhatsOn(String question) {
        return question != null && WHATS_ON.matcher(question.replace('\u2019', '\'')).matches();
    }

    /** The days {@code question} asks about, from {@code today}; empty when it names none, or too many. */
    public static Optional<Range> in(String question, LocalDate today) {
        if (question == null || question.isBlank()) {
            return Optional.empty();
        }
        String text = question.replace('’', '\'');
        List<Range> found = new ArrayList<>();
        // Most exact first; a weekday beside a date ("Tuesday, December 8") is that date, not a second day.
        boolean dated = dates(text, today, found);
        if (!dated) {
            weekdays(text, today, found);
        }
        Matcher m = DAY_WORDS.matcher(text);
        while (m.find()) {
            String word = m.group(1).toLowerCase(Locale.ROOT);
            LocalDate day = switch (word) {
                case "tomorrow" -> today.plusDays(1);
                case "day after tomorrow" -> today.plusDays(2);
                case "yesterday" -> today.minusDays(1);
                case "day before yesterday" -> today.minusDays(2);
                default -> today;
            };
            found.add(new Range(day, day));
        }
        m = WEEK.matcher(text);
        while (m.find()) {
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "next", "coming" -> monday = monday.plusWeeks(1);
                case "last" -> monday = monday.minusWeeks(1);
                case "past" -> {
                    found.add(new Range(today.minusDays(6), today));
                    continue;
                }
                default -> { }
            }
            found.add(new Range(monday, monday.plusDays(6)));
        }
        m = WEEKEND.matcher(text);
        while (m.find()) {
            LocalDate saturday = today.getDayOfWeek() == DayOfWeek.SUNDAY ? today.minusDays(1)
                    : today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
            switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "next" -> saturday = saturday.plusWeeks(1);
                case "last" -> saturday = saturday.minusWeeks(1);
                default -> { }
            }
            found.add(new Range(saturday, saturday.plusDays(1)));
        }
        m = MONTH_WORD.matcher(text);
        while (m.find()) {
            LocalDate first = today.withDayOfMonth(1);
            switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "next", "coming" -> first = first.plusMonths(1);
                case "last" -> first = first.minusMonths(1);
                case "past" -> {
                    found.add(new Range(today.minusDays(29), today));
                    continue;
                }
                default -> { }
            }
            found.add(new Range(first, first.with(TemporalAdjusters.lastDayOfMonth())));
        }
        m = NEXT_DAYS.matcher(text);
        while (m.find()) {
            found.add(new Range(today, today.plusDays(count(m.group(1)) - 1L)));
        }
        m = PAST_DAYS.matcher(text);
        while (m.find()) {
            found.add(new Range(today.minusDays(count(m.group(1)) - 1L), today));
        }
        if (found.isEmpty() && (m = MY_DAYS.matcher(text)).find()) {
            found.add(thisOne(m.group(1).toLowerCase(Locale.ROOT), today));
        }
        if (found.isEmpty() && UPCOMING.matcher(text).find()) {
            found.add(new Range(today, today.plusDays(UPCOMING_DAYS - 1L)));
        }
        if (found.isEmpty()) {
            return Optional.empty();
        }
        LocalDate first = found.stream().map(Range::first).min(LocalDate::compareTo).orElseThrow();
        LocalDate last = found.stream().map(Range::last).max(LocalDate::compareTo).orElseThrow();
        Range range = new Range(first, last);
        return range.days() > MAX_DAYS ? Optional.empty() : Optional.of(range);
    }

    /** This day, week, weekend or month. */
    private static Range thisOne(String word, LocalDate today) {
        return switch (word) {
            case "day" -> new Range(today, today);
            case "month" -> new Range(today.withDayOfMonth(1), today.with(TemporalAdjusters.lastDayOfMonth()));
            default -> {
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                yield new Range(word.equals("weekend") ? monday.plusDays(5) : monday, monday.plusDays(6));
            }
        };
    }

    /** ISO dates, month-and-day dates and whole months; true when any was a single date. */
    private static boolean dates(String text, LocalDate today, List<Range> found) {
        boolean dated = false;
        Matcher m = ISO.matcher(text);
        while (m.find()) {
            LocalDate date = date(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            if (date != null) {
                found.add(new Range(date, date));
                dated = true;
            }
        }
        for (Pattern pattern : List.of(MONTH_DAY, DAY_MONTH)) {
            boolean monthFirst = pattern == MONTH_DAY;
            m = pattern.matcher(text);
            while (m.find()) {
                Month month = month(m.group(monthFirst ? 1 : 2));
                int day = Integer.parseInt(m.group(monthFirst ? 2 : 1));
                if (month == null || (month == Month.MAY && monthFirst && !text.substring(m.start(), m.start() + 3).equals("May"))) {
                    continue;
                }
                LocalDate date = m.group(3) != null ? date(Integer.parseInt(m.group(3)), month.getValue(), day)
                        : nearest(today, month, day, PAST.matcher(text).find());
                if (date != null) {
                    found.add(new Range(date, date));
                    dated = true;
                }
            }
        }
        if (!dated) {
            m = MONTH.matcher(text);
            while (m.find()) {
                Month month = month(m.group(2));
                if (month == null) {
                    continue;
                }
                LocalDate first = m.group(3) != null ? LocalDate.of(Integer.parseInt(m.group(3)), month, 1)
                        : nearest(today, month, m.group(1).toLowerCase(Locale.ROOT), PAST.matcher(text).find());
                found.add(new Range(first, first.with(TemporalAdjusters.lastDayOfMonth())));
            }
        }
        return dated;
    }

    /** "Tuesday" is the coming one, today included; "last Tuesday" the one before today; "next Tuesday" the coming one. */
    private static void weekdays(String text, LocalDate today, List<Range> found) {
        Matcher m = WEEKDAY.matcher(text);
        while (m.find()) {
            DayOfWeek weekday = DayOfWeek.valueOf(m.group(2).toUpperCase(Locale.ROOT));
            String which = m.group(1) == null ? "" : m.group(1).toLowerCase(Locale.ROOT);
            LocalDate day = which.equals("last") ? today.with(TemporalAdjusters.previous(weekday))
                    : which.equals("next") ? today.with(TemporalAdjusters.next(weekday))
                    : today.with(TemporalAdjusters.nextOrSame(weekday));
            found.add(new Range(day, day));
        }
    }

    /**
     * The first of a month named without a year. "Last March" is the latest one over and "next March" the
     * coming one; asked about what was, the latest one begun. Otherwise this year's, or next year's when
     * that is closer: "a trip in January", said in December, was taken for the January eleven months gone.
     */
    private static LocalDate nearest(LocalDate today, Month month, String before, boolean past) {
        LocalDate thisMonth = today.withDayOfMonth(1);
        LocalDate first = LocalDate.of(today.getYear(), month, 1);
        if (before.equals("last")) {
            return first.isBefore(thisMonth) ? first : first.minusYears(1);
        }
        if (before.equals("next")) {
            return first.isAfter(thisMonth) ? first : first.plusYears(1);
        }
        if (past) {
            return first.isAfter(thisMonth) ? first.minusYears(1) : first;
        }
        return today.getMonthValue() - month.getValue() > 6 ? first.plusYears(1) : first;
    }

    /**
     * The month and day without a year: asked about what was, the last one up to today; otherwise
     * this year's, or next year's once this year's is over two months gone ("January 5" in December).
     */
    private static LocalDate nearest(LocalDate today, Month month, int day, boolean past) {
        LocalDate date = date(today.getYear(), month.getValue(), day);
        if (past) {
            return date != null && date.isAfter(today) ? date(today.getYear() - 1, month.getValue(), day) : date;
        }
        if (date != null && date.isBefore(today.minusMonths(2))) {
            LocalDate next = date(today.getYear() + 1, month.getValue(), day);
            return next == null ? date : next;
        }
        return date;
    }

    private static LocalDate date(int year, int month, int day) {
        try {
            return LocalDate.of(year, month, day);
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }

    private static Month month(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (Month month : Month.values()) {
            if (month.name().toLowerCase(Locale.ROOT).startsWith(n.length() >= 3 ? n.substring(0, 3) : n)) {
                return month;
            }
        }
        return null;
    }

    private static int count(String word) {
        return switch (word.toLowerCase(Locale.ROOT)) {
            case "two" -> 2;
            case "three", "few" -> 3;
            case "four" -> 4;
            case "five" -> 5;
            case "six" -> 6;
            case "seven" -> 7;
            case "ten" -> 10;
            default -> Math.max(1, Math.min(MAX_DAYS, Integer.parseInt(word)));
        };
    }
}
