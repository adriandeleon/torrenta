package com.torrenta.ui;

import javafx.scene.control.ButtonBar;
import javafx.scene.control.DialogPane;

/**
 * The one door every JavaFX {@code Alert} and {@code Dialog} goes through (WIN-04): the interface font
 * and the app's stylesheet, and
 * one button order on every OS with Cancel to the left of every action (WIN-11, Pauta 6.2.0).
 * JavaFX's own default orders a {@code ButtonBar} by the OS, which put Remove left of Cancel on
 * Windows and right of it elsewhere. The dialogs built as stages lay out their footers the same way
 * by hand.
 */
public final class DialogPanes {

    /**
     * Help on the left, then the gap, then Cancel before every action ({@code C} before {@code U Y N
     * B X I A O}): the app template's order.
     */
    public static final String BUTTON_ORDER = "L_HE+CUYNBXIAO_R";

    private DialogPanes() {}

    /** Styles {@code pane} and fixes its button order; returns it. Call before the dialog shows. */
    public static DialogPane styled(DialogPane pane) {
        Fonts.installUiFont(pane);
        // The app's own sheet too (WIN-04, Pauta 6.2.0): a dialog is a scene of its own and inherits
        // none of the window's, so its buttons, fields and text would otherwise be the theme's alone.
        String app = UiZoom.sheet("app.css");
        if (!pane.getStylesheets().contains(app)) pane.getStylesheets().add(app);
        if (pane.lookup(".button-bar") instanceof ButtonBar bar) bar.setButtonOrder(BUTTON_ORDER);
        return pane;
    }
}
