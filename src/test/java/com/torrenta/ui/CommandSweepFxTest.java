package com.torrenta.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javafx.application.Platform;
import javafx.scene.control.ContextMenu;
import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * QUAL-11 (Pauta 6.2.0): every registered command runs in a real headless window without throwing,
 * from the Transfers view with a torrent selected. A command that reaches outside the test (a
 * native file chooser, a file manager, a player, another client's folders on this machine, the
 * quit) is left out by id, and the list of those is held to the registry so it cannot go stale.
 */
@FxTest
class CommandSweepFxTest {

    /** The commands that would reach outside the test, and why. */
    private static final Set<String> OUTSIDE = Set.of(
            "app.quit", // ends the test's toolkit
            "file.open", // a native file chooser
            "torrent.export", // a native file chooser
            "app.exportConfiguration", // a native file chooser
            "app.importConfiguration", // a native file chooser
            "debugLog.export", // a native file chooser
            "settings.definitions.export", // a native file chooser
            "torrent.openFolder", // the desktop's file manager
            "files.open", // the desktop's opener
            "files.openFolder", // the desktop's file manager
            "files.stream", // a media player
            "file.importFromClient"); // reads the other clients' folders on this machine

    /** On/off for the whole window: run twice, at the end, so the sweep before them sees the usual window. */
    private static final List<String> TOGGLED_LAST = List.of("view.toggleSimple");

    @Test
    void everyCommandRuns(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine()
                .put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5))
                .put(FakeEngine.torrent("b2", "Beta", TorrentState.SEEDING, 1.0));
        List<Throwable> thrown = new ArrayList<>();
        List<String> ran = new ArrayList<>();
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            List<String> ids = Fx.call(
                    () -> f.window.commandsForTest().stream().map(Command::id).toList());
            assertTrue(ids.size() > 250, "the registry, Settings rows included: " + ids.size());
            for (String id : OUTSIDE) assertTrue(ids.contains(id), "a left-out id the registry no longer has: " + id);
            for (String id : TOGGLED_LAST) assertTrue(ids.contains(id), id);

            Thread.UncaughtExceptionHandler was =
                    Fx.call(() -> Thread.currentThread().getUncaughtExceptionHandler());
            Fx.run(() -> Thread.currentThread().setUncaughtExceptionHandler((t, e) -> thrown.add(e)));
            try {
                List<String> order = new ArrayList<>(ids);
                order.removeAll(TOGGLED_LAST);
                order.addAll(TOGGLED_LAST);
                order.addAll(TOGGLED_LAST);
                for (String id : order) {
                    if (OUTSIDE.contains(id)) continue;
                    // The usual place: Transfers, every torrent shown, the first one chosen.
                    f.action("view:transfers");
                    f.action("sidebar:all");
                    f.action("select-first");
                    Command command = Fx.call(() -> f.window.commandsForTest().stream()
                            .filter(c -> c.id().equals(id))
                            .findFirst()
                            .orElseThrow());
                    if (!Fx.call(() -> command.enabled().get())) continue;
                    // Later, not waited for: a command that asks opens a nested loop, which closing ends.
                    int before = thrown.size();
                    Platform.runLater(() -> command.run().run());
                    Fx.pulse();
                    Fx.run(f.window::closeDialogsForCapture);
                    Fx.run(() -> {
                        for (Window w : List.copyOf(Window.getWindows())) {
                            if (w instanceof ContextMenu menu) menu.hide();
                            else if (w != f.stage && w.isShowing()) w.hide();
                        }
                    });
                    Fx.pulse();
                    if (thrown.size() > before) thrown.add(new AssertionError("thrown by " + id));
                    ran.add(id);
                }
            } finally {
                Fx.run(() -> Thread.currentThread().setUncaughtExceptionHandler(was));
            }
        }
        assertEquals(List.of(), thrown, "a command threw");
        // The rest are gated off here (a file, a peer, a result or an article to choose): their gate is the test.
        assertTrue(ran.size() > 130, "commands run: " + ran.size());
        assertTrue(
                ran.contains("torrent.recheck") && ran.contains("palette.show") && ran.contains("help.about"),
                ran.toString());
    }
}
