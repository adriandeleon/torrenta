package com.torrenta.ui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

import javafx.css.PseudoClass;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;

/**
 * A Settings text field's commit (SET-04, Pauta 6.2.0): what is typed is written on Enter (a
 * one-line field) or when the field loses the focus, never on each keystroke; a value that fails
 * its check is marked {@code :invalid} and not written, and the mark goes as soon as the text reads
 * again. Text the window sets itself, with the field not focused (a Browse… button, a reload), is
 * written at once, as a typed value would be at Enter.
 */
final class TextCommit {

    static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

    private TextCommit() {}

    /** Commits {@code field}'s text through {@code commit} when it should, every text accepted. */
    static void onEnterOrBlur(TextInputControl field, BooleanSupplier loading, Consumer<String> commit) {
        onEnterOrBlur(field, loading, text -> true, commit);
    }

    /**
     * As {@link #onEnterOrBlur(TextInputControl, BooleanSupplier, Consumer)}, a text that {@code
     * valid} refuses marked and left unwritten.
     */
    static void onEnterOrBlur(
            TextInputControl field, BooleanSupplier loading, Predicate<String> valid, Consumer<String> commit) {
        boolean[] pending = {false};
        Runnable apply = () -> {
            pending[0] = false;
            String text = field.getText() == null ? "" : field.getText();
            boolean ok = valid.test(text);
            field.pseudoClassStateChanged(INVALID, !ok);
            if (ok) commit.accept(text);
        };
        field.textProperty().addListener((o, was, now) -> {
            if (loading.getAsBoolean()) {
                field.pseudoClassStateChanged(INVALID, false);
                return;
            }
            if (!field.isFocused()) {
                apply.run(); // set by the window, not typed
                return;
            }
            pending[0] = true;
            // Typing back to a good value takes the mark off at once; a bad one is marked at commit.
            if (valid.test(now == null ? "" : now)) field.pseudoClassStateChanged(INVALID, false);
        });
        if (field instanceof TextField line) {
            javafx.event.EventHandler<javafx.event.ActionEvent> before = line.getOnAction();
            line.setOnAction(e -> {
                apply.run();
                if (before != null) before.handle(e);
            });
        }
        field.focusedProperty().addListener((o, was, now) -> {
            if (!now && pending[0]) apply.run();
        });
    }
}
