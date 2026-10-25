package com.knoden.pim.storage.database.entity;

import java.io.Serializable;

/**
 * The identity of a {@link StorageData} row: a key is unique only within its profile. Hibernate
 * stamps the profile from the current tenant, so callers look rows up by key (the repository's
 * key queries get the tenant filter) rather than building this themselves.
 */
public record StorageDataId(String profileId, String key) implements Serializable {
}
