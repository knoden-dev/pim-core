package com.knoden.pim.ai.tools;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ToolPromptBudgetTest {

    private final ToolPromptBudget budget = new ToolPromptBudget(1_000);

    @Test
    void whatFits_isKept_cheapestFirst_inTheOriginalOrder() {
        Map<String, Integer> costs = Map.of("search", 300, "mcp", 700, "documents", 200);

        List<String> kept = budget.fit(400, List.of("search", "mcp", "documents"), costs::get);

        assertThat(kept).containsExactly("search", "documents");
    }

    @Test
    void requiredTextPastTheBudget_leavesNoRoomForOptionalTools() {
        assertThat(budget.fit(1_200, List.of("search"), unused -> 1)).isEmpty();
    }

    @Test
    void exactlyTheBudget_fits() {
        assertThat(budget.fit(600, List.of("search"), unused -> 400)).containsExactly("search");
    }

    @Test
    void aProvidersSize_isItsToolsNamesDescriptionsAndSchemas() {
        ToolCallbackProvider provider = provider("searchWeb", "Searches the web.", "{}");

        assertThat(ToolPromptBudget.definitionChars(provider)).isEqualTo(9 + 17 + 2);
        assertThat(ToolPromptBudget.definitionChars(() -> null)).isZero();
    }

    @Test
    void aBudgetMustBePositive() {
        assertThatThrownBy(() -> new ToolPromptBudget(0)).isInstanceOf(IllegalArgumentException.class);
    }

    /** A provider with one tool of exactly this definition. */
    public static ToolCallbackProvider provider(String name, String description, String schema) {
        ToolDefinition definition = ToolDefinition.builder().name(name).description(description).inputSchema(schema).build();
        ToolCallback callback = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                return "";
            }
        };
        return () -> new ToolCallback[] {callback};
    }
}
