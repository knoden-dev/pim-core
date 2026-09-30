package com.knoden.pim.ai.tools;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReplySourcesTest {

    @Test
    void appendTo_listsEachRecordedSourceOnceInOrder() {
        ReplySources sources = new ReplySources();
        ToolContext context = new ToolContext(Map.of(ReplySources.TOOL_CONTEXT_KEY, sources));

        ReplySources.record(context, "Access Control Policy, page 3");
        ReplySources.record(context, "Access Control Policy, page 2");
        ReplySources.record(context, "Access Control Policy, page 3");

        assertThat(sources.appendTo("Remote access needs a hardware key.\n"))
                .isEqualTo("Remote access needs a hardware key.\n\n"
                        + "Sources: Access Control Policy, page 3; Access Control Policy, page 2");
    }

    @Test
    void appendTo_withNothingRecordedOrABlankReply_leavesTheReplyAlone() {
        ReplySources sources = new ReplySources();
        assertThat(sources.appendTo("Hello.")).isEqualTo("Hello.");

        sources.add("A, page 1");
        assertThat(sources.appendTo("  ")).isEqualTo("  ");
    }

    @Test
    void record_withoutACollectorOrWithABlankSource_isANoOp() {
        ReplySources.record(null, "A, page 1");
        ReplySources.record(new ToolContext(Map.of()), "A, page 1");

        ReplySources sources = new ReplySources();
        ReplySources.record(new ToolContext(Map.of(ReplySources.TOOL_CONTEXT_KEY, sources)), " ");
        assertThat(sources.list()).isEmpty();
    }
}
