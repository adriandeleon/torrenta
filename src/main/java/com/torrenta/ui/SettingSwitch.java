package com.torrenta.ui;

import javafx.scene.AccessibleRole;
import javafx.scene.control.CheckBox;

/**
 * A setting's on/off control, drawn as a switch (KBD-18, Pauta 6.2.0): it takes the focus, Space
 * flips it, and a screen reader hears a toggle button that is on or off. A {@link CheckBox}
 * underneath, so it keeps the check box's keyboard handling and its {@code selected} property, which
 * every row's listener and the window's {@code reload()} use; app.css draws its box as a track and
 * its mark as the thumb ({@code .setting-switch}). A list of choices (a schedule's days) stays a
 * row of check boxes.
 */
public final class SettingSwitch extends CheckBox {

    public SettingSwitch() {
        getStyleClass().add("setting-switch");
        setAccessibleRole(AccessibleRole.TOGGLE_BUTTON);
    }
}
