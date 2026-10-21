package com.knoden.pim.events.messages;

/**
 * Whether a profile may still be acted for: broadcasts from an edition with accounts (a multi-user
 * server) when one is disabled ({@link Suspended}) or enabled again ({@link Resumed}). Work that
 * runs for a profile on its own, such as an app's open connections, stops on {@link Suspended} and
 * may start again on {@link Resumed}. Published once the change is committed, and only when the
 * account's state actually changed. The desktop never publishes them. Nothing answers them.
 * <p>
 * Server-side only: neither is client-sendable.
 */
public sealed interface ProfileMessage extends EventMessage
        permits ProfileMessage.Suspended, ProfileMessage.Resumed {

    String profileId();

    /** The profile's account was disabled: nothing may run for it any more. */
    record Suspended(String profileId) implements ProfileMessage {}

    /** The profile's account was enabled again. */
    record Resumed(String profileId) implements ProfileMessage {}
}
