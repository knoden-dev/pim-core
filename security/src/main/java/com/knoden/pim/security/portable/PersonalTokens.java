package com.knoden.pim.security.portable;

import com.knoden.pim.security.MovingSecrets;
import com.knoden.pim.security.key.KeyService;

import java.security.KeyStoreException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The tokens apps keep per account in the key store ({@code pim.<kind>.<profile>.<accountId>}:
 * Social's and IM's), for a person's export and import in every edition. Coming in, a token is
 * staged under its account's old id ({@link MovingSecrets}) before the rows go in; the app's own
 * import step keeps it under the account's new id, and whatever is still staged afterwards is
 * dropped ({@link #dropStaged}).
 */
public final class PersonalTokens {

    /** The apps that keep tokens per account. */
    public static final List<String> KINDS = List.of("im", "social");

    private PersonalTokens() {
    }

    /** Every token of {@code profileId}'s. */
    public static List<PersonalSecret> of(KeyService keys, String profileId) {
        List<PersonalSecret> tokens = new ArrayList<>();
        try {
            for (String alias : keys.listKeys()) {
                for (String kind : KINDS) {
                    Optional<Long> account = accountOf(alias, kind, profileId);
                    if (account.isPresent()) {
                        tokens.add(new PersonalSecret(kind, account.get(), keys.getSecret(alias)));
                    }
                }
            }
        } catch (KeyStoreException e) {
            throw new IllegalStateException("Tokens couldn't be read", e);
        }
        return tokens;
    }

    /** Whether {@code secret} is an app's token, which {@link #stage} takes. */
    public static boolean isToken(PersonalSecret secret) {
        return KINDS.contains(secret.kind()) && secret.accountId() != null;
    }

    /** Keeps {@code token} for {@code profileId} under its account's old id, for its app to take once its accounts are in. */
    public static void stage(KeyService keys, String profileId, PersonalSecret token) {
        if (!isToken(token)) {
            throw new IllegalArgumentException("Not an app's token: " + token.kind());
        }
        try {
            keys.storeSecret(MovingSecrets.stagedAlias(token.kind(), profileId, token.accountId()), token.value());
        } catch (KeyStoreException e) {
            throw new IllegalStateException("A token couldn't be kept", e);
        }
    }

    /** Drops every token of {@code profileId}'s still staged: its account didn't come in. */
    public static void dropStaged(KeyService keys, String profileId) {
        deleteWhere(keys, alias -> MovingSecrets.stagedFor(alias, profileId));
    }

    /** Drops {@code profileId}'s tokens: their accounts are being replaced. */
    public static void dropAll(KeyService keys, String profileId) {
        deleteWhere(keys, alias -> KINDS.stream().anyMatch(kind -> accountOf(alias, kind, profileId).isPresent()));
    }

    /** The account {@code alias} is {@code kind}'s token for, if it is one of {@code profileId}'s. */
    public static Optional<Long> accountOf(String alias, String kind, String profileId) {
        String prefix = ("pim." + kind + "." + profileId + ".").toLowerCase(Locale.ROOT);
        String lower = alias.toLowerCase(Locale.ROOT);
        if (!lower.startsWith(prefix)) {
            return Optional.empty();
        }
        String rest = lower.substring(prefix.length());
        return rest.matches("\\d{1,18}") ? Optional.of(Long.parseLong(rest)) : Optional.empty();
    }

    private static void deleteWhere(KeyService keys, Predicate<String> which) {
        try {
            for (String alias : keys.listKeys()) {
                if (which.test(alias)) {
                    keys.deleteKey(alias);
                }
            }
        } catch (KeyStoreException e) {
            throw new IllegalStateException("Tokens couldn't be removed", e);
        }
    }
}
