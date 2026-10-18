package com.knoden.pim.events.form;

/**
 * Rendering contract for {@link FormField}, implemented once by a UI module (e.g. {@code :ui}'s
 * JavaFX renderer) without {@code events} ever needing to know a UI toolkit exists. One method per
 * concrete leaf type - adding a leaf to {@link AbstractFormField}'s {@code permits} clause
 * without adding the matching method here fails to compile, so it's impossible to add a form
 * primitive and forget to teach a renderer how to draw it.
 */
public interface FormFieldVisitor<R> {
    R visitText(TextFormField field);
    R visitMultilineText(MultilineTextFormField field);
    R visitNumber(NumberFormField field);
    R visitDate(DateFormField field);
    R visitTime(TimeFormField field);
    R visitDateTime(DateTimeFormField field);
    R visitEmail(EmailFormField field);
    R visitPhone(PhoneFormField field);
    R visitSelect(SelectFormField field);
    R visitPassword(PasswordFormField field);
    R visitFile(FileFormField field);
}
