package com.torrenta.ui;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SET-06: every setting row the Settings window shows is a palette command that flips or focuses it. */
@FxTest
class SettingsCommandsTest {

    @Test
    void theListIsTheRowsTheWindowBuildsAndEachIsACommand(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("settings");
            Set<String> built = new TreeSet<>(Fx.call(f.window::settingsRowTitlesForTest));
            // The Keyboard page's rows are its commands', but for the keymap, a setting.
            built.removeIf(t -> t.startsWith("KEYBOARD ") && !t.equals("KEYBOARD " + tr("settings.keys.keymap")));
            Set<String> listed = new TreeSet<>();
            for (var row : SettingsRows.ROWS) listed.add(row.getValue().name() + " " + tr(row.getKey()));
            // Rows a page builds by hand, not through row(), are no settings of their own.
            assertTrue(built.containsAll(listed), "every listed row is built: " + diff(listed, built));
            Set<String> unlisted = new TreeSet<>(built);
            unlisted.removeAll(listed);
            // The sections a page lays out by hand are tables, whose buttons are commands of their own
            // (SettingsWindow.TABLE_ACTIONS), and status lines: no setting to flip or prompt for.
            unlisted.removeIf(t -> t.startsWith("AUTOMATION " + tr("settings.automation.placeholders"))
                    || t.startsWith("REMOTE ")
                    || t.startsWith("SYNC ")
                    || List.of(
                                    "ENGINE_PROFILES " + tr("settings.engine.profiles"),
                                    "LABELS " + tr("settings.labels.categories"),
                                    "LABELS " + tr("settings.labels.tags"),
                                    "RSS " + tr("settings.rss.feeds"),
                                    "RSS " + tr("settings.rss.rules"),
                                    "SEARCH " + tr("settings.search.definitions"),
                                    "SEARCH " + tr("settings.search.providers"),
                                    "WATCH " + tr("settings.watchFolders.title"))
                            .contains(t));
            assertEquals(Set.of(), unlisted, "every row built is listed");
            List<String> ids = Fx.call(f.window::commandIds);
            for (var row : SettingsRows.ROWS) assertTrue(ids.contains(row.getKey()), row.getKey());
            f.action("settings-close");
        }
    }

    @Test
    void aRowsCommandOpensSettingsOnItAndFlipsItsBox(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            boolean before = Fx.call(f.settings::stateColors);
            f.action("settings.general.stateColors");
            Fx.waitUntil("the box flipped", () -> Fx.call(f.settings::stateColors) != before);
            assertNotEquals(before, Fx.call(f.settings::stateColors));
            assertTrue(Fx.call(f.window::settingsStateForTest).contains("page=GENERAL"));
            f.action("settings.connection.port"); // a field: its page, the keyboard in it
            Fx.waitUntil(
                    "the connection page",
                    () -> Fx.call(f.window::settingsStateForTest).contains("page=CONNECTION"));
            f.action("settings-close");
        }
    }

    private static Set<String> diff(Set<String> a, Set<String> b) {
        Set<String> out = new TreeSet<>(a);
        out.removeAll(b);
        return out;
    }
}
