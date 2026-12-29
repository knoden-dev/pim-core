package com.knoden.pim.events.messages;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The storage module's commands and their follow-ups. Other modules store data by sending these
 * over the bus; only the storage module touches the database or the file system for them.
 * <p>
 * Files belong to whoever owns the work in flight (the bound profile, or the household while one is
 * acting) and to the app that names itself as {@code context}: an app sees only its own files of
 * its own owner. A {@code path} is relative, with {@code /} between folders. None of these is
 * client-sendable.
 */
public interface StorageMessage extends EventMessage {
    String getContext(); // e.g., "journal", "diary", "ai_chat"

    /**
     * Persists a completed AI conversation to the relational DB - the AI chat's, or an app's own (a
     * Worklog review), under the app's {@code context}. Saving the same conversation again in the
     * same context replaces its stored copy. Answered by {@link AiConversationSaved} or
     * {@link AiConversationSaveFailed}.
     *
     * @param metadata what else the stored conversation records (e.g. Worklog's {@code worklogId});
     *                 its {@code conversationId} and {@code context} always come from this command
     */
    record AiConversationSaveCommand(UUID conversationId, String context, String messagesJson,
                                     Map<String, String> metadata) implements StorageMessage {
        public AiConversationSaveCommand {
            metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }

        public AiConversationSaveCommand(UUID conversationId, String context, String messagesJson) {
            this(conversationId, context, messagesJson, Map.of());
        }

        @Override public String getContext() { return context; }
    }

    /**
     * {@link AiConversationSaveCommand}'s follow-up: the conversation is written and committed.
     *
     * @param nowSaved how many conversations of this context the person has saved, this new one
     *                 included; 0 when it replaced its earlier copy, or when not known
     */
    record AiConversationSaved(UUID conversationId, String context, long nowSaved) implements StorageMessage {
        public AiConversationSaved(UUID conversationId, String context) {
            this(conversationId, context, 0);
        }

        @Override public String getContext() { return context; }
    }

