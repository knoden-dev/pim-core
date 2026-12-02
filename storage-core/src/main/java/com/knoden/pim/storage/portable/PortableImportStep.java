package com.knoden.pim.storage.portable;

import java.util.Optional;

/**
 * An app's own step after its rows were moved in ({@link TenantRowImporter}), for what the generic
 * import can't know: a value built from a row's id (IM's thread key is {@code <accountId>:<chat>}),
 * say. Runs in the import's transaction, as the person, once every row is in; a failure rolls the
 * whole import back. A bean; each app's step touches only its own tables.
 */
public interface PortableImportStep {

    void afterRowsImported(MovedIds ids);

    /** Where the rows read in went. */
    interface MovedIds {

        /**
         * The id on this PIM of the {@code entity} row that had {@code oldId} in the file; empty when
         * no such row was in the file.
         */
        Optional<Object> newIdOf(Class<?> entity, Object oldId);
    }
}
