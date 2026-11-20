package com.knoden.pim.ai.vector;

import com.knoden.pim.profile.CurrentProfile;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** The default {@link SavedMemoryRecall}; all of its logic is in {@link BaseSavedMemoryRecall}. */
@Service
public class DefaultSavedMemoryRecall extends BaseSavedMemoryRecall {

    public DefaultSavedMemoryRecall(ObjectProvider<VectorStoreService> vectorStoreService, CurrentProfile currentProfile) {
        super(vectorStoreService, currentProfile);
    }
}
