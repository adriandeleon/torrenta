package com.torrenta.ui;

import javafx.scene.control.Tooltip;
import javafx.util.Duration;

/**
 * Every tooltip the app makes (TBAR-14, Pauta 6.2.0): shown after one delay, 400 ms, set here and
 * nowhere else. JavaFX's own second reads as no tooltip at all on a row of icons. {@code
 * TooltipsTest} keeps {@code new Tooltip} out of every other class.
 */
final class Tooltips {

    /** How long the pointer rests on a control before its tooltip shows. */
    static final Duration DELAY = Duration.millis(400);

    private Tooltips() {}

    /** A tooltip with no text yet: the caller sets it as it changes. */
    static Tooltip of() {
        Tooltip tip = new Tooltip();
        tip.setShowDelay(DELAY);
        return tip;
    }

    /** A tooltip saying {@code text}. */
    static Tooltip of(String text) {
        Tooltip tip = of();
        tip.setText(text);
        return tip;
    }
}
