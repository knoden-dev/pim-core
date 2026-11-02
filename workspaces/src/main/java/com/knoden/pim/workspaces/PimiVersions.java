package com.knoden.pim.workspaces;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares pimi and pim-core versions: dot-separated numbers ({@code 1.4.0}), optionally with a
 * qualifier ({@code 1.4.0-rc1}) that sorts before the plain release. A missing number counts as 0,
 * so {@code 1.4} equals {@code 1.4.0}.
 * <p>
 * A pimi says which pim-core versions it runs on with {@code core-min} and {@code core-max}, each
 * plain numbers ({@code 0.51} or {@code 0.51.2}), either may be absent. A bound covers everything
 * that starts with it: {@code core-max=0.51} admits every 0.51.x, {@code core-min=0.51} every
 * version from 0.51.0 on. Qualifiers don't matter to a bound.
 */
public final class PimiVersions {

    private static final Pattern VERSION = Pattern.compile("^(\\d{1,9}(?:\\.\\d{1,9}){0,3})(?:-([0-9A-Za-z.-]{1,64}))?$");
    private static final Pattern BOUND = Pattern.compile("^\\d{1,9}(?:\\.\\d{1,9}){0,2}$");

    private PimiVersions() {
    }

    /** True for a version this class can compare. */
    public static boolean isVersion(String version) {
        return version != null && VERSION.matcher(version.strip()).matches();
    }

    /** True for a blank (open) bound or a valid {@code core-min}/{@code core-max} value. */
    public static boolean isBound(String bound) {
        return bound == null || bound.isBlank() || BOUND.matcher(bound.strip()).matches();
    }

    /**
     * Negative, zero or positive as {@code a} is older than, the same as or newer than {@code b}.
     *
     * @throws IllegalArgumentException if either isn't a version ({@link #isVersion})
     */
    public static int compare(String a, String b) {
        Matcher left = parse(a);
        Matcher right = parse(b);
        int numbers = compareNumbers(numbers(left.group(1)), numbers(right.group(1)));
        if (numbers != 0) {
            return numbers;
        }
        String leftQualifier = left.group(2);
        String rightQualifier = right.group(2);
        if (leftQualifier == null || rightQualifier == null) {
            return leftQualifier == null ? (rightQualifier == null ? 0 : 1) : -1;
        }
        return leftQualifier.compareTo(rightQualifier);
    }

    /** True if {@code candidate} is a newer version than {@code current}; false if either isn't a version. */
    public static boolean isNewer(String candidate, String current) {
        return isVersion(candidate) && isVersion(current) && compare(candidate, current) > 0;
    }

    /** True if {@code version}'s numbers aren't below {@code min} (blank: no lower bound). */
    public static boolean meetsMin(String version, String min) {
        return min == null || min.isBlank() || compareToBound(version, min) >= 0;
    }

    /** True if {@code version}'s numbers aren't beyond {@code max} (blank: no upper bound). */
    public static boolean meetsMax(String version, String max) {
        return max == null || max.isBlank() || compareToBound(version, max) <= 0;
    }

    /** {@code version} compared with a bound on the bound's own numbers only. */
    private static int compareToBound(String version, String bound) {
        if (!BOUND.matcher(bound.strip()).matches()) {
            throw new IllegalArgumentException("Not a version bound: " + bound);
        }
        int[] limit = numbers(bound.strip());
        int[] own = numbers(parse(version).group(1));
        return compareNumbers(Arrays.copyOf(own, limit.length), limit);
    }

    private static Matcher parse(String version) {
        Matcher matcher = version == null ? null : VERSION.matcher(version.strip());
        if (matcher == null || !matcher.matches()) {
            throw new IllegalArgumentException("Not a version: " + version);
        }
        return matcher;
    }

    private static int[] numbers(String dotted) {
        return Arrays.stream(dotted.split("\\.")).mapToInt(Integer::parseInt).toArray();
    }

    private static int compareNumbers(int[] a, int[] b) {
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int difference = Integer.compare(i < a.length ? a[i] : 0, i < b.length ? b[i] : 0);
            if (difference != 0) {
                return difference;
            }
        }
        return 0;
    }
}
