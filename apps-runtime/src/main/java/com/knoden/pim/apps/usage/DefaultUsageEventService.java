package com.knoden.pim.apps.usage;

import com.knoden.pim.apps.ClientSessionBroadcaster;
import com.knoden.pim.apps.LiveModuleDirectory;
import com.knoden.pim.events.BaseEventService;
import com.knoden.pim.events.messages.UsageMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import com.knoden.pim.profile.CurrentProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The nav bar ranking's Messenger: a client's switch into an app ({@code UsageMessage.Recorded}) is
 * counted for the current profile - only an app that is active, so a client can't store anything
 * else - and its sign-in question ({@code RankingRequested}) is answered with that profile's
 * ranking of its active apps, on the bus (a local window) and to the profile's own sessions (a
 * browser, the PIM Client), each of which applies only the answer to its own question. Where there
 * is no storage (see {@link StoragePresent}) nothing is counted and the ranking is empty.
 */
@Slf4j
@Service
public class DefaultUsageEventService extends BaseEventService {

    private final ObjectProvider<AppUsage> usage;
    private final LiveModuleDirectory modules;
    private final ClientSessionBroadcaster broadcaster;
    private final CurrentProfile currentProfile;

    public DefaultUsageEventService(ApplicationEventPublisher publisher, Environment env, ObjectProvider<AppUsage> usage,
                                    LiveModuleDirectory modules, ClientSessionBroadcaster broadcaster,
                                    CurrentProfile currentProfile) {
        super(publisher, env);
        this.usage = usage;
        this.modules = modules;
        this.broadcaster = broadcaster;
        this.currentProfile = currentProfile;
    }

    @EventListener
    public void onRecorded(UsageMessage.Recorded recorded) {
        if (!isActive()) return;
        AppUsage appUsage = usage.getIfAvailable();
        if (appUsage != null && active().contains(recorded.moduleId())) {
            appUsage.record(recorded.moduleId());
        }
    }

    @EventListener
    public void onRankingRequested(UsageMessage.RankingRequested request) {
        if (!isActive() || request.correlationId() == null) return;
        AppUsage appUsage = usage.getIfAvailable();
        Set<String> active = active();
        List<String> ranking = appUsage == null ? List.of() : appUsage.ranking().stream().filter(active::contains).toList();
        UsageMessage.RankedModules answer = new UsageMessage.RankedModules(request.correlationId(), ranking);
        send(answer);
        broadcaster.sendToUser(currentProfile.profileId(), answer);
    }

    private Set<String> active() {
        return modules.all().stream().map(ModuleDescriptor::moduleId).collect(Collectors.toSet());
    }
}
