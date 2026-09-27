package com.knoden.pim.events.messages;

import com.knoden.pim.events.module.ModuleDescriptor;

import java.util.List;
import java.util.UUID;

/**
 * Descriptive-metadata handshake between a Remote-mode client-launcher (no PimModule beans of its
 * own - see events.module.ModuleDescriptor and :ui's LiveModuleDirectory) and the connected engine:
 * "what modules/menus/forms do you actually have wired right now?" Mirrors ContactMessage's
 * Request/Response shape.
 * <p>
 * Deliberately descriptive-only - carries ModuleDescriptor/MenuOption/FormField data, never a
 * ClientContextHandler's real behavior (buildSaveMessage/buildSubmitMessage/etc stay engine-only).
 * A later, separate "generic action relay" message pair (making an arbitrary pimi module remotely
 * actionable) is explicitly out of scope here and can be added alongside this one without touching
 * it.
 */
public sealed interface ModuleDirectoryMessage extends EventMessage
        permits ModuleDirectoryMessage.Request, ModuleDirectoryMessage.Response {

    // client-launcher -> engine: "send me the live module directory"
    record Request(UUID correlationId) implements ModuleDirectoryMessage, ClientRequest {}

    // engine -> client-launcher: LiveModuleDirectory#all(), straight off this connection's own context
    record Response(UUID correlationId, List<ModuleDescriptor> modules) implements ModuleDirectoryMessage {}
}
