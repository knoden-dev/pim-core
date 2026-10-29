package com.knoden.pim.ai.orchestration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlainMathTest {

    // Each from a gemma4 answer in the quality runs, 2026-10-29.
    @Test
    void inlineFormulas_areWrittenOut() {
        assertThat(PlainMath.plain("water boils at approximately $211.95^\\circ\\text{F}$ ($100^\\circ\\text{C}$)."))
                .isEqualTo("water boils at approximately 211.95°F (100°C).");
        assertThat(PlainMath.plain("multiply: $60 \\text{ mph} \\times 2.5 \\text{ hours} = 150 \\text{ miles}$."))
                .isEqualTo("multiply: 60 mph × 2.5 hours = 150 miles.");
        assertThat(PlainMath.plain("as a decimal: $\\$84.50 \\times 0.15 = \\$12.675$, which rounds"))
                .isEqualTo("as a decimal: $84.50 × 0.15 = $12.675, which rounds");
        assertThat(PlainMath.plain("($299,792,458 \\text{ m}\\cdot\\text{s}^{-1}$)"))
                .isEqualTo("(299,792,458 m·s⁻¹)");
        assertThat(PlainMath.plain("a constant denoted $c$, exactly")).isEqualTo("a constant denoted c, exactly");
    }

    @Test
    void displayFormulas_andFractions() {
        assertThat(PlainMath.plain("Use:\n$$F = C \\times \\frac{9}{5} + 32$$\nThen"))
                .isEqualTo("Use:\nF = C × 9/5 + 32\nThen");
        assertThat(PlainMath.plain("$$\\text{which equals } 176.67^\\circ\\text{C}$$")).isEqualTo("which equals 176.67°C");
        assertThat(PlainMath.plain("an area of $5 \\text{ m}^2$ and $\\sqrt{144} = 12$"))
                .isEqualTo("an area of 5 m² and √144 = 12");
    }

    @Test
    void prices_andPlainText_stayAsTheyAre() {
        String prices = "It costs $84.50, and a 15% tip is $12.68; $5 to $10 more for delivery.";
        assertThat(PlainMath.plain(prices)).isEqualTo(prices);
        assertThat(PlainMath.plain("No maths here.")).isEqualTo("No maths here.");
        assertThat(PlainMath.plain(null)).isNull();
    }
}
