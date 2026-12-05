package com.torrenta.ui;

import java.util.function.BooleanSupplier;

import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import org.jspecify.annotations.Nullable;

/**
 * A label that is pressed (ACC-02, Pauta 6.2.0): a status-bar entry that opens something, a key on
 * the welcome, a filter chip. It says it is a button, or a toggle button with its state, and a
 * screen reader presses it through {@code FIRE} as a click with the primary button does.
 */
final class ActionLabel extends Label {

    private Runnable action = () -> {};
    private @Nullable BooleanSupplier selected;

    ActionLabel() {
        this("");
    }

    ActionLabel(String text) {
        super(text);
        setAccessibleRole(AccessibleRole.BUTTON);
    }

    /** What a press does, by the mouse's primary button or a screen reader's {@code FIRE}. */
    void setAction(Runnable action) {
        this.action = action;
        // A handler handed no event (a test's, a synthetic press) counts as the primary button.
        setOnMouseClicked(e -> {
            @Nullable MouseEvent event = e;
            if (event == null || event.getButton() == MouseButton.PRIMARY) action.run();
        });
    }

    /** A switch: a toggle button whose state {@code selected} answers; call {@link #stateChanged} as it moves. */
    void setToggle(BooleanSupplier selected) {
        this.selected = selected;
        setAccessibleRole(AccessibleRole.TOGGLE_BUTTON);
    }

    /** Tells a screen reader the switch moved. */
    void stateChanged() {
        notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }

    /** What a press runs: the test's. */
    void press() {
        executeAccessibleAction(AccessibleAction.FIRE);
    }

    @Override
    public @Nullable Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        BooleanSupplier on = selected;
        if (attribute == AccessibleAttribute.SELECTED && on != null) return on.getAsBoolean();
        return super.queryAccessibleAttribute(attribute, parameters);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
        if (action == AccessibleAction.FIRE) this.action.run();
        else super.executeAccessibleAction(action, parameters);
    }
}
