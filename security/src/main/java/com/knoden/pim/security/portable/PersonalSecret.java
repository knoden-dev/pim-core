package com.knoden.pim.security.portable;

/**
 * One of a person's own secrets, as an export that includes them carries it: {@code kind} names
 * whose it is ({@code im}, {@code social}: an app's token for one of its accounts, with that
 * account's id; an edition's own kinds, such as an AI key, without one).
 */
public record PersonalSecret(String kind, Long accountId, String value) {
}
