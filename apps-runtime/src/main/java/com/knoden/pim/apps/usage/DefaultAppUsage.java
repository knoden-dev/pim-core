package com.knoden.pim.apps.usage;

import com.knoden.pim.storage.StorageService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * App usage in the profile's storage - only where there is storage (an engine: PIM Desktop, a
 * server). A client without pim-storage-core (the PIM Client) has no such class, and this isn't
 * registered there at all (see {@link StoragePresent}).
 */
@Component
@Conditional(StoragePresent.class)
public class DefaultAppUsage extends BaseAppUsage {

    public DefaultAppUsage(ObjectProvider<StorageService> storage) {
        super(storage::getIfAvailable, Clock.systemDefaultZone());
    }
}
