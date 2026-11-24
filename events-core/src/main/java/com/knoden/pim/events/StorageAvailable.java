package com.knoden.pim.events;

/**
 * Capability interface saying "storage is here": something in this application answers
 * {@link com.knoden.pim.events.messages.StorageMessage}s. Storage's Messenger implements it, so a
 * module that only talks to storage over the bus can tell a server or desktop from a client
 * without depending on storage or naming any of its classes - it asks the context for this bean
 * ({@code ObjectProvider<StorageAvailable>}). Like {@link HouseholdDirectory}, it is how a module
 * learns about storage; everything it wants from storage still goes over the bus.
 */
public interface StorageAvailable {
}
