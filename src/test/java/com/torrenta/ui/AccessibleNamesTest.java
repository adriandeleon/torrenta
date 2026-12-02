package com.torrenta.ui;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ACC-01 (Pauta 6.2.0): every window and dialog, opened as a person opens it, has a name for each
 * control a person can reach. And TBAR-08: every toolbar button runs a command a menu has too.
 */
@FxTest
class AccessibleNamesTest {

    /** What to open, by the capture hook's actions; each state's windows are swept before the next. */
    private static final List<List<String>> STATES = List.of(
            List.of("select-first", "detail:overview"),
            List.of("detail:files"),
            List.of("detail:peers"),
            List.of("detail:trackers"),
            List.of("detail:log"),
            List.of("detail:speed"),
            List.of("view:search"),
            List.of("view:rss"),
            List.of("view:transfers", "palette"),
            List.of("view.eventLog"),
            List.of("debug-log"),
            List.of("stats"),
            List.of("message-log"),
            List.of("help.about"),
            List.of("help.pauta"),
            List.of("help.reportProblem"),
            List.of("settings"),
            List.of("settings-watch-add"),
            List.of("settings-search-add"),
            List.of("settings-profile-add"),
            List.of("settings-rss-add"),
            List.of("settings-rss-rule-add"),
            List.of("settings-close", "select-first", "torrent.limits"),
            List.of("select-first", "torrent.editTags"),
            List.of("select-first", "set-location"),
            List.of("file.create"));

    @Test
    void everyControlAPersonCanReachHasAName(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine()
                .put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5))
                .put(FakeEngine.torrent("b2", "Beta", TorrentState.SEEDING, 1.0));
        java.util.Map<String, String> found = new java.util.TreeMap<>();
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            for (List<String> state : STATES) {
                for (String action : state) f.action(action);
                Fx.pulse();
                for (Window w : Fx.call(() -> List.copyOf(Window.getWindows()))) {
                    if (!Fx.call(w::isShowing) || w.getScene() == null) continue;
                    for (String c : Fx.call(() -> AccessibleNames.unnamed(w.getScene())))
                        found.putIfAbsent(c, state.toString());
                }
                Fx.run(f.window::closeDialogsForCapture);
            }
        }
        assertEquals(
                "",
                String.join(
                        "\n",
                        found.entrySet().stream()
                                .map(e -> e.getValue() + " " + e.getKey())
                                .toList()));
    }

    /** MENU-05: every list, table and tree a window or dialog shows has a right-click menu. */
    @Test
    void everyListHasARightClickMenu(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine()
                .put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5))
                .put(FakeEngine.torrent("b2", "Beta", TorrentState.SEEDING, 1.0));
        java.util.Map<String, String> found = new java.util.TreeMap<>();
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            for (List<String> state : STATES) {
                for (String action : state) f.action(action);
                Fx.pulse();
                for (Window w : Fx.call(() -> List.copyOf(Window.getWindows()))) {
                    if (!Fx.call(w::isShowing) || w.getScene() == null) continue;
                    for (String c : Fx.call(() -> AccessibleNames.listsWithoutMenu(w.getScene())))
                        found.putIfAbsent(c, state.toString());
                }
                Fx.run(f.window::closeDialogsForCapture);
            }
        }
        assertEquals(
                "",
                String.join(
                        "\n",
                        found.entrySet().stream()
                                .map(e -> e.getValue() + " " + e.getKey())
                                .toList()));
    }

    @Test
    void everyToolbarButtonRunsACommandAMenuHasToo(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            Set<String> toolbar = Fx.call(f.window::toolbarCommandIds);
            Set<String> menus = Fx.call(f.window::menuBarCommandIds);
            List<String> registered = Fx.call(f.window::commandIds);
            assertTrue(toolbar.contains("palette.show"));
            for (String id : toolbar) {
                assertTrue(registered.contains(id), id + " is a registered command");
                assertTrue(menus.contains(id), id + " is in the menu bar too: " + menus);
            }
        }
    }
}
