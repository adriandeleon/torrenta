package com.torrenta.ui;

import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;

import org.jspecify.annotations.Nullable;

/**
 * A row of nodes that is pressed as one (ACC-02, Pauta 6.2.0): a remedy on the diagnosis card, an
 * entry of the view strip. A button to a screen reader, named by its text, pressed through {@code
 * FIRE} as a click with the primary button does.
 */
final class ActionBox extends HBox {

    private Runnable action = () -> {};

    ActionBox(Node... children) {
        super(children);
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

    /** What a press runs: the test's. */
    void press() {
        executeAccessibleAction(AccessibleAction.FIRE);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
        if (action == AccessibleAction.FIRE) this.action.run();
        else super.executeAccessibleAction(action, parameters);
    }
}
