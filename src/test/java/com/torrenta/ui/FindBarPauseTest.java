package com.torrenta.ui;

import javafx.stage.Stage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The find bar's search after a real typing pause, off the FX thread (FIND-02). */
@FxTest
class FindBarPauseTest {

    @Test
    void aQueryTypedIsSearchedOnceTypingPauses() {
        DebugLog.note("a pause line");
        DebugLogWindow window = Fx.call(() -> {
            DebugLogWindow w = new DebugLogWindow(new Stage(), () -> {});
            w.show();
            w.findBar().openOrNext();
            w.findBar().field().setText("pause line");
            return w;
        });
        FindBar bar = window.findBar();
        assertTrue(Fx.call(bar::searching), "the search waits for the typing pause");
        Fx.waitUntil("the count", () -> !Fx.call(bar::countText).isEmpty());
        assertTrue(Fx.call(bar::countText).matches("\\d+ of \\d+"), Fx.call(bar::countText));
    }
}
