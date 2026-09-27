package com.knoden.pim.events.wire;

import com.knoden.pim.events.messages.AiMessage;
import com.knoden.pim.events.messages.ClientRequest;
import com.knoden.pim.events.messages.UiMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Both directions of the wire, as the server and the desktop client each use them. */
class EventMessageWireCodecTest {

    private static final String PREFIX = "com.knoden.pim.events.messages.";

    private final JsonMapper codec = EventMessageWireCodec.build();

    @Test
    void aClientRequestRoundTripsWithItsType() {
        AiMessage.Submit submit = new AiMessage.Submit(UUID.randomUUID(), "hello");

        String json = codec.writeValueAsString(submit);

        assertThat(json).contains("\"@type\":\"" + PREFIX + "AiMessage$Submit\"");
        assertThat(codec.readValue(json, ClientRequest.class)).isEqualTo(submit);
    }

    @Test
    void aReplyReadsAsAUiMessage() {
        UiMessage.Response response = new UiMessage.Response(UUID.randomUUID(), "<b>plain</b>", true);

        UiMessage read = codec.readValue(codec.writeValueAsString(response), UiMessage.class);

        assertThat(read).isEqualTo(response);
    }

    @Test
    void aClientRefusesANonUiMessageFromTheServer() {
        String json = codec.writeValueAsString(new AiMessage.Clear(UUID.randomUUID()));

        assertThatThrownBy(() -> codec.readValue(json, UiMessage.class)).isInstanceOf(JacksonException.class);
    }

    @Test
    void refusesAClassOutsideTheEventsPackages() {
        assertThatThrownBy(() -> codec.readValue("{\"@type\":\"java.lang.ProcessBuilder\",\"command\":[\"id\"]}",
                UiMessage.class)).isInstanceOf(JacksonException.class);
    }
}
