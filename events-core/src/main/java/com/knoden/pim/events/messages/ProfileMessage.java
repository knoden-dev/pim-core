package com.knoden.pim.events.messages;

import java.util.UUID;

/**
 * What happens to a profile as a whole, in an edition with accounts (a multi-user server).
 * <ul>
 *   <li>{@link Suspended} and {@link Resumed}: broadcast when an account is disabled or enabled
 *   again. Work that runs for a profile on its own, such as an app's open connections, stops on
 *   {@code Suspended} and may start again on {@code Resumed}. Published once the change is
 *   committed, and only when the account's state actually changed. Nothing answers them.</li>
 *   <li>{@link Erase}: the edition is about to delete a disabled account and asks every module that
 *   keeps something for the profile to delete all of it. Each such module answers with one
 *   {@link Erased} naming its part ({@link Erased#STORAGE}, {@link Erased#MEMORY}). Erasing is safe
 *   to repeat: the edition sends it again until every part it expects has answered without a
 *   failure, and only then deletes the account itself.</li>
 * </ul>
 * The desktop never publishes them. Server-side only: none is client-sendable.
 */
public sealed interface ProfileMessage extends EventMessage
        permits ProfileMessage.Suspended, ProfileMessage.Resumed, ProfileMessage.Erase, ProfileMessage.Erased {

    String profileId();

    /** The profile's account was disabled: nothing may run for it any more. */
    record Suspended(String profileId) implements ProfileMessage {}

    /** The profile's account was enabled again. */
    record Resumed(String profileId) implements ProfileMessage {}

    /**
     * Delete everything kept for {@code profileId}. Only for an account that is disabled and about
     * to be deleted: nothing checks that here, so only the edition's own account code may send it.
     */
    record Erase(UUID correlationId, String profileId) implements ProfileMessage {}

    /**
     * One module's answer to {@link Erase}.
     *
     * @param part    which module answers: {@link #STORAGE} or {@link #MEMORY}
     * @param failure null when everything of that part is gone; otherwise why not, for the log
     *                (never anything of the person's content)
     */
    record Erased(UUID correlationId, String profileId, String part, String failure) implements ProfileMessage {

        /** Storage's part: every row in the tenant-scoped tables, the files, household membership. */
        public static final String STORAGE = "storage";
        /** The AI's part: everything in the vector memory. */
        public static final String MEMORY = "memory";

        public boolean done() {
            return failure == null;
        }
    }
}
