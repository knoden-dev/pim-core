package com.knoden.pim.events.messages;

import java.util.List;

/**
 * Usage-history signal for the nav bar's live ranking (see CONFIGURATION_TOOL_VISION.md's
 * "usage-ranked, mostly-silent loading" revision) - replaces the old manually-configured
 * NavGroupPreferences/MenuButton popup with a computed top-N of recently-used modules.
 */
public sealed interface UsageMessage extends EventMessage
        permits UsageMessage.Recorded, UsageMessage.RankedModules {

    // UI -> storage: fire-and-forget, "this module was just switched into". No response is
    // awaited directly - storage answers with a fresh RankedModules broadcast instead (see below),
    // the same push style BaseEventService#narrate already uses for Activity.
    record Recorded(String moduleId) implements UsageMessage, ClientRequest {}

    // storage -> UI: the current top-ranked module ids for this profile, most-recently-used
    // first. Pushed once at startup (from whatever history already exists) and again after every
    // Recorded event - never a reply to a specific request, so no correlationId, same shape as
    // UiMessage.Activity/Notification.
    record RankedModules(List<String> moduleIds) implements UsageMessage {}
}
