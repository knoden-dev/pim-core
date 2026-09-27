package com.knoden.pim.profile;

/**
 * A local, non-authenticated identity used to separate one person's data from another's when
 * more than one person shares a single PIM install/database (see CurrentProfile). Not a security
 * concept - no password, no network exposure. {@code id} is a short slug (e.g. "sam", "alex"),
 * used directly as the Hibernate tenant discriminator and as a filesystem/vector-store scoping key.
 */
public record Profile(String id, String displayName) {}
