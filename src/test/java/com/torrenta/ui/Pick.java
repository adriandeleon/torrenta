package com.torrenta.ui;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/** Drives the window's picker as a person would: waits for it, types, presses a key. */
final class Pick {

    private Pick() {}

    /** The picker showing, waited for. */
    static Picker<?> await(WindowFixture f) {
        Fx.waitUntil("a picker", () -> f.window.pickerForTest() != null);
        Picker<?> picker = Fx.call(f.window::pickerForTest);
        if (picker == null) throw new AssertionError("no picker");
        return picker;
    }

    /** Types {@code text} into the showing picker's field and presses Enter. */
    static void choose(WindowFixture f, String text) {
        Picker<?> picker = await(f);
        Fx.run(() -> picker.typeForTest(text));
        press(picker, KeyCode.ENTER);
    }

    /** Presses Enter on the row selected as the picker opened. */
    static void chooseSelected(WindowFixture f) {
        press(await(f), KeyCode.ENTER);
    }

    static void press(Picker<?> picker, KeyCode code) {
        Fx.run(() -> picker.keyForTest(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
        Fx.pulse();
    }
}
