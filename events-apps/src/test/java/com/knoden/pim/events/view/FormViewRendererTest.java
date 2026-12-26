package com.knoden.pim.events.view;

import com.knoden.pim.events.form.DateFormField;
import com.knoden.pim.events.form.FileFormField;
import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.form.MultilineTextFormField;
import com.knoden.pim.events.form.PasswordFormField;
import com.knoden.pim.events.form.SelectFormField;
import com.knoden.pim.events.form.TextFormField;
import com.knoden.pim.events.form.TimeFormField;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FormViewRendererTest {

    private static final List<FormField> FIELDS = List.of(
            new TextFormField("description", "Description", true, false),
            new DateFormField("date", "Date", true, false),
            new TimeFormField("startTime", "Start time", true, false),
            new SelectFormField("priority", "Priority", false, false, List.of("Low", "High")),
            new MultilineTextFormField("note", "Note", false));

    @Test
    void render_EmitsOneControlPerFieldKeyedByKey_NoNewlinesNoInlineHandlersNoSubmitControl() {
        String html = FormViewRenderer.render("Worklog", FIELDS, Map.of(), null);

        assertThat(html).doesNotContain("\n");
        assertThat(html).contains("data-k=\"description\"")
                .contains("data-k=\"date\"")
                .contains("data-k=\"startTime\"")
                .contains("<select class=\"pf-in\" data-k=\"priority\"")
                .contains("<textarea class=\"pf-in\" rows=\"3\" oninput=\"");
        // the form is just fields - the client's persistent SUBMIT button acts on it
        assertThat(html).doesNotContain("pf-submit").doesNotContain("<button").doesNotContain("onclick")
                .doesNotContain("<script");
        assertThat(html).contains("Description<span class=\"pf-req\">*</span>");
        assertThat(html).contains("Priority</label>");
    }

    // The output area turns a raw newline into <br>, which a textarea would show and save as text.
    @Test
    void render_MultilineValueKeepsItsLineBreaksAsReferences() {
        String html = FormViewRenderer.render("Contact", List.of(new MultilineTextFormField("note", "Note", false)),
                Map.of("note", "first line\nsecond <line>\r\nthird\rfourth"), null);

        assertThat(html).doesNotContain("\n").doesNotContain("\r")
                .contains(">first line&#10;second &lt;line&gt;&#10;third&#10;fourth</textarea>");
    }

    @Test
    void render_AMultilineBoxOpensAsTallAsItsText_WithinLimits() {
        assertThat(rowsFor("")).isEqualTo("3");
        assertThat(rowsFor("one\ntwo\r\nthree\n\nfive")).isEqualTo("5");
        assertThat(rowsFor("word ".repeat(60))).as("one long line, wrapped").isEqualTo("5");
        assertThat(rowsFor("price: 1\n".repeat(200))).isEqualTo("15");
    }

    private static String rowsFor(String text) {
        String html = FormViewRenderer.render("Prices", List.of(new MultilineTextFormField("prices", "Prices", true)), Map.of("prices", text), null);
        return html.replaceFirst(".*<textarea class=\"pf-in\" rows=\"(\\d+)\".*", "$1");
    }

    // A re-shown form (after a validation error) must not put a passcode back into the page.
    // An ad hoc form's keys come from the AI: one can't close the attribute and add markup.
    @Test
    void render_EscapesTheFieldKey() {
        String html = FormViewRenderer.render("Ad hoc",
                List.of(new TextFormField("x\" onfocus=\"alert(1)", "Name", true, false)), Map.of(), null);

        assertThat(html).contains("data-k=\"x&quot; onfocus=&quot;alert(1)\"").doesNotContain("onfocus=\"");
    }

    @Test
    void render_PasswordIsMaskedAndNeverPrefilled() {
        String html = FormViewRenderer.render("Diary",
                List.of(new PasswordFormField("passcode", "Passcode", true)), Map.of("passcode", "hunter2"), "Try again");

        assertThat(html).contains("<input class=\"pf-in\" type=\"password\" autocomplete=\"off\" data-k=\"passcode\" value=\"\">")
                .doesNotContain("hunter2");
    }

    // The button stays hidden until a client that can choose a file reveals it.
    @Test
    void render_FileIsATextBoxWithAHiddenBrowseButton() {
        String html = FormViewRenderer.render("Documents",
                List.of(new FileFormField("filePath", "File Path", true)), Map.of("filePath", "/home/a/b.txt"), null);

        assertThat(html).contains("<div class=\"pf-file\"><input class=\"pf-in\" type=\"text\" data-k=\"filePath\" value=\"/home/a/b.txt\">"
                + "<button type=\"button\" class=\"pf-browse\" hidden onclick=\"var p=window.pim.chooseFile();"
                + "if(p){this.previousElementSibling.value=p;}\">Browse...</button></div>");
    }

    @Test
    void render_DateAndTimeArePlainTextBoxesWithFormatHints() {
        String html = FormViewRenderer.render("Worklog", FIELDS, Map.of(), null);

        assertThat(html).contains(
                "<input class=\"pf-in\" type=\"text\" placeholder=\"YYYY-MM-DD\" autocomplete=\"off\" data-k=\"date\"");
        assertThat(html).contains(
                "<input class=\"pf-in\" type=\"text\" placeholder=\"HH:mm\" autocomplete=\"off\" data-k=\"startTime\"");
    }

    @Test
    void render_TextFieldWithSuggestions_BecomesAnEditableCombobox_OneFieldOneDataKey() {
        String html = FormViewRenderer.render("Worklog", FIELDS, Map.of(),
                Map.of("description", List.of("Parser refactor", "Standup", "")), null);

        // one field: the text box, plus a ▾ button and a hidden recent-values list
        assertThat(html).contains("<div class=\"pf-combo\"><input class=\"pf-in\" type=\"text\" autocomplete=\"off\" data-k=\"description\" value=\"\">"
                + "<button type=\"button\" class=\"pf-combo-btn\" tabindex=\"-1\">&#9662;</button>"
                + "<div class=\"pf-combo-list\" hidden>"
                + "<div class=\"pf-combo-opt\" data-v=\"Parser refactor\">Parser refactor</div>"
                + "<div class=\"pf-combo-opt\" data-v=\"Standup\">Standup</div></div></div>");
        // exactly one control carries data-k="description"
        assertThat(html.split("data-k=\"description\"", -1)).hasSize(2);
        // wired via a delegated listener, not an inline handler; no <datalist>
        assertThat(html).contains("<script>").contains("addEventListener").doesNotContain("onclick").doesNotContain("<datalist");
    }

    @Test
    void render_EmptySuggestionList_StaysAPlainTextBox_NoComboNoScript() {
        String html = FormViewRenderer.render("Worklog", FIELDS, Map.of(),
                Map.of("description", List.of()), null);
        assertThat(html).doesNotContain("pf-combo").doesNotContain("<script");
    }

    @Test
    void render_PrefillsValues_AndSelectsMatchingOption() {
        String html = FormViewRenderer.render("Worklog", FIELDS,
                Map.of("description", "Fixed the API", "date", "2026-08-31", "priority", "High"),
                "Start time is required");

        assertThat(html).contains("value=\"Fixed the API\"");
        assertThat(html).contains("data-k=\"date\" value=\"2026-08-31\"");
        assertThat(html).contains("<option value=\"High\" selected>High</option>");
        assertThat(html).contains("<option value=\"Low\">Low</option>");
        assertThat(html).contains("<div class=\"pf-error\">Start time is required</div>");
    }

    // A client shows a FormRejected's error in place, so the slot is there even with no error.
    @Test
    void withNoError_theErrorSlotIsThereButHidden() {
        String html = FormViewRenderer.render("Author", List.of(new TextFormField("heading", "Chapter title", true, false)),
                Map.of(), null);

        assertThat(html).contains("<div class=\"pf-error\" hidden></div>");
    }

    @Test
    void render_EscapesFieldDerivedText() {
        List<FormField> nasty = List.of(new TextFormField("x", "A <b> & \"q\"", false, false));

        String html = FormViewRenderer.render("T", nasty, Map.of("x", "<script>alert(1)"), null);

        assertThat(html).contains("A &lt;b&gt; &amp; &quot;q&quot;");
        assertThat(html).contains("value=\"&lt;script&gt;alert(1)\"");
        assertThat(html).doesNotContain("<script>alert(1)");
    }
}
