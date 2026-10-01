package com.knoden.pim.events.messages;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestRefusedTest {

    // A refusal is the server's record of a denial; a client must never be able to send (or forge) one.
    @Test
    void isNeverClientSendable() {
        assertThat(ClientRequest.class.isAssignableFrom(RequestRefused.class)).isFalse();
    }
}
