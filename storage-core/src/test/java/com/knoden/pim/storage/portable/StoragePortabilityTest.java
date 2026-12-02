package com.knoden.pim.storage.portable;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Storage's own entities follow the rule every app's do. */
class StoragePortabilityTest {

    @Test
    void everyFieldThatLooksLikeAReference_isMarked() {
        assertThat(PortableReferences.unmarkedInPackage("com.knoden.pim.storage.database")).isEmpty();
        assertThat(PortableReferences.unmarkedInPackage("com.knoden.pim.storage.household")).isEmpty();
    }
}
