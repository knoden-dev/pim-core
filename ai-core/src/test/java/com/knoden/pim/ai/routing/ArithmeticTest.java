package com.knoden.pim.ai.routing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArithmeticTest {

    @Test
    void evaluatesWithPrecedenceParenthesesPowersAndSqrt() {
        assertThat(Arithmetic.evaluate("5*12*2.54 + 10*2.54")).hasValueSatisfying(v -> assertThat(Arithmetic.format(v)).isEqualTo("177.8"));
        assertThat(Arithmetic.evaluate("(212 - 32) * 5/9")).contains(100.0);
        assertThat(Arithmetic.evaluate("2^3^2")).contains(512.0);
        assertThat(Arithmetic.evaluate("-2^2")).contains(-4.0);
        assertThat(Arithmetic.evaluate("sqrt(16) + 1,000 × 2")).contains(2004.0);
        assertThat(Arithmetic.evaluate("1000 * (1 + 5/100)^10").map(Arithmetic::format)).contains("1628.894627");
    }

    @Test
    void anythingElse_isNoValue() {
        assertThat(Arithmetic.evaluate("NONE")).isEmpty();
        assertThat(Arithmetic.evaluate("2 * x")).isEmpty();
        assertThat(Arithmetic.evaluate("System.exit(0)")).isEmpty();
        assertThat(Arithmetic.evaluate("(1 + 2")).isEmpty();
        assertThat(Arithmetic.evaluate("1/0")).isEmpty();
        assertThat(Arithmetic.evaluate("")).isEmpty();
    }

    @Test
    void formatsAsAReplyWould() {
        assertThat(Arithmetic.format(7200.0)).isEqualTo("7200");
        assertThat(Arithmetic.format(1.0 / 3)).isEqualTo("0.333333");
        assertThat(Arithmetic.format(-0.0)).isEqualTo("0");
    }
}
