package com.torrenta.ui;

import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import com.torrenta.engine.FakeEngine;
import com.torrenta.i18n.Messages;
import com.torrenta.i18n.MessagesTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KBD-03: every registered command's title is {@code command.<id>} and its palette line {@code
 * command.<id>.desc}, in every catalogue; and every {@code command.*} key is one of those. PAL-02: the
 * palette lists every command, a grayed one too, with the selected one's line under the list.
 */
@FxTest
class CommandCatalogueTest {

    @Test
    void everyCommandIsTitledAndDescribedInEveryLanguage(@TempDir Path dir) throws Exception {
        List<String> ids;
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            ids = Fx.call(f.window::commandIds);
            for (String id : ids) {
                // The registry reads the title from the catalogue: the window's row is the key's text.
                String title = Command.title(id);
                assertTrue(Fx.call(f.window::commandIds).contains(id));
                assertFalse(title.startsWith("command."), "no title for " + id);
            }
        }
        for (String lang : Messages.available().keySet()) {
            Properties catalogue = MessagesTest.catalogue(lang);
            for (String id : ids) {
                assertTrue(catalogue.containsKey("command." + id), lang + " command." + id);
                assertTrue(catalogue.containsKey("command." + id + ".desc"), lang + " command." + id + ".desc");
            }
            for (String key : catalogue.stringPropertyNames()) {
                if (!key.startsWith("command.")) continue;
                String id = key.substring("command.".length()).replaceFirst("\\.desc$", "");
                if (ids.contains(id)) continue;
                // A few command.* keys are words the window uses elsewhere (the Event Log's title).
                assertTrue(
                        List.of(
                                        "command.settings",
                                        "command.eventLog",
                                        "command.debugLog",
                                        "command.messageLog",
                                        "command.reportProblem",
                                        "command.searchClear")
                                .contains(key),
                        lang + " " + key + " names no registered command");
            }
        }
    }

    @Test
    void thePaletteListsAGrayedCommandAndDescribesTheSelectedOne(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            // Nothing is selected, so Copy Info-Hash cannot run: still listed, its line says why (KBD-04).
            f.action("palette:Info-Hash");
            assertTrue(Fx.call(() -> f.window.paletteLists("torrent.copyHash")));
            String line = Fx.call(f.window::paletteDescription);
            assertEquals(tr("unavailable.selection") + " " + tr("command.torrent.copyHash.desc"), line);
            f.action("palette:Statistics");
            assertEquals(tr("command.view.statistics.desc"), Fx.call(f.window::paletteDescription));
        }
    }
}
