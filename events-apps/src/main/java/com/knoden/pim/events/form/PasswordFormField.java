package com.knoden.pim.events.form;

/**
 * A secret, such as a passcode: renders as a masked box, never pre-filled, so the value isn't shown
 * on screen or echoed into the conversation the way a typed command would be.
 */
public final class PasswordFormField extends AbstractFormField {

    public PasswordFormField(String key, String label, boolean required) {
        super(key, label, required, false);
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitPassword(this);
    }
}
