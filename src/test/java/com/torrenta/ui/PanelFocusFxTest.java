package com.torrenta.ui;

import java.nio.file.Path;

import javafx.scene.Node;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * TABS-19 (Pauta 6.2.0): hiding the panel that holds the keyboard gives it back to where it was in
 * the content; hiding one that does not leaves the focus where it is.
 */
@FxTest
class PanelFocusFxTest {

    @Test
    void hidingThePanelWithTheKeyboardGivesItBackToTheList(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            f.action("select-first");
            Fx.run(() -> f.window.focusRegionForTest(0)); // where the list is: region 1 from anywhere
            Fx.waitUntil("the list focused", () -> f.window.regionForTest() == 1);
            Node list = Fx.call(() -> f.stage.getScene().getFocusOwner());

            // The sidebar has the keyboard, then is hidden.
            f.action("view.focusSidebar");
            assertEquals(0, Fx.call(f.window::regionForTest), "in the sidebar");
            f.action("tool.sidebar");
            Fx.pulse();
            assertSame(list, Fx.call(() -> f.stage.getScene().getFocusOwner()), "back on the list");

            // The details pane has it, then is hidden.
            Fx.run(() -> f.window.focusRegionForTest(1));
            assertEquals(2, Fx.call(f.window::regionForTest), "in the details");
            f.action("tool.detail");
            Fx.pulse();
            assertSame(list, Fx.call(() -> f.stage.getScene().getFocusOwner()), "back on the list");

            // A panel hidden while the list has the keyboard leaves it there.
            f.action("tool.sidebar"); // shown again
            f.action("tool.sidebar"); // hidden from the list
            Fx.pulse();
            assertSame(list, Fx.call(() -> f.stage.getScene().getFocusOwner()));
        }
    }
}
