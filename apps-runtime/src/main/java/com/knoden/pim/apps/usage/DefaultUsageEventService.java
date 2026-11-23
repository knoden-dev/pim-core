package com.knoden.pim.apps.usage;

import com.knoden.pim.apps.ClientSessionBroadcaster;
import com.knoden.pim.apps.LiveModuleDirectory;
import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.StorageMessage;
import com.knoden.pim.events.messages.UsageMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * The nav bar ranking's Messenger. The counts are the storage module's (as in PIM): a client's
 * switch into an app ({@code UsageMessage.Recorded}) becomes {@code StorageMessage.RecordUsage} -
 * only for an app that is active, so a client can't store anything else - and its sign-in question
 * ({@code RankingRequested}) becomes {@code RankUsage}, whose answer is passed on as that profile's
 * ranking of its active apps, on the bus (a local window) and to the profile's own sessions (a
 * browser, the PIM Client), each of which applies only the answer to its own question. Where there
 * is no storage module (a client; see {@link StoragePresent}) nothing is counted and the ranking is
 * empty.
 */
@Slf4j
@Service
public class DefaultUsageEventService extends BaseEventService {

    /** A ranking storage is working out: whose question it answers. */
    private record Question(String profileId, UUID correlationId) {}

    private final LiveModuleDirectory modules;
    private final ClientSessionBroadcaster broadcaster;
    private final CurrentProfile currentProfile;
    private final boolean storagePresent;
    /** The rankings asked of storage, by request id (ours, never a client's). */
    private final Map<UUID, Question> asked = new ConcurrentHashMap<>();

    @Autowired
    public DefaultUsageEventService(ApplicationEventPublisher publisher, Environment env, LiveModuleDirectory modules,
                                    ClientSessionBroadcaster broadcaster, CurrentProfile currentProfile) {
        this(publisher, env, modules, broadcaster, currentProfile, StoragePresent.onClassPath(DefaultUsageEventService.class.getClassLoader()));
    }

    DefaultUsageEventService(ApplicationEventPublisher publisher, Environment env, LiveModuleDirectory modules,
                             ClientSessionBroadcaster broadcaster, CurrentProfile currentProfile, boolean storagePresent) {
        super(publisher, env);
        this.modules = modules;
        this.broadcaster = broadcaster;
        this.currentProfile = currentProfile;
        this.storagePresent = storagePresent;
    }

    @EventListener
    public void onRecorded(UsageMessage.Recorded recorded) {
        if (!isActive() || !storagePresent) return;
        if (active().contains(recorded.moduleId())) {
            send(new StorageMessage.RecordUsage(UUID.randomUUID(), recorded.moduleId()));
        }
    }

    @EventListener
    public void onRankingRequested(UsageMessage.RankingRequested request) {
        if (!isActive() || request.correlationId() == null) return;
        if (!storagePresent) {
            answer(request.correlationId(), List.of());
            return;
        }
        UUID requestId = UUID.randomUUID();
        asked.put(requestId, new Question(currentProfile.profileId(), request.correlationId()));
        send(new StorageMessage.RankUsage(requestId));
    }

    @EventListener
    public void onUsageRanked(StorageMessage.UsageRanked ranked) {
        Question question = mine(ranked.requestId());
        if (question == null) return;
        Set<String> active = active();
        answer(question.correlationId(), ranked.moduleIds().stream().filter(active::contains).toList());
    }

    /** The counts couldn't be read: the bar is shown unranked rather than not at all. */
    @EventListener
    public void onUsageRankFailed(StorageMessage.UsageRankFailed failed) {
        Question question = mine(failed.requestId());
        if (question != null) {
            answer(question.correlationId(), List.of());
        }
    }

    /** The question this answer is for, if it was asked here, for the profile now bound. */
    private Question mine(UUID requestId) {
        Question question = asked.remove(requestId);
        return question != null && question.profileId().equals(currentProfile.profileId()) ? question : null;
    }

    private void answer(UUID correlationId, List<String> ranking) {
        UsageMessage.RankedModules answer = new UsageMessage.RankedModules(correlationId, ranking);
        send(answer);
        broadcaster.sendToUser(currentProfile.profileId(), answer);
    }

    private Set<String> active() {
        return modules.all().stream().map(ModuleDescriptor::moduleId).collect(Collectors.toSet());
    }
}
