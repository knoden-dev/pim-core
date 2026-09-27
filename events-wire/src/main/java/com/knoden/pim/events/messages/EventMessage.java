package com.knoden.pim.events.messages;

import java.time.Instant;
import java.util.UUID;

public interface EventMessage {
    default UUID getMessageId() { return UUID.randomUUID(); }
    default Instant getTimestamp() { return Instant.now(); }
}