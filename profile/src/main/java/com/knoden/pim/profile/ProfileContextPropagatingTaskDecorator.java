package com.knoden.pim.profile;

import org.springframework.core.task.TaskDecorator;

/**
 * Snapshots {@link ProfileContext} on the thread submitting work to an async executor and rebinds
 * it on whichever thread actually runs the task, so tenant identity survives the hop onto the
 * event bus's async multicaster (see ui module's UiConfiguration) and the {@code @Async} pool -
 * both of which run every Messenger's {@code @EventListener}/{@code @Async} method on a different
 * thread than the one that published the triggering event. Safe under thread-pool reuse: each
 * decorated task carries its own captured value and, after running, restores whatever the running
 * thread had bound before - not a blanket clear, because a bounded pool with a caller-runs policy
 * may run the task on the publishing thread itself, whose own context must survive.
 */
public class ProfileContextPropagatingTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        String profileId = ProfileContext.get();
        return () -> {
            String previous = ProfileContext.get();
            if (profileId != null) {
                ProfileContext.set(profileId);
            } else {
                ProfileContext.clear();
            }
            try {
                runnable.run();
            } finally {
                if (previous != null) {
                    ProfileContext.set(previous);
                } else {
                    ProfileContext.clear();
                }
            }
        };
    }
}
