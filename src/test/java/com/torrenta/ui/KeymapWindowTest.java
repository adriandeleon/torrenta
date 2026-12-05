package com.torrenta.ui;

import java.nio.file.Path;

import javafx.scene.input.KeyCombination;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Picking a keymap moves every chord live, under the user's own (KBD-09, KBD-11; Pauta 6.2.0). */
@FxTest
class KeymapWindowTest {

    @Test
    void aKeymapIsTheBaseAndTheUsersKeysStayOnTop(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            String recheck = KeyCombination.keyCombination("Shortcut+Alt+K").getDisplayText();
            f.action("settings-keys:torrent.recheck:Shortcut+Alt+K|Shortcut+Alt+K");
            f.action("settings-keymap:emacs");
            f.action("settings-close");
            assertEquals("emacs", Fx.call(f.settings::keymap));
            assertEquals(
                    KeyCombination.keyCombination("Alt+W").getDisplayText(),
                    Fx.call(() -> f.window.barRowForTest("torrent.copyName").chord()),
                    "Emacs's M-w copies");
            assertEquals(
                    recheck,
                    Fx.call(() -> f.window.barRowForTest("torrent.recheck").chord()),
                    "the user's own chord is laid over the keymap");
            f.action("select-first");
            int calls = Fx.call(() -> engine.calls().size());
            f.action("focus-key:SHORTCUT+ALT+K");
            Fx.waitUntil(
                    "the user's chord still runs Force Recheck",
                    () -> engine.calls().stream().skip(calls).anyMatch(c -> c.startsWith("recheck")));

            f.action("settings-keymap:cua");
            f.action("settings-close");
            assertEquals(
                    KeyCombination.keyCombination("Shortcut+C").getDisplayText(),
                    Fx.call(() -> f.window.barRowForTest("torrent.copyName").chord()));
        }
    }
}
