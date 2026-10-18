package com.knoden.pim.events.form;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Covers {@link AbstractFormField#validate}'s shared required/blank/split behavior once per
 * concrete leaf's own single-value format rule, plus the multi-value split-and-validate-each-token
 * path (see {@link #emailField_MultiValue_ValidatesEveryToken}).
 */
class FormFieldValidationTest {

    @Test
    void textField_RequiredAndBlank_ReturnsErrorNamingTheLabel() {
        TextFormField field = new TextFormField("name", "Name", true, false);

        assertThat(field.validate(null)).isEqualTo("Name is required");
        assertThat(field.validate("")).isEqualTo("Name is required");
        assertThat(field.validate("  ")).isEqualTo("Name is required");
        assertThat(field.validate("Jane")).isNull();
    }

    @Test
    void textField_OptionalAndBlank_IsValid() {
        TextFormField field = new TextFormField("notes", "Notes", false, false);

        assertThat(field.validate(null)).isNull();
        assertThat(field.validate("")).isNull();
    }

    @Test
    void numberField_RejectsNonNumericValue() {
        NumberFormField field = new NumberFormField("age", "Age", false, false);

        assertThat(field.validate("42")).isNull();
        assertThat(field.validate("abc")).isEqualTo("Age must be a number");
    }

    @Test
    void dateField_RejectsUnparsableDate() {
        DateFormField field = new DateFormField("dueDate", "Due Date", false, false);

        assertThat(field.validate("2026-08-21")).isNull();
        assertThat(field.validate("not-a-date")).isEqualTo("Due Date must be a valid date");
    }

    @Test
    void timeField_RejectsUnparsableTime() {
        TimeFormField field = new TimeFormField("startTime", "Start time", true, false);

        assertThat(field.validate("14:30")).isNull();
        assertThat(field.validate("09:00:00")).isNull();
        assertThat(field.validate("25:00")).isEqualTo("Start time must be a valid time (HH:mm)");
        assertThat(field.validate("lunch")).isEqualTo("Start time must be a valid time (HH:mm)");
        assertThat(field.validate("")).isEqualTo("Start time is required");
    }

    @Test
    void dateTimeField_TakesIsoOrASpaceBetweenDateAndTime() {
        DateTimeFormField field = new DateTimeFormField("start", "Start", true, false);

        assertThat(field.validate("2026-10-27T14:30")).isNull();
        assertThat(field.validate("2026-10-27 14:30")).isNull();
        assertThat(field.validate("2026-10-27")).isEqualTo("Start must be a valid date and time (YYYY-MM-DD HH:mm)");
        assertThat(field.validate("next Tuesday")).isEqualTo("Start must be a valid date and time (YYYY-MM-DD HH:mm)");
        assertThat(DateTimeFormField.parse(" 2026-10-27 14:30 ")).isEqualTo(java.time.LocalDateTime.of(2026, 10, 27, 14, 30));
    }

    @Test
    void emailField_RejectsMalformedAddress() {
        EmailFormField field = new EmailFormField("email", "Email", false, false);

        assertThat(field.validate("a@b.com")).isNull();
        assertThat(field.validate("not-an-email")).isEqualTo("Email must be a valid email");
    }

    @Test
    void phoneField_RejectsNonPhoneValue() {
        PhoneFormField field = new PhoneFormField("phone", "Phone", false, false);

        assertThat(field.validate("555-1234")).isNull();
        assertThat(field.validate("abc")).isEqualTo("Phone must be a valid phone number");
    }

    @Test
    void selectField_RejectsValueNotInOptions() {
        SelectFormField field = new SelectFormField("priority", "Priority", false, false,
                List.of("Low", "Medium", "High"));

        assertThat(field.validate("Medium")).isNull();
        assertThat(field.validate("Urgent")).isEqualTo("Priority must be one of the available options");
    }

    @Test
    void emailField_MultiValue_ValidatesEveryToken() {
        EmailFormField field = new EmailFormField("emails", "Email(s)", false, true);

        assertThat(field.validate("a@b.com, c@d.com")).isNull();
        assertThat(field.validate("a@b.com, bad")).isEqualTo("Email(s) must be a valid email");
    }

    @Test
    void firstError_isTheFirstFieldThatRefusesItsValue_aMissingKeyCountingAsBlank() {
        List<FormField> fields = List.of(new TextFormField("heading", "Chapter title", true, false),
                new DateFormField("on", "Date", true, false));

        assertThat(FormField.firstError(fields, java.util.Map.of("on", "2026-10-17"))).isEqualTo("Chapter title is required");
        assertThat(FormField.firstError(fields, java.util.Map.of("heading", "The Walk", "on", "soon"))).isNotNull();
        assertThat(FormField.firstError(fields, java.util.Map.of("heading", "The Walk", "on", "2026-10-17"))).isNull();
    }
}
