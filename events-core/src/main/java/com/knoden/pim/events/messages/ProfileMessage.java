package com.knoden.pim.events.messages;

import java.util.List;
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
 *   <li>{@link Export} and {@link Import}: moving a person's data (see pim-core's
 *   {@code docs/DATA_PORTABILITY.md}). The edition gives an empty folder of its own; each module
 *   that keeps something for the profile writes its part into, or reads it from, the subfolder
 *   named after its part, and answers with one {@link Exported} or {@link Imported}. The edition
 *   packs or unpacks the folder ({@code security}'s {@code PortableArchive}); modules never see the
 *   file or its passphrase. Every edition uses these, the desktop too.</li>
 * </ul>
 * Suspended, Resumed and Erase come only from an edition with accounts. None is client-sendable.
 */
public sealed interface ProfileMessage extends EventMessage
        permits ProfileMessage.Suspended, ProfileMessage.Resumed, ProfileMessage.Erase, ProfileMessage.Erased,
                ProfileMessage.Export, ProfileMessage.Exported, ProfileMessage.Import, ProfileMessage.Imported {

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

    /**
     * Write everything kept for {@code profileId} into {@code folder}/{@code <part>}. Only the
     * edition sends it, for the person themselves (signed in, or the desktop's own person), into a
     * folder it made empty and keeps to itself.
     *
     * @param folder absolute path of the edition's working folder
     */
    record Export(UUID correlationId, String profileId, String folder) implements ProfileMessage {}

    /**
     * One module's answer to {@link Export}.
     *
     * @param part    {@link Erased#STORAGE} or {@link Erased#MEMORY}
     * @param failure null when the part was written; otherwise why not, for the log (never content)
     */
    record Exported(UUID correlationId, String profileId, String part, String failure) implements ProfileMessage {

        public boolean done() {
            return failure == null;
        }
    }

    /**
     * Read {@code folder}/{@code <part>} into {@code profileId}'s own data, which must be empty (a
     * new account, or one the edition erased first to restore a backup). The folder comes from a
     * file the person gave: the edition has checked the file's integrity, but every module still
     * treats what it reads as untrusted. Ids and the tenant come from here, never from the folder.
     *
     * @param folder absolute path of the edition's working folder
     */
    record Import(UUID correlationId, String profileId, String folder) implements ProfileMessage {}

    /**
     * One module's answer to {@link Import}.
     *
     * @param part     {@link Erased#STORAGE} or {@link Erased#MEMORY}
     * @param failure  null when the part was read in; otherwise why not, in words for the person
     *                 (never content)
     * @param leftOut  what was in the file but not taken in, in words for the person (a table this
     *                 installation doesn't have, say); never content
     */
    record Imported(UUID correlationId, String profileId, String part, String failure, List<String> leftOut)
            implements ProfileMessage {

        public Imported {
            leftOut = leftOut == null ? List.of() : List.copyOf(leftOut);
        }

        public boolean done() {
            return failure == null;
        }
    }
}
