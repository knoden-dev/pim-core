package com.knoden.pim.events.view;

import com.knoden.pim.events.form.DateFormField;
import com.knoden.pim.events.form.DateTimeFormField;
import com.knoden.pim.events.form.EmailFormField;
import com.knoden.pim.events.form.FileFormField;
import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.form.FormFieldVisitor;
import com.knoden.pim.events.form.MultilineTextFormField;
import com.knoden.pim.events.form.NumberFormField;
import com.knoden.pim.events.form.PasswordFormField;
import com.knoden.pim.events.form.PhoneFormField;
import com.knoden.pim.events.form.SelectFormField;
import com.knoden.pim.events.form.TextFormField;
import com.knoden.pim.events.form.TimeFormField;

import java.util.List;
import java.util.Map;

/**
 * Renders a module's structured-capture {@link FormField} list as an HTML/CSS fragment for the
 * output area - the same surface Calendar's grid uses ({@code JavaFxUiService#replaceViewContent ->
 * ModernHudView} loads it raw into a WebView, no sanitization downstream). This is the
 * <b>in-output-area</b> form: it renders only the fields (labels + inputs + an optional error
 * banner), no submit control of its own. It is shipped as a {@code UiMessage.FormView}, and the
 * client's own persistent SUBMIT / CLEAR buttons act on it - the omni text box is disabled while
 * it's shown ("the form is the input, the buttons correspond to it"). Contrast the blocking modal
 * {@code ModernHudView#openStructuredFormDialog}, still used for a mid-session "Add ..." trigger;
 * both drive the same {@code ContextHandler#buildFormSaveMessage(Map)}.
 * <p>
 * Emitted on a single logical line (no {@code \n}): the output area does
 * {@code content.replace("\n", "<br>")}, so a raw newline would corrupt the markup. Every
 * field-derived string is escaped via {@link OutputAreaHtml#escape} since nothing downstream will.
 * <p>
 * Each control carries {@code class="pf-in"} and {@code data-k="<fieldKey>"} - the client's SUBMIT
 * handler reads every {@code .pf-in} value keyed by its {@code data-k} straight out of the DOM
 * (via {@code WebEngine#executeScript}) into the {@code Map<String,String>} that
 * {@code buildFormSaveMessage} consumes. Keys are escaped too: most are an app's own literals, but
 * an ad hoc form's come from the AI (apps-runtime's AdHocForms cleans them, and this doesn't rely on it).
 */
public final class FormViewRenderer {

    /**
     * One-line (no {@code \n} - the output area turns newlines into {@code <br>}) pure-DOM editable
     * combobox behind a text field's {@code &#9662;} button: a delegated {@code document} click
     * listener that toggles the {@code .pf-combo-list} and, on an option click, writes it into the
     * sibling {@code .pf-in}. No {@code window.pim} bridge (it only touches the input), no library,
     * and purely additive - the field is still a plain text box you can type into if the script
     * never runs. Appended once per form that has any suggestions (a fresh document each render,
     * so no listener stacking).
     */
    private static final String COMBO_JS = "<script>(function(){"
            + "function shut(){var a=document.querySelectorAll(\".pf-combo-list\");"
            + "for(var i=0;i<a.length;i++){a[i].hidden=true;}}"
            + "document.addEventListener(\"click\",function(e){var t=e.target;"
            + "if(t.classList.contains(\"pf-combo-btn\")){var l=t.parentNode.querySelector(\".pf-combo-list\");"
            + "var wasHidden=l.hidden;shut();l.hidden=!wasHidden;e.stopPropagation();return;}"
            + "if(t.classList.contains(\"pf-combo-opt\")){var c=t.parentNode.parentNode;"
            + "c.querySelector(\".pf-in\").value=t.getAttribute(\"data-v\");t.parentNode.hidden=true;return;}"
            + "shut();});})();</script>";

    private FormViewRenderer() {}

    /** Overload for a form with no per-field suggestions. */
    public static String render(String panelTitle, List<FormField> fields,
                                Map<String, String> values, String error) {
        return render(panelTitle, fields, values, Map.of(), error);
    }

