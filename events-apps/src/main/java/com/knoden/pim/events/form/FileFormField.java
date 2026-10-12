package com.knoden.pim.events.form;

/**
 * A file on the user's machine, as its path: a text box the user can type into, with a Browse
 * button where the client can open its own file chooser. The raw value is the path as typed or
 * chosen; whether it exists is for the app that reads it, which may run on another machine.
 */
public final class FileFormField extends AbstractFormField {

    public FileFormField(String key, String label, boolean required) {
        super(key, label, required, false);
    }

    @Override
    public <R> R accept(FormFieldVisitor<R> visitor) {
        return visitor.visitFile(this);
    }
}
