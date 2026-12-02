package com.torrenta.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MENU-05 and KBD-01 (Pauta 6.2.0): every row of every right-click menu runs without throwing, in
 * each view and side window, with a torrent selected and with nothing chosen in the lists. A row
 * that reaches outside the test (a browser, a player, a file manager, a file chooser) is left out.
 */
@FxTest
class RightClickRowsTest {

    private static final List<List<String>> STATES = List.of(
            List.of("select-first", "detail:overview"),
            List.of("detail:files"),
            List.of("detail:peers"),
            List.of("detail:trackers"),
            List.of("detail:log"),
            List.of("view:search"),
            List.of("view:rss"),
            List.of("view:transfers", "view.eventLog"),
            List.of("debug-log"),
            List.of("message-log"));

    /** Rows that would open something outside the test: their words, in the English catalogue. */
    private static final List<String> OUTSIDE =
            List.of("open", "stream", "export", "save", "reveal", "show in", "browse", "player", "folder");

    @Test
    void everyRowOfEveryRightClickMenuRuns(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine()
                .put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5))
                .put(FakeEngine.torrent("b2", "Beta", TorrentState.SEEDING, 1.0));
        List<Throwable> thrown = new ArrayList<>();
        int fired = 0;
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            Thread.UncaughtExceptionHandler was =
                    Fx.call(() -> Thread.currentThread().getUncaughtExceptionHandler());
            Fx.run(() -> Thread.currentThread().setUncaughtExceptionHandler((t, e) -> thrown.add(e)));
            try {
                for (List<String> state : STATES) {
                    for (String action : state) f.action(action);
                    Fx.pulse();
                    for (MenuItem item : Fx.call(RightClickRowsTest::rows)) {
                        // Later, not waited for: a row that asks opens a nested loop, which closing ends.
                        Platform.runLater(item::fire);
                        Fx.pulse();
                        Fx.run(f.window::closeDialogsForCapture);
                        Fx.run(() -> {
                            for (Window w : List.copyOf(Window.getWindows()))
                                if (w instanceof ContextMenu menu) menu.hide();
                        });
                        fired++;
                    }
                }
            } finally {
                Fx.run(() -> Thread.currentThread().setUncaughtExceptionHandler(was));
            }
        }
        assertTrue(fired > 40, "rows fired: " + fired);
        assertTrue(thrown.isEmpty(), () -> "a row threw: " + thrown);
    }

    /** Every enabled row of every right-click menu on a showing window's controls. FX thread. */
    private static List<MenuItem> rows() {
        List<MenuItem> out = new ArrayList<>();
        for (Window w : List.copyOf(Window.getWindows())) {
            if (!w.isShowing() || w.getScene() == null || w instanceof ContextMenu) continue;
            collect(w.getScene().getRoot(), out);
        }
        return out;
    }

    private static void collect(Node node, List<MenuItem> out) {
        if (node instanceof Control c && c.getContextMenu() != null) {
            ContextMenu menu = c.getContextMenu();
            if (menu.getOnShowing() != null) menu.getOnShowing().handle(null);
            leaves(menu.getItems(), out);
        }
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collect(child, out);
    }

    private static void leaves(List<MenuItem> items, List<MenuItem> out) {
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem) continue;
            if (item instanceof Menu menu) {
                leaves(menu.getItems(), out);
                continue;
            }
            String text = item.getText() == null ? "" : item.getText().toLowerCase(Locale.ROOT);
            if (OUTSIDE.stream().anyMatch(text::contains)) continue;
            out.add(item);
        }
    }
}
