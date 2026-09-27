package com.knoden.pim.events.view;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OutputAreaHtmlTest {

    @Test
    void escape_null_returnsEmptyString() {
        assertThat(OutputAreaHtml.escape(null)).isEmpty();
    }

    @Test
    void escape_plainText_isUnchanged() {
        assertThat(OutputAreaHtml.escape("Alice Smith")).isEqualTo("Alice Smith");
    }

    @Test
    void escape_htmlSpecialCharacters_areAllEscaped() {
        String escaped = OutputAreaHtml.escape("<script>alert('x')</script> & \"quoted\"");

        assertThat(escaped).isEqualTo("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;quoted&quot;");
        assertThat(escaped).doesNotContain("<script>");
    }

    @Test
    void action_wrapsCommandAsAWindowPimCall() {
        assertThat(OutputAreaHtml.action("/show contacts --edit 7"))
                .isEqualTo("window.pim.action('/show contacts --edit 7'); return false;");
    }

    @Test
    void encodeId_ThenDecodeId_RoundTrips() {
        String value = "https://t.me/alice?text=Weird & <chars> \"here\"";

        String encoded = OutputAreaHtml.encodeId(value);

        assertThat(encoded).matches("[A-Za-z0-9_-]+");
        assertThat(OutputAreaHtml.decodeId(encoded)).isEqualTo(value);
    }

    /** The whole point of {@link OutputAreaHtml#encodeId} - its output must never contain a
     * character that would break out of the single-quoted JS string {@link OutputAreaHtml#action}
     * embeds it in, regardless of what the original untrusted value contained. */
    @Test
    void encodeId_OutputNeverContainsCharactersThatWouldBreakOutOfASingleQuotedJsString() {
        String maliciousDeepLink = "javascript:alert('pwned'); //');window.pim.action('/reset --delete-all";

        String encoded = OutputAreaHtml.encodeId(maliciousDeepLink);

        assertThat(encoded).doesNotContain("'").doesNotContain("\"").doesNotContain(";").doesNotContain(" ");
        String embedded = OutputAreaHtml.action("/open-link " + encoded);
        assertThat(embedded).isEqualTo("window.pim.action('/open-link " + encoded + "'); return false;");
    }
}
