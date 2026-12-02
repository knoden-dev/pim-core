package com.knoden.pim.security.portable;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.messages.ProfileMessage;
import com.knoden.pim.security.backup.PortableArchive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Moves one person's data out of a PIM and in, the same in every edition: the edition's own bean
 * extends this with where its files go and which secrets it has. pim-core's modules do their parts
 * (ProfileMessage {@code Export}, {@code Erase}, {@code Import}); this makes the folder, asks every
 * module, waits until storage and the AI's memory have both answered, and packs or opens the file
 * ({@link PortableArchive}). It adds the edition's folder, {@value #EDITION}/: a manifest, and the
 * person's secrets when they chose to take them. Every edition reads every other's files.
 * <p>
 * Each call runs to its end on the caller's thread, which the edition keeps off the bus. A part that
 * fails, or doesn't answer within the wait, ends the run with a message for the person.
 * <ul>
 *   <li><b>Export</b> writes one file where the edition says.</li>
 *   <li><b>Import</b> goes into an account with nothing in it (each part refuses one that has).</li>
 *   <li><b>Restore</b> first exports what is there now (with secrets, under the same passphrase,
 *       where {@link #restoreBackupTarget} says), then erases it as deleting an account does but
 *       keeping the account, then imports.</li>
 * </ul>
 */
public abstract class BasePersonalDataMover extends BaseEventService {

    private static final Logger log = LoggerFactory.getLogger(BasePersonalDataMover.class);

    public static final Set<String> PARTS = Set.of(ProfileMessage.Erased.STORAGE, ProfileMessage.Erased.MEMORY);
    public static final Duration ANSWER_WAIT = Duration.ofMinutes(30);
    public static final String EDITION = "edition";
    public static final String MANIFEST = "manifest.json";
    public static final String SECRETS = "secrets.json";
    public static final int FORMAT = 1;
    public static final String EXTENSION = ".pim-export";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** How a run ended: {@code failure} null when it went through; what didn't come in; the file made. */
    public record Outcome(String failure, List<String> leftOut, Path export) {
        public boolean done() {
            return failure == null;
        }

        public static Outcome failed(String failure) {
            return new Outcome(failure, List.of(), null);
        }
    }

    /** Which edition made a file. */
    public record Edition(String id, String name, String version) {
    }

    record Manifest(int format, String edition, String editionName, String version, String exportedAt, boolean secrets) {
    }

    private record Answer(String failure, List<String> leftOut) {
    }

    private record Waiting(String profileId, Map<String, CompletableFuture<Answer>> parts) {
    }

    private final PortableArchive.Limits limits;
    private final long maxFileBytes;
    private final Duration answerWait;
    private final Clock clock;
    private final Edition edition;
    private final Map<UUID, Waiting> waiting = new ConcurrentHashMap<>();

    /**
     * @param limits       what a file may unpack to
     * @param maxFileBytes the most the person's files in one file may add up to (an account's quota)
     */
    protected BasePersonalDataMover(ApplicationEventPublisher publisher, Environment environment,
                                    PortableArchive.Limits limits, long maxFileBytes, Duration answerWait, Clock clock,
                                    Edition edition) {
        super(publisher, environment);
        this.limits = limits;
        this.maxFileBytes = maxFileBytes;
        this.answerWait = answerWait;
        this.clock = clock;
        this.edition = edition;
    }

    /** A new, empty folder of the edition's for one run, deleted afterwards. */
    protected abstract Path newWork() throws IOException;

    /** Everything of {@code profileId}'s that an export with secrets takes along. */
    protected abstract List<PersonalSecret> secretsOf(String profileId);

    /**
     * Puts {@code secrets} from a file in place for {@code profileId} before the rows come in (an
     * app's token staged, {@link PersonalTokens#stage}). Returns the kinds this edition doesn't keep.
     */
    protected abstract List<String> bringInSecrets(String profileId, List<PersonalSecret> secrets);

    /** After an import: drops whatever {@link #bringInSecrets} staged that nothing took. */
    protected abstract void dropStagedSecrets(String profileId);

    /** Before a restore brings the file in: drops the secrets that belong to what was erased (apps' tokens). */
    protected abstract void dropReplacedSecrets(String profileId);

    /** Where a restore's automatic export of what was there goes. */
    protected abstract Path restoreBackupTarget(String profileId) throws IOException;

    /** Everything of {@code profileId}'s, in one file at {@code target}, under {@code passphrase}. */
    public Outcome export(String profileId, char[] passphrase, boolean withSecrets, Path target) {
        Path work = null;
        Path partial = target.resolveSibling(target.getFileName() + ".part");
        try {
            work = newWork();
            Path folder = work;
            Map<String, Answer> answers = ask(profileId, id -> new ProfileMessage.Export(id, profileId, folder.toString()));
            if (answers == null || answers.values().stream().anyMatch(a -> a.failure() != null)) {
                log.warn("Exporting {} failed: {}", profileId, answers);
                return Outcome.failed("Your data couldn't be gathered. Please try again later.");
            }
            Path own = Files.createDirectories(work.resolve(EDITION));
            JSON.writeValue(own.resolve(MANIFEST).toFile(), new Manifest(FORMAT, edition.id(), edition.name(),
                    edition.version(), clock.instant().toString(), withSecrets));
            if (withSecrets) {
                JSON.writeValue(own.resolve(SECRETS).toFile(), secretsOf(profileId));
            }
            try (OutputStream out = Files.newOutputStream(partial)) {
                PortableArchive.write(work, out, passphrase);
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
            return new Outcome(null, List.of(), target);
        } catch (IOException | RuntimeException e) {
            log.error("Exporting {} failed", profileId, e);
            deleteQuietly(partial);
            return Outcome.failed("Your data couldn't be written into a file. Please try again later.");
        } finally {
            deleteTree(work);
        }
    }

    /**
     * {@code file}, opened with {@code passphrase}, into {@code profileId}'s account: an empty one,
     * or, with {@code restore}, in place of everything there. The file is left as it is.
     */
    public Outcome importFile(String profileId, Path file, char[] passphrase, boolean restore) {
        Path work = null;
        try {
            work = newWork();
            try (InputStream in = Files.newInputStream(file)) {
                PortableArchive.read(in, passphrase, work, limits);
            } catch (PortableArchive.Refused e) {
                return Outcome.failed(e.getMessage());
            }
            Path own = work.resolve(EDITION);
            if (!Files.isRegularFile(own.resolve(MANIFEST))) {
                return Outcome.failed("This file isn't a PIM export.");
            }
            // Read for its format only, so a newer file's other fields don't matter.
            if (JSON.readTree(own.resolve(MANIFEST).toFile()).path("format").asInt(Integer.MAX_VALUE) > FORMAT) {
                return Outcome.failed("This file is from a newer PIM. Update this PIM first.");
            }
            if (filesSize(work.resolve(ProfileMessage.Erased.STORAGE)) > maxFileBytes) {
                return Outcome.failed("This file holds more files than an account here may keep.");
            }
            List<PersonalSecret> moved = Files.isRegularFile(own.resolve(SECRETS))
                    ? JSON.readValue(own.resolve(SECRETS).toFile(), new TypeReference<List<PersonalSecret>>() {})
                    : List.of();
            Path undo = null;
            if (restore) {
                Outcome before = export(profileId, passphrase, true, restoreBackupTarget(profileId));
                if (!before.done()) {
                    return Outcome.failed("Nothing was replaced: what you have now couldn't be saved first. " + before.failure());
                }
                undo = before.export();
                Map<String, Answer> erased = ask(profileId, id -> new ProfileMessage.Erase(id, profileId));
                if (erased == null || erased.values().stream().anyMatch(a -> a.failure() != null)) {
                    log.warn("Erasing {} before a restore failed: {}", profileId, erased);
                    return new Outcome("What you had couldn't all be removed, so nothing was brought in. "
                            + undoHint(true), List.of(), undo);
                }
                dropReplacedSecrets(profileId);
            }
            List<String> leftOut = new ArrayList<>();
            bringInSecrets(profileId, moved).forEach(kind -> leftOut.add("Secrets this PIM doesn't keep (" + kind + ")"));
            Path folder = work;
            Map<String, Answer> answers;
            try {
                answers = ask(profileId, id -> new ProfileMessage.Import(id, profileId, folder.toString()));
            } finally {
                dropStagedSecrets(profileId);
            }
            if (answers == null) {
                return new Outcome("Bringing your data in didn't finish in time. " + undoHint(restore), leftOut, undo);
            }
            List<String> failures = answers.values().stream().map(Answer::failure).filter(f -> f != null).distinct().toList();
            answers.values().forEach(a -> a.leftOut().stream().filter(l -> !leftOut.contains(l)).forEach(leftOut::add));
            if (!failures.isEmpty()) {
                return new Outcome((String.join(" ", failures) + " " + undoHint(restore)).strip(), leftOut, undo);
            }
            return new Outcome(null, leftOut, undo);
        } catch (IOException | RuntimeException e) {
            log.error("Importing into {} failed", profileId, e);
            return Outcome.failed(("Something went wrong bringing your data in. " + undoHint(restore)).strip());
        } finally {
            deleteTree(work);
        }
    }

    private static String undoHint(boolean restore) {
        return restore ? "What you had before is in the automatic export." : "";
    }

    /** Sends the request {@code make} builds and waits for every part's answer; null when one didn't come in time. */
    private Map<String, Answer> ask(String profileId, Function<UUID, ? extends EventMessage> make) {
        UUID correlationId = UUID.randomUUID();
        Map<String, CompletableFuture<Answer>> parts = new LinkedHashMap<>();
        PARTS.forEach(part -> parts.put(part, new CompletableFuture<>()));
        waiting.put(correlationId, new Waiting(profileId, parts));
        try {
            send(make.apply(correlationId));
            long deadline = System.nanoTime() + answerWait.toNanos();
            Map<String, Answer> answers = new LinkedHashMap<>();
            for (Map.Entry<String, CompletableFuture<Answer>> part : parts.entrySet()) {
                answers.put(part.getKey(), part.getValue().get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
            }
            return answers;
        } catch (TimeoutException e) {
            log.warn("A part didn't answer for {} in time", profileId);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            return null;
        } finally {
            waiting.remove(correlationId);
        }
    }

    @EventListener
    public void onExported(ProfileMessage.Exported exported) {
        answer(exported.correlationId(), exported.profileId(), exported.part(), new Answer(exported.failure(), List.of()));
    }

    @EventListener
    public void onErased(ProfileMessage.Erased erased) {
        answer(erased.correlationId(), erased.profileId(), erased.part(), new Answer(erased.failure(), List.of()));
    }

    @EventListener
    public void onImported(ProfileMessage.Imported imported) {
        answer(imported.correlationId(), imported.profileId(), imported.part(),
                new Answer(imported.failure(), imported.leftOut() == null ? List.of() : imported.leftOut()));
    }

    private void answer(UUID correlationId, String profileId, String part, Answer answer) {
        Waiting pending = correlationId == null ? null : waiting.get(correlationId);
        if (pending == null || !pending.profileId().equals(profileId)) {
            return;
        }
        CompletableFuture<Answer> future = pending.parts().get(part);
        if (future != null) {
            future.complete(answer);
        }
    }

    private static long filesSize(Path storage) throws IOException {
        Path files = storage.resolve("files");
        if (!Files.isDirectory(files)) {
            return 0;
        }
        try (Stream<Path> walk = Files.walk(files)) {
            return walk.filter(Files::isRegularFile).mapToLong(file -> {
                try {
                    return Files.size(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }).sum();
        }
    }

    /** Deletes {@code folder} with everything in it, if it's there. */
    public static void deleteTree(Path folder) {
        if (folder == null || !Files.exists(folder)) {
            return;
        }
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("Couldn't delete {} ({})", folder, e.getClass().getSimpleName());
        }
    }

    public static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Couldn't delete {} ({})", file, e.getClass().getSimpleName());
        }
    }
}
