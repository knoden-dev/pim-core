package com.knoden.pim.storage.usage;

import com.knoden.pim.storage.StorageService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Clock;

/** App usage in the profile's storage, on this computer's clock. */
@Service
public class DefaultUsageCounts extends BaseUsageCounts {

    public DefaultUsageCounts(ObjectProvider<StorageService> storage) {
        super(storage::getIfAvailable, Clock.systemDefaultZone());
    }
}
