package com.torrenta.ui;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import com.torrenta.engine.FakeEngine;
import com.torrenta.store.CommandRenames;
import com.torrenta.store.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Command ids are dotted and grouped by area, and the family's own are there (KBD-02, Pauta 6.2.0). */
@FxTest
class CommandIdsTest {

    /**
     * An area, then one or more camel-case names: {@code torrent.queue.top}, {@code filter.show.all}; an area
     * is camel case too, as the template's {@code debugLog.find} is.
     */
    private static final String DOTTED = "[a-z][A-Za-z0-9]*(\\.([a-z][A-Za-z0-9]*|[0-9]+))+";

    @Test
    void everyRegisteredIdIsDottedAndTheFamilysAreThere(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            List<String> ids = Fx.call(f.window::commandIds);
            for (String id : ids) assertTrue(id.matches(DOTTED), id);
            assertEquals(ids.size(), new HashSet<>(ids).size(), "no id twice");
            for (String family : List.of(
                    "app.quit", // WIN-14
                    "help.about", // ABOUT-01
                    "help.checkForUpdates", // DIAG-10
                    "help.reportProblem", // DIAG-06
                    "help.pauta", // PWIN-01
                    "help.pautaDocs", // PWIN-07
                    "view.messageLog", // MLOG-02
                    "palette.show", // PAL-01
                    "tool.sidebar", // TABS-13
                    "tool.detail")) // TABS-13
            assertTrue(ids.contains(family), family);
        }
    }

    @Test
    void everyDefaultChordIsUnderADottedId() {
        for (String id : Chords.all().keySet()) assertTrue(id.matches(DOTTED), id);
    }

    @Test
    void theOldIdsBecomeTheNewOnes() {
        assertEquals("torrent.recheck", CommandRenames.current("recheck"));
        assertEquals("palette.show", CommandRenames.current("palette"));
        assertEquals("filter.show.downloading", CommandRenames.current("show-downloading"));
        assertEquals("filter.savedView.3", CommandRenames.current("saved-view-3"));
        assertEquals("view.number.2", CommandRenames.current("view-2"));
        assertEquals("torrent.recheck", CommandRenames.current("torrent.recheck"));
        for (String renamed : CommandRenames.OLD_TO_NEW.values()) assertTrue(renamed.matches(DOTTED), renamed);
    }

    @Test
    void aKeyLineAnOlderBuildWroteIsReadUnderTheNewIdAndTheNewLineWins(@TempDir Path dir) {
        Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
        settings.load();
        settings.replaceKeyBindings(Map.of("recheck", "Shortcut+Shift+Y", "limits", "Shortcut+Shift+L"));
        assertEquals(
                Map.of("torrent.recheck", "Shortcut+Shift+Y", "torrent.limits", "Shortcut+Shift+L"),
                settings.keyBindings());
        settings.replaceKeyBindings(Map.of("recheck", "Shortcut+Shift+Y", "torrent.recheck", "Shortcut+Shift+U"));
        assertEquals(Map.of("torrent.recheck", "Shortcut+Shift+U"), settings.keyBindings());
    }
}