    /**
     * {@link AiConversationSaveCommand}'s follow-up: nothing was written.
     *
     * @param reason what to tell the user, from the save observer that failed it; null when nothing
     *               more specific is known
     */
    record AiConversationSaveFailed(UUID conversationId, String context, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    // ── Files ────────────────────────────────────────────────────────────────

    /**
     * Stores {@code content} at {@code path} in {@code context}'s files, replacing any file there.
     * Answered by {@link FileStored} or {@link FileStoreFailed}.
     *
     * @param requestId the sender's id for this request, repeated in the follow-up
     * @param context   the app storing the file (lower case letters, digits, {@code -} and {@code _})
     * @param path      relative path, e.g. {@code "exports/trip.pdf"}
     * @param content   the file's bytes (copied in and out, never logged)
     */
    record StoreFile(UUID requestId, String context, String path, byte[] content) implements StorageMessage {
        public StoreFile {
            content = content == null ? null : content.clone();
        }
        @Override public byte[] content() { return content == null ? null : content.clone(); }
        @Override public String getContext() { return context; }
        @Override public String toString() {
            return "StoreFile[requestId=" + requestId + ", context=" + context + ", path=" + path
                    + ", bytes=" + (content == null ? 0 : content.length) + "]";
        }
    }

    /**
     * {@link StoreFile}'s follow-up: the file is written, {@code size} bytes.
     *
     * @param location where the file is on this machine, for handing to the user's system to open
     *                 (an app's {@code OpenFile}); never for writing, and never sent to a client as is
     */
    record FileStored(UUID requestId, String context, String path, long size, String location) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * {@link StoreFile}'s follow-up: nothing was written.
     *
     * @param reason what to tell the user; never an exception's text
     */
    record FileStoreFailed(UUID requestId, String context, String path, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /** Reads the file at {@code path} in {@code context}'s files. Answered by {@link FileRead} or {@link FileReadFailed}. */
    record ReadFile(UUID requestId, String context, String path) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /** {@link ReadFile}'s follow-up: the file's bytes (copied in and out, never logged). */
    record FileRead(UUID requestId, String context, String path, byte[] content) implements StorageMessage {
        public FileRead {
            content = content == null ? null : content.clone();
        }
        @Override public byte[] content() { return content == null ? null : content.clone(); }
        @Override public String getContext() { return context; }
        @Override public String toString() {
            return "FileRead[requestId=" + requestId + ", context=" + context + ", path=" + path
                    + ", bytes=" + (content == null ? 0 : content.length) + "]";
        }
    }

    /**
     * {@link ReadFile}'s follow-up: nothing was read (no such file among this app's files included).
     *
     * @param reason what to tell the user; never an exception's text
     */
    record FileReadFailed(UUID requestId, String context, String path, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * Deletes the file at {@code path} in {@code context}'s files; deleting a file that isn't there
     * succeeds. Answered by {@link FileDeleted} or {@link FileDeleteFailed}.
     */
    record DeleteFile(UUID requestId, String context, String path) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /** {@link DeleteFile}'s follow-up: the file is gone. */
    record FileDeleted(UUID requestId, String context, String path) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * {@link DeleteFile}'s follow-up: the file is still there.
     *
     * @param reason what to tell the user; never an exception's text
     */
    record FileDeleteFailed(UUID requestId, String context, String path, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * Lists the files under {@code folder} (and its subfolders) in {@code context}'s files.
     * Answered by {@link FilesListed} or {@link FileListFailed}.
     *
     * @param folder relative folder, or {@code ""} for all of the app's files
     */
    record ListFiles(UUID requestId, String context, String folder) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /** {@link ListFiles}'s follow-up: the files' paths, relative to the app's files, sorted. */
    record FilesListed(UUID requestId, String context, String folder, List<String> paths) implements StorageMessage {
        public FilesListed {
            paths = List.copyOf(paths);
        }
        @Override public String getContext() { return context; }
    }

    /**
     * {@link ListFiles}'s follow-up: nothing could be listed.
     *
     * @param reason what to tell the user; never an exception's text
     */
    record FileListFailed(UUID requestId, String context, String folder, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    // ── Kept files (one per content, with the name each is shown under) ─────

    /**
     * What each of {@code locations} is among {@code context}'s kept files. Answered by
     * {@link FilesDescribed} or {@link FileDescribeFailed}.
     */
    record DescribeFiles(UUID requestId, String context, List<String> locations) implements StorageMessage {
        public DescribeFiles {
            locations = List.copyOf(locations);
        }
        @Override public String getContext() { return context; }
    }

    /**
     * {@link DescribeFiles}'s follow-up: the locations that are the app's kept files, each with its
     * path and shown name; any other location is left out.
     */
    record FilesDescribed(UUID requestId, String context, List<DescribedFile> files) implements StorageMessage {
        public FilesDescribed {
            files = List.copyOf(files);
        }
        @Override public String getContext() { return context; }
    }

    /**
     * One kept file.
     *
     * @param shownName null for a file kept with no name
     */
    record DescribedFile(String location, String path, String shownName) {}

    /** {@link DescribeFiles}'s follow-up: nothing could be described. */
    record FileDescribeFailed(UUID requestId, String context, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * The kept file in {@code folder} shown under {@code shownName}. Answered by {@link FileFound}
     * (its location, or null if there is none) or {@link FileFindFailed}.
     */
    record FindFile(UUID requestId, String context, String folder, String shownName) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /**
     * {@link FindFile}'s follow-up.
     *
     * @param location null when no kept file has that name
     */
    record FileFound(UUID requestId, String context, String location) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    /** {@link FindFile}'s follow-up: nothing could be looked up. */
    record FileFindFailed(UUID requestId, String context, String reason) implements StorageMessage {
        @Override public String getContext() { return context; }
    }

    // ── App usage ────────────────────────────────────────────────────────────

    /** The context usage commands report: the counts aren't any one app's. */
    String USAGE_CONTEXT = "usage";

    /**
     * Counts a switch into {@code moduleId} for whoever owns the work in flight, today. The sender
     * names only apps that exist; storage keeps a bounded number. Answered by {@link UsageRecorded}
     * or {@link UsageRecordFailed}.
     */
    record RecordUsage(UUID requestId, String moduleId) implements StorageMessage {
        @Override public String getContext() { return USAGE_CONTEXT; }
    }

    /** {@link RecordUsage}'s follow-up: counted. */
    record UsageRecorded(UUID requestId, String moduleId) implements StorageMessage {
        @Override public String getContext() { return USAGE_CONTEXT; }
    }

    /** {@link RecordUsage}'s follow-up: nothing was counted. */
    record UsageRecordFailed(UUID requestId, String moduleId, String reason) implements StorageMessage {
        @Override public String getContext() { return USAGE_CONTEXT; }
    }

    /**
     * The apps used lately by whoever owns the work in flight, most used first. Answered by
     * {@link UsageRanked} or {@link UsageRankFailed}.
     */
    record RankUsage(UUID requestId) implements StorageMessage {
        @Override public String getContext() { return USAGE_CONTEXT; }
    }

    /** {@link RankUsage}'s follow-up: only apps used in the window, most used first. */
    record UsageRanked(UUID requestId, List<String> moduleIds) implements StorageMessage {
        public UsageRanked {
            moduleIds = moduleIds == null ? List.of() : List.copyOf(moduleIds);
        }
        @Override public String getContext() { return USAGE_CONTEXT; }
    }

    /** {@link RankUsage}'s follow-up: the counts couldn't be read. */
    record UsageRankFailed(UUID requestId, String reason) implements StorageMessage {
        @Override public String getContext() { return USAGE_CONTEXT; }
    }

    /**
     * A file request for a shared space's files (docs/SHARED_SPACES.md; a law firm's matter) rather
     * than the person's: storage enters the space for {@code message} - checking, now, that the
     * current person is on it, and auditing a refusal - and answers as usual, by request id. Refused,
     * it answers with the request's failure. Only file requests: {@link ReadFile},
     * {@link DeleteFile}, {@link ListFiles}, {@link DescribeFiles} and {@link FindFile}.
     */
    record InSpace(UUID spaceId, StorageMessage message) implements StorageMessage {
        public InSpace {
            java.util.Objects.requireNonNull(spaceId, "spaceId");
            if (!(message instanceof ReadFile || message instanceof DeleteFile || message instanceof ListFiles
                    || message instanceof DescribeFiles || message instanceof FindFile)) {
                throw new IllegalArgumentException("Not a file request a space takes: " + message);
            }
        }

        @Override public String getContext() { return message.getContext(); }
    }

    /**
     * Copies one of the person's kept files ({@code folder}, found by its shown or stored name, as
     * {@link FindFile}) into the same folder of a shared space's files, as the person - who must be
     * on the space now. The person's copy stays: whether anything of theirs still uses it is their
     * app's to decide. Answered by {@link FileFound} with the space's copy (null: the person has no
     * such file) or {@link FileFindFailed}.
     */
    record CopyIntoSpace(UUID requestId, UUID spaceId, String context, String folder, String fileName)
            implements StorageMessage {
        public CopyIntoSpace {
            java.util.Objects.requireNonNull(spaceId, "spaceId");
        }

        @Override public String getContext() { return context; }
    }
}
