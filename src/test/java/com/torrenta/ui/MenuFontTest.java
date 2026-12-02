package com.torrenta.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MENU-16: a menu's titles are Inter 14 px and its chords 11 px, whatever opened it. */
@FxTest
class MenuFontTest {

    @Test
    void theListsRightClickMenuReadsInterAtFourteenAndItsChordsAtEleven(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            f.action("select-first");
            f.action("context-menu");
            Fx.pulse();
            List<String> titles = new ArrayList<>();
            List<String> chords = new ArrayList<>();
            Fx.run(() -> {
                for (Window w : List.copyOf(Window.getWindows())) {
                    if (!(w instanceof ContextMenu menu) || !menu.isShowing()) continue;
                    for (Node n : menu.getScene().getRoot().lookupAll(".label")) {
                        if (!(n instanceof Label l)
                                || l.getText() == null
                                || l.getText().isBlank()) continue;
                        String font =
                                l.getFont().getFamily() + " " + l.getFont().getSize();
                        if (l.getStyleClass().contains("accelerator-text")) chords.add(font);
                        else if (l.getParent() != null
                                && l.getParent().getStyleClass().contains("menu-item")) titles.add(font);
                    }
                    menu.hide();
                }
            });
            assertFalse(titles.isEmpty(), "the menu's rows were read");
            assertFalse(chords.isEmpty(), "and their chords");
            for (String t : titles) assertEquals("Inter 14.0", t);
            for (String c : chords) assertTrue(c.equals("Inter 11.0"), c);
        }
    }
}
