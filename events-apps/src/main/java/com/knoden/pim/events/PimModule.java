package com.knoden.pim.events;

public interface PimModule extends EventService {
    String getModuleId();
    ContextHandler getContextHandler();
}