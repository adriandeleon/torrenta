package com.torrenta.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

import com.torrenta.AppInfo;
import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * QOPEN-01 (Pauta 6.2.0): one picker for every list choice, filtered by typing, the palette's keys;
 * PAL-08: the palette's help chord opens the selected command's page.
 */
@FxTest
class PickerFxTest {

    @Test
    void theRankIsFuzzyWithTiesInTheListsOrder() {
        List<String> items = List.of("Films", "Music", "Software", "Film scores");
        assertEquals(items, Picker.rank("", items, Function.identity()), "every row, in order, for nothing typed");
        assertEquals(List.of("Films", "Film scores"), Picker.rank("film", items, Function.identity()));
        assertEquals(List.of("Software"), Picker.rank("sw", items, Function.identity()));
        assertEquals(List.of(), Picker.rank("zzz", items, Function.identity()));
    }

    @Test
    void theCategoryPickerFiltersMovesAndCancels(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("aaaa", "Film"));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            f.action("select-first");
            f.action("set-category");
            Picker<?> picker = Pick.await(f);
            assertEquals(tr("window.category.header"), Fx.call(picker::titleForTest));
            assertEquals(tr("common.none"), Fx.call(picker::selectedForTest), "the current choice selected");
            Pick.press(picker, KeyCode.DOWN);
            assertEquals(tr("window.category.new"), Fx.call(picker::selectedForTest));
            Fx.run(() -> picker.typeForTest("zzz"));
            assertEquals(List.of(), Fx.call(picker::rowsForTest));
            Pick.press(picker, KeyCode.ESCAPE);
            assertNull(Fx.call(f.window::pickerForTest), "closed");
            assertTrue(engine.calls().stream().noneMatch(c -> c.startsWith("setCategory")), "nothing chosen");
        }
    }

    @Test
    void theHelpChordIsTheFirstTheKeysLeaveFree() {
        KeyCodeCombination ctrlH = new KeyCodeCombination(KeyCode.H, KeyCombination.CONTROL_DOWN);
        KeyCodeCombination f1 = new KeyCodeCombination(KeyCode.F1);
        KeyCodeCombination shiftF1 = new KeyCodeCombination(KeyCode.F1, KeyCombination.SHIFT_DOWN);
        assertEquals(ctrlH, PaletteKeys.helpChord(Set.of()));
        assertEquals(f1, PaletteKeys.helpChord(Set.of(ctrlH.getDisplayText())));
        assertEquals(shiftF1, PaletteKeys.helpChord(Set.of(ctrlH.getDisplayText(), f1.getDisplayText())));
        assertNull(
                PaletteKeys.helpChord(Set.of(ctrlH.getDisplayText(), f1.getDisplayText(), shiftF1.getDisplayText())));
        assertEquals(
                "https://torrenta-project.dev/keybindings#torrent.recheck", AppInfo.commandDocs("torrent.recheck"));
    }

    @Test
    void thePalettesHelpChordOpensTheSelectedCommandsPage(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("palette:Statistics");
            CommandPalette palette = Fx.call(f.window::paletteForTest);
            KeyCodeCombination help = Fx.call(palette::helpChordForTest);
            assertEquals(KeyCode.H, help.getCode(), "Ctrl+H is free in the default keys");
            assertTrue(Fx.call(palette::legendForTest).contains(help.getDisplayText()), "the legend says it");
            List<KeyEvent> sent = new ArrayList<>();
            Fx.run(() -> {
                KeyEvent press = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.H, false, true, false, false);
                sent.add(press);
                palette.keyForTest(press);
            });
            assertTrue(f.opened.contains(AppInfo.commandDocs("view.statistics")), "opened: " + f.opened);
            assertTrue(!Fx.call(palette::isShowing), "the palette closed first");
        }
    }
}