    /**
     * @param panelTitle  app name, shown in the form's own title bar (e.g. "Worklog")
     * @param fields      the form's fields, rendered in order
     * @param values      pre-fill values keyed by {@link FormField#key()} - {@code Map.of()} for a
     *                    fresh form, the just-submitted values when re-rendering after a validation
     *                    error so the user doesn't lose their input
     * @param suggestions optional recent values keyed by {@link FormField#key()} - a text field
     *                    with a non-empty list becomes an editable combobox (one field: type into
     *                    it, or click {@code &#9662;} and pick a recent value - see {@link #COMBO_JS}).
     *                    Ignored for non-text field types.
     * @param error       a validation message to show above the fields, or null/blank for none
     */
    public static String render(String panelTitle, List<FormField> fields, Map<String, String> values,
                                Map<String, List<String>> suggestions, String error) {
        Map<String, String> prefill = values == null ? Map.of() : values;
        Map<String, List<String>> hints = suggestions == null ? Map.of() : suggestions;
        HtmlControl control = new HtmlControl();

        StringBuilder html = new StringBuilder();
        html.append("<div class=\"pf\">");
        html.append("<div class=\"pf-bar\"><span class=\"pf-bar-title\">")
                .append(OutputAreaHtml.escape(panelTitle)).append("</span></div>");

        // Always present, hidden when empty: a client shows a FormRejected's error here in place.
        boolean hasError = error != null && !error.isBlank();
        html.append("<div class=\"pf-error\"").append(hasError ? "" : " hidden").append(">")
                .append(hasError ? OutputAreaHtml.escape(error) : "").append("</div>");

        boolean anySuggestions = false;
        for (FormField field : fields) {
            html.append("<div class=\"pf-row\"><label class=\"pf-label\">")
                    .append(OutputAreaHtml.escape(field.label()));
            if (field.required()) {
                html.append("<span class=\"pf-req\">*</span>");
            }
            html.append("</label>");
            control.value = prefill.getOrDefault(field.key(), "");
            control.suggestions = hints.getOrDefault(field.key(), List.of());
            anySuggestions |= !control.suggestions.isEmpty();
            html.append(field.accept(control));
            html.append("</div>");
        }
        if (anySuggestions) {
            html.append(COMBO_JS);
        }

        html.append("</div>");
        return html.toString();
    }

    /**
     * One {@code visitX} per concrete {@link FormField} leaf (double dispatch - {@code events}
     * never does instanceof on a field type). Each builds the matching HTML control, tagged
     * {@code class="pf-in" data-k="<key>"} so the client's submit handler can collect it.
     * {@link #value} is the pre-fill for the field currently being rendered, set by {@link #render}
     * right before {@code accept}.
     */
    private static final class HtmlControl implements FormFieldVisitor<String> {

        private static final int ROWS_MIN = 3;
        private static final int ROWS_MAX = 15;
        /** About what fits on one line of the box at its usual width. */
        private static final int ROW_CHARACTERS = 65;
        /** Adds rows until the text fits; never takes any away, so the page doesn't jump while typing. */
        private static final String GROW = "while(this.rows&lt;" + ROWS_MAX + "&amp;&amp;this.scrollHeight&gt;this.clientHeight)this.rows++";

        private String value = "";
        private List<String> suggestions = List.of();

        @Override public String visitText(TextFormField field) { return input("text", field, null); }
        @Override public String visitNumber(NumberFormField field) { return input("number", field, null); }
        @Override public String visitEmail(EmailFormField field) { return input("email", field, null); }
        @Override public String visitPhone(PhoneFormField field) { return input("tel", field, null); }

        /** Masked and never pre-filled: a re-shown form (after a validation error) doesn't put
         * the secret back into the page. */
        @Override
        public String visitPassword(PasswordFormField field) {
            return "<input class=\"pf-in\" type=\"password\" autocomplete=\"off\" data-k=\"" + OutputAreaHtml.escape(field.key()) + "\" value=\"\">";
        }

        /**
         * The path in a plain text box, then a Browse button that starts {@code hidden}: a client
         * that can choose a file reveals it and answers {@code window.pim.chooseFile()} with the
         * chosen path, or nothing when cancelled. Not {@code type="file"}: a page never sees the
         * chosen file's real path, and the app needs the path. The script names no field; it fills
         * the box just before the button.
         */
        @Override
        public String visitFile(FileFormField field) {
            return "<div class=\"pf-file\">" + input("text", field, null)
                    + "<button type=\"button\" class=\"pf-browse\" hidden onclick=\"var p=window.pim.chooseFile();"
                    + "if(p){this.previousElementSibling.value=p;}\">Browse...</button></div>";
        }

