package com.torrenta.ui;

import java.nio.file.Path;

import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.MenuItem;

import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KBD-04 (Pauta 6.2.0): a menu bar row that cannot run now stays, grayed, with the reason as its
 * tooltip; pressed, it says why in the status bar. Once it can run, the row is plain again.
 */
@FxTest
class UnavailableReasonFxTest {

    @Test
    void aRowThatCannotRunSaysWhy(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("aaaa", "Alpha"));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            assertEquals(0, f.selected(), "nothing selected at the start");
            MenuItem item = Fx.call(() -> f.window.barItemForTest("torrent.recheck"));
            CustomMenuItem row = (CustomMenuItem) item;
            assertFalse(Fx.call(item::isDisable), "never disabled: a disabled row shows no tooltip");
            assertEquals(tr("unavailable.selection"), Fx.call(() -> MenuRow.reasonOf(row)));
            assertTrue(Fx.call(() -> row.getStyleClass().contains(MenuRow.UNAVAILABLE)));

            Fx.run(item::fire);
            assertTrue(f.status().contains(tr("unavailable.selection")), f.status());
            assertTrue(engine.calls().stream().noneMatch(c -> c.startsWith("recheck")), "nothing ran");

            f.action("select-first");
            Fx.pulse();
            assertNull(Fx.call(() -> MenuRow.reasonOf(row)), "available again");
        }
    }

    @Test
    void thePaletteSaysTheSameReason(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            assertEquals(tr("unavailable.selection"), Fx.call(() -> f.window.unavailableReason("torrent.recheck")));
            assertEquals(tr("unavailable.undo"), Fx.call(() -> f.window.unavailableReason("edit.undo")));
            assertEquals(tr("unavailable.file"), Fx.call(() -> f.window.unavailableReason("files.open")));
        }
    }
}
