package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** The default {@link AppMemoryService}; all of its logic is in {@link BaseAppMemoryService}. */
@Service
public class DefaultAppMemoryService extends BaseAppMemoryService {

    public DefaultAppMemoryService(ObjectProvider<VectorStoreService> vectorStoreService, CurrentProfile currentProfile) {
        super(vectorStoreService, currentProfile);
    }
}
