package com.knoden.pim.events.form;

import com.knoden.pim.events.data.FormRequest;
import com.knoden.pim.events.view.FormViewRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A model's form request, made safe: the spellings models use, and the ones nobody may use. */
class AdHocFormsTest {

    private static FormRequest.Field field(String name, String type) {
        return new FormRequest.Field(name, name + "?", type, false, List.of(), null);
    }

    @Test
    void eachTypeBecomesItsField_andTheSpellingsModelsUseAreUnderstood() {
        List<FormField> fields = AdHocForms.fields(new FormRequest("t", List.of(
                field("a", "text"), field("b", "multiline"), field("c", "textarea"), field("d", "number"),
                field("e", "date"), field("f", "time"), field("g", "datetime"), field("h", "Datetime-Local"),
                field("i", "email"), field("j", "phone"))));

        assertThat(fields).extracting(f -> f.getClass().getSimpleName()).containsExactly(
                "TextFormField", "MultilineTextFormField", "MultilineTextFormField", "NumberFormField",
                "DateFormField", "TimeFormField", "DateTimeFormField", "DateTimeFormField",
                "EmailFormField", "PhoneFormField");
    }

    // A request can never make a field that takes a secret or a file from the user's disk.
    @Test
    void anUnknownType_passwordAndFileIncluded_isPlainText() {
        List<FormField> fields = AdHocForms.fields(new FormRequest("t", List.of(
                field("a", "password"), field("b", "file"), field("c", "colour"), field("d", null))));

        assertThat(fields).allMatch(f -> f instanceof TextFormField);
    }

    @Test
    void aSelectNeedsTwoChoices_elseItIsPlainText() {
        List<FormField> fields = AdHocForms.fields(new FormRequest("t", List.of(
                new FormRequest.Field("size", "Size", "select", true, List.of("S", "M", " "), null),
                new FormRequest.Field("colour", "Colour", "select", true, List.of("Red"), null))));

        assertThat(fields.getFirst()).isInstanceOfSatisfying(SelectFormField.class,
                select -> assertThat(select.options()).containsExactly("S", "M"));
        assertThat(fields.get(1)).isInstanceOf(TextFormField.class);
    }

    // Keys go into the page unescaped, so a model's name is cut down to safe characters; a name
    // that comes out empty or taken gets a numbered one.
    @Test
    void keysAreSafeAndUnique() {
        List<FormField> fields = AdHocForms.fields(new FormRequest("t", List.of(
                field("start\"><script>", "text"), field("start", "text"), field("<>", "text"), field("field3", "text"))));

        assertThat(fields).extracting(FormField::key).containsExactly("startscript", "start", "field3", "field4");
    }

    @Test
    void aFieldWithNoLabelIsLabelledByItsName() {
        FormField only = AdHocForms.fields(new FormRequest("t",
                List.of(new FormRequest.Field("budget", " ", "number", true, null, null)))).getFirst();

        assertThat(only.label()).isEqualTo("budget");
        assertThat(only.required()).isTrue();
    }

    @Test
    void whatTheUserAlreadySaidPrefillsTheForm_andTheAnswersReadAsATurn() {
        FormRequest request = new FormRequest("New meeting", List.of(
                new FormRequest.Field("title", "What is it?", "text", true, List.of(), "Dentist"),
                new FormRequest.Field("start", "When?", "datetime", true, List.of(), null),
                new FormRequest.Field("notes", "Anything else?", "multiline", false, List.of(), " ")));
        List<FormField> fields = AdHocForms.fields(request);

        assertThat(AdHocForms.values(request)).isEqualTo(Map.of("title", "Dentist"));
        assertThat(AdHocForms.answers(fields, Map.of("title", "Dentist ", "start", "2026-10-27 14:30", "notes", "")))
                .isEqualTo("What is it?: Dentist\nWhen?: 2026-10-27 14:30");
    }

    // The renderer escapes everything the model wrote that reaches the page.
    @Test
    void theModelsWordsAreEscapedOnThePage() {
        FormRequest request = new FormRequest("<b>Trip</b>", List.of(
                new FormRequest.Field("where", "Where <i>to</i>?", "text", false, List.of(), "\"Lisbon\"")));

        String html = FormViewRenderer.render(request.title(), AdHocForms.fields(request), AdHocForms.values(request), null);

        assertThat(html).doesNotContain("<b>", "<i>", "\"Lisbon\"").contains("&lt;b&gt;Trip", "data-k=\"where\"");
    }
}
