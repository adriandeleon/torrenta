package com.torrenta.ui;

import java.nio.file.Path;

import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCombination;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The palette on the active keymap (PAL-06, PAL-07, PAL-09; Pauta 6.2.0). */
@FxTest
class PaletteFxTest {

    private static FakeEngine engine() {
        return new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
    }

    /** PAL-09: a keymap switch rewrites the opener chip and the legend; PAL-06/07: its keys move and cancel. */
    @Test
    void aKeymapSwitchRedrawsThePaletteAndItsKeysMoveAndCancel(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            CommandPalette palette = Fx.call(f.window::paletteForTest);
            assertEquals(
                    KeyCombination.keyCombination("Shortcut+Shift+P").getDisplayText(),
                    Fx.call(palette::openerForTest));
            assertFalse(
                    Fx.call(palette::legendForTest)
                            .contains(KeyCombination.keyCombination("Ctrl+G").getDisplayText()),
                    "CUA has no cancel chord");

            f.action("settings-keymap:emacs");
            f.action("settings-close");
            assertEquals(KeyCombination.keyCombination("Alt+X").getDisplayText(), Fx.call(palette::openerForTest));
            String legend = Fx.call(palette::legendForTest);
            assertTrue(
                    legend.contains(
                            "Esc " + KeyCombination.keyCombination("Ctrl+G").getDisplayText()),
                    legend);
            assertTrue(legend.contains(KeyCombination.keyCombination("Ctrl+N").getDisplayText()), legend);

            // Opened from the filter box, the palette gives it the focus back when cancelled.
            f.action("filter.focus");
            Node before = Fx.call(() -> f.stage.getScene().getFocusOwner());
            assertInstanceOf(TextField.class, before);
            f.action("palette");
            assertTrue(Fx.call(palette::isShowing));
            assertEquals(0, Fx.call(palette::selectedIndexForTest));
            f.action("focus-key:CTRL+N");
            assertEquals(1, Fx.call(palette::selectedIndexForTest), "C-n moves a line");
            f.action("focus-key:CTRL+P");
            assertEquals(0, Fx.call(palette::selectedIndexForTest), "C-p moves back");
            f.action("focus-key:CTRL+V");
            assertEquals(CommandPalette.VISIBLE_ROWS, Fx.call(palette::selectedIndexForTest), "C-v moves a page");
            f.action("focus-key:ALT+V");
            assertEquals(0, Fx.call(palette::selectedIndexForTest), "M-v moves a page back");
            f.action("focus-key:PAGE_DOWN");
            assertEquals(CommandPalette.VISIBLE_ROWS, Fx.call(palette::selectedIndexForTest), "Page Down always");
            f.action("focus-key:CTRL+G");
            assertFalse(Fx.call(palette::isShowing), "C-g cancels");
            assertEquals(before, Fx.call(() -> f.stage.getScene().getFocusOwner()), "the focus is back");

            // Esc cancels too, in any keymap, and the backdrop.
            f.action("palette");
            f.action("focus-key:ESCAPE");
            assertFalse(Fx.call(palette::isShowing));
            assertEquals(before, Fx.call(() -> f.stage.getScene().getFocusOwner()));
        }
    }

    /** ACC-08: a row that cannot run says so to a screen reader. */
    @Test
    void anUnavailableRowSaysSo() {
        Command off = new Command(
                "torrent.recheck",
                "Force Recheck",
                null,
                "Ctrl+R",
                new javafx.beans.property.SimpleBooleanProperty(false),
                () -> {});
        Command on = new Command(
                "torrent.recheck",
                "Force Recheck",
                null,
                "Ctrl+R",
                new javafx.beans.property.SimpleBooleanProperty(true),
                () -> {});
        assertEquals("Force Recheck, Ctrl+R", CommandPalette.spoken(on));
        assertEquals("Force Recheck, Ctrl+R, Not available now.", CommandPalette.spoken(off));
    }
}
