package com.knoden.pim.security;

import java.util.Locale;
import java.util.Optional;

/**
 * Where secrets named after a row wait while a person's data is moved in. Social's and IM's tokens
 * are kept as {@code pim.<kind>.<profile>.<accountId>}, and import gives accounts new ids, so the
 * edition stores each moved token as {@link #stagedAlias} (the account's old id) before the import,
 * and the app's own import step renames it to the account's new id once its rows are in. Whatever is
 * still staged afterwards (an account that didn't come in, an import that failed) the edition
 * deletes. Real aliases never start with {@value #PREFIX}.
 */
public final class MovingSecrets {

    public static final String PREFIX = "pim.moving.";

    private MovingSecrets() {
    }

    /** The staged name of {@code profileId}'s token for the account that had {@code oldAccountId}. */
    public static String stagedAlias(String kind, String profileId, long oldAccountId) {
        return prefix(kind, profileId) + oldAccountId;
    }

    /** What every staged token of {@code kind} for {@code profileId} starts with (lower case: key
     * stores compare names without case, and may list them in lower case). */
    public static String prefix(String kind, String profileId) {
        return (PREFIX + kind + "." + profileId + ".").toLowerCase(Locale.ROOT);
    }

    /** Whether {@code alias} is a staged token of any kind for {@code profileId}. */
    public static boolean stagedFor(String alias, String profileId) {
        String lower = alias.toLowerCase(Locale.ROOT);
        if (!lower.startsWith(PREFIX)) {
            return false;
        }
        int dot = lower.indexOf('.', PREFIX.length());
        return dot > 0 && lower.startsWith(("." + profileId + ".").toLowerCase(Locale.ROOT), dot);
    }

    /** The old account id {@code alias} was staged for, if it is a staged token of {@code kind} for {@code profileId}. */
    public static Optional<Long> oldAccountId(String alias, String kind, String profileId) {
        String prefix = prefix(kind, profileId);
        String lower = alias.toLowerCase(Locale.ROOT);
        if (!lower.startsWith(prefix)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(lower.substring(prefix.length())));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
