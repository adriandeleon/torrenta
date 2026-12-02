package com.torrenta.ui;

import javafx.event.Event;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import com.torrenta.engine.EngineEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Debug Log's find bar (FIND-01, -02, -05, -06, -07, -10) and the filter fields over the logs shown
 * as lists, the Event Log window's and the Log tab's (FIND-03, -14).
 */
@FxTest
class FindBarTest {

    @BeforeEach
    void noTypingPause() {
        Debounce.immediate = true;
    }

    @AfterEach
    void typingPause() {
        Debounce.immediate = false;
    }

    private static void press(javafx.scene.Node target, KeyCode code, boolean shift) {
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, false, false, false));
    }

    @Test
    void theDebugLogsBarSearchesAsYouTypeStepsBothWaysAndCloses() {
        DebugLog.note("alpha one");
        DebugLog.note("beta");
        DebugLog.note("Alpha two");
        DebugLogWindow window = Fx.call(() -> {
            DebugLogWindow w = new DebugLogWindow(new Stage(), () -> {});
            w.show();
            return w;
        });
        FindBar bar = window.findBar();
        assertFalse(Fx.call(bar::isOpen));
        // Shortcut+F opens it: a node of the Debug Log's own scene, never a popup or a stage (FIND-01).
        Fx.run(bar::openOrNext);
        assertTrue(Fx.call(bar::isOpen));
        assertSame(window.scene(), Fx.call(bar::getScene));
        assertSame(bar.field(), Fx.call(() -> window.scene().getFocusOwner()));

        // As it is typed, with a count (FIND-02); the case is aside until asked for.
        Fx.run(() -> bar.field().setText("alpha"));
        Fx.waitUntil("the search", () -> !Fx.call(bar::searching));
        String count = Fx.call(bar::countText);
        assertTrue(count.matches("\\d+ of \\d+"), count);
        int total = Integer.parseInt(count.replaceAll(".* of ", ""));
        assertTrue(total >= 2, count);
        assertEquals("alpha", Fx.call(window::selectedText).toLowerCase(java.util.Locale.ROOT));

        // Enter forward and Shift+Enter back, wrapping at the ends (FIND-06).
        for (int i = 0; i < total; i++) Fx.run(() -> press(bar.field(), KeyCode.ENTER, false));
        Fx.waitUntil("a full turn", () -> Fx.call(bar::countText).startsWith(count.substring(0, count.indexOf(' '))));
        Fx.run(() -> press(bar.field(), KeyCode.ENTER, true));
        String back = Fx.call(bar::countText);
        String first = count.substring(0, count.indexOf(' '));
        int expected = Integer.parseInt(first) == 1 ? total : Integer.parseInt(first) - 1;
        assertTrue(back.startsWith(expected + " of"), back + " after " + count);

        Fx.run(() -> {
            bar.matchCase().setSelected(true);
            bar.field().setText("Alpha");
        });
        Fx.waitUntil("the cased search", () -> !Fx.call(bar::searching));
        assertEquals("Alpha", Fx.call(window::selectedText));

        // Nothing found is the count, nothing more (FIND-10).
        Fx.run(() -> bar.field().setText("no such line anywhere"));
        Fx.waitUntil("the empty search", () -> !Fx.call(bar::searching));
        assertEquals("No matches", Fx.call(bar::countText));

        // Escape closes it, not the window, and gives the text the keyboard (FIND-07).
        Fx.run(() -> press(bar.field(), KeyCode.ESCAPE, false));
        assertFalse(Fx.call(bar::isOpen));
        assertTrue(Fx.call(window::isShowing));
        assertEquals("", Fx.call(window::selectedText));
        assertTrue(Fx.call(() -> window.scene().getFocusOwner() instanceof javafx.scene.control.TextArea));
    }

    @Test
    void theEventLogsFilterNarrowsAndEscapePeels() {
        EventLog log = Fx.call(EventLog::new);
        Fx.run(() -> {
            log.add(EngineEvent.info("t1", "Ubuntu", "Added"));
            log.add(EngineEvent.warning("t2", "Debian", "Tracker did not answer"));
            log.add(EngineEvent.info("t2", "Debian", "Finished"));
        });
        LogWindow window = Fx.call(() -> {
            LogWindow w = new LogWindow(new Stage(), log);
            w.show();
            return w;
        });
        assertEquals(3, Fx.call(window::shown));
        Fx.run(() -> window.filter().setText("debian"));
        assertEquals(2, Fx.call(window::shown));
        Fx.run(() -> window.filter().setText("debian tracker"));
        assertEquals(1, Fx.call(window::shown));

        TextField field = window.filter();
        Fx.run(() -> press(field, KeyCode.ESCAPE, false));
        assertEquals("", Fx.call(field::getText));
        assertEquals(3, Fx.call(window::shown));
        assertTrue(Fx.call(window::isShowing), "the first Escape empties the box, the window stays");
        Fx.run(() -> {
            field.requestFocus();
            press(field, KeyCode.ESCAPE, false);
        });
        assertTrue(Fx.call(() -> window.scene().getFocusOwner() instanceof javafx.scene.control.TableView));
    }

    @Test
    void logFilterKeepsALineWithEveryWord() {
        assertTrue(LogFilter.matches("", "anything"));
        assertTrue(LogFilter.matches("  ", "anything"));
        assertTrue(LogFilter.matches("TRACKER deb", "Debian", "Tracker did not answer"));
        assertFalse(LogFilter.matches("tracker ubuntu", "Debian", "Tracker did not answer"));
        assertTrue(LogFilter.matches("answer\tdid", "Tracker did not answer"));
    }
}
