package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModelCalculatorTest {

    @Test
    void parsesTheExpressionLine_andWorksItOut() {
        assertThat(ModelCalculator.parse("expression: `5*12*2.54 + 10*2.54`")).hasValueSatisfying(calculation -> {
            assertThat(calculation.expression()).isEqualTo("5*12*2.54 + 10*2.54");
            assertThat(calculation.result()).isEqualTo("177.8");
        });
        assertThat(ModelCalculator.parse("Expression: 200 * 36 =")).hasValueSatisfying(c -> assertThat(c.result()).isEqualTo("7200"));
        // As gemma4 answers (probed 2026-10-30): no label, dollar signs.
        assertThat(ModelCalculator.parse("( (5 * 12 + 10) * 2.54 )")).hasValueSatisfying(c -> assertThat(c.result()).isEqualTo("177.8"));
        assertThat(ModelCalculator.parse("$84.50 * 0.15$")).hasValueSatisfying(c -> assertThat(c.result()).isEqualTo("12.675"));
        assertThat(ModelCalculator.parse("20000 * (6/1200) / (1 - (1 + 6/1200)^(-60))"))
                .hasValueSatisfying(c -> assertThat(c.result()).startsWith("386.656"));
    }

    @Test
    void none_noLine_orNoArithmetic_isNoCalculation() {
        assertThat(ModelCalculator.parse("expression: NONE")).isEmpty();
        assertThat(ModelCalculator.parse("NONE")).isEmpty();
        assertThat(ModelCalculator.parse("The answer is 177.8")).isEmpty();
        assertThat(ModelCalculator.parse("expression: days until Christmas")).isEmpty();
        assertThat(ModelCalculator.parse(null)).isEmpty();
    }

    // Live, 2026-10-30: gemma4's own arithmetic gave 179.2 cm for 5 feet 10 inches.
    @Test
    void aReplyGivesTheValue_roundedAsAPersonWould_notAFigureOfItsOwn() {
        var height = new Calculation("5*12*2.54 + 10*2.54", 177.8);
        assertThat(height.givenIn("5 feet 10 inches is 177.8 centimeters.")).isTrue();
        assertThat(height.givenIn("That's about 178 cm.")).isTrue();
        assertThat(height.givenIn("5 feet 10 inches is equal to 179.2 centimeters.")).isFalse();
        assertThat(new Calculation("200*36", 7200).givenIn("You will have $7,200 after 3 years.")).isTrue();
        assertThat(new Calculation("1000*(1+5/100)^10", 1628.894627).givenIn("about $1,628.89")).isTrue();
    }
}