        /** Plain text box with a format hint - {@code type="date"} renders no usable picker in the
         * JavaFX WebView, and for the apps using this (Worklog) the field arrives pre-filled with
         * today, so a near-date is a one-character edit. */
        @Override public String visitDate(DateFormField field) { return input("text", field, "YYYY-MM-DD"); }

        /** Plain text box with a format hint, same reasoning as {@link #visitDate}. */
        @Override public String visitTime(TimeFormField field) { return input("text", field, "HH:mm"); }

        /** Plain text box with a format hint, same reasoning as {@link #visitDate}. */
        @Override public String visitDateTime(DateTimeFormField field) { return input("text", field, "YYYY-MM-DD HH:mm"); }

        /** The value's line breaks go in as {@code &#10;}: the output area turns a raw newline into
         * {@code <br>}, which inside a textarea is shown, and saved, as literal text.
         * The box opens as tall as its text, within limits, and grows as more is typed; where a
         * client blocks inline scripts it only scrolls. */
        @Override
        public String visitMultilineText(MultilineTextFormField field) {
            return "<textarea class=\"pf-in\" rows=\"" + rows(value) + "\" oninput=\"" + GROW + "\" data-k=\"" + OutputAreaHtml.escape(field.key()) + "\">"
                    + lineBreaksAsReferences(OutputAreaHtml.escape(value)) + "</textarea>";
        }

        @Override
        public String visitSelect(SelectFormField field) {
            StringBuilder sb = new StringBuilder("<select class=\"pf-in\" data-k=\"").append(OutputAreaHtml.escape(field.key())).append("\">");
            sb.append("<option value=\"\"></option>");
            for (String option : field.options()) {
                sb.append("<option value=\"").append(OutputAreaHtml.escape(option)).append("\"")
                        .append(option.equals(value) ? " selected" : "").append(">")
                        .append(OutputAreaHtml.escape(option)).append("</option>");
            }
            return sb.append("</select>").toString();
        }

        private String input(String type, FormField field, String placeholder) {
            String ph = placeholder == null ? "" : " placeholder=\"" + placeholder + "\"";
            String auto = (placeholder != null || !suggestions.isEmpty()) ? " autocomplete=\"off\"" : "";
            String inputTag = "<input class=\"pf-in\" type=\"" + type + "\"" + ph + auto
                    + " data-k=\"" + OutputAreaHtml.escape(field.key()) + "\" value=\"" + OutputAreaHtml.escape(value) + "\">";
            if (suggestions.isEmpty()) {
                return inputTag;
            }
            // One field, editable-combobox behaviour: the text box above, plus a ▾ button that
            // opens .pf-combo-list; picking an option writes it into the same box (see COMBO_JS).
            StringBuilder sb = new StringBuilder("<div class=\"pf-combo\">").append(inputTag)
                    .append("<button type=\"button\" class=\"pf-combo-btn\" tabindex=\"-1\">&#9662;</button>")
                    .append("<div class=\"pf-combo-list\" hidden>");
            for (String option : suggestions) {
                if (option == null || option.isBlank()) continue;
                String safe = OutputAreaHtml.escape(option);
                sb.append("<div class=\"pf-combo-opt\" data-v=\"").append(safe).append("\">").append(safe).append("</div>");
            }
            return sb.append("</div></div>").toString();
        }

        /** The lines the text takes, long ones wrapped, from {@link #ROWS_MIN} to {@link #ROWS_MAX}. */
        private static int rows(String text) {
            int lines = text.lines().mapToInt(line -> Math.max(1, Math.ceilDiv(line.length(), ROW_CHARACTERS))).sum();
            return Math.clamp(lines, ROWS_MIN, ROWS_MAX);
        }

        private static String lineBreaksAsReferences(String html) {
            return html.replace("\r\n", "&#10;").replace("\r", "&#10;").replace("\n", "&#10;");
        }
    }
}
