package com.torrenta.ui;

import java.nio.file.Path;
import java.util.List;

import com.torrenta.AppInfo;
import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Help menu: Pauta's order, the documentation and the keyboard reference (DOCS-06, -07, -08). */
@FxTest
class HelpMenuTest {

    @Test
    void theRowsAreInPautasOrder(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("menu:Help");
            List<String> rows = Fx.call(f.window::menuLines).stream()
                    .filter(l -> !l.startsWith("---"))
                    .map(l -> l.replace(" [icon]", "")
                            .replaceAll(" \\{[^}]*}$", "")
                            .replaceAll("\\s{2,}.*$", ""))
                    .toList();
            List<String> expected = List.of(
                    tr("command.palette.show"),
                    tr("command.help.documentation"),
                    tr("command.help.keyboardShortcuts"),
                    tr("command.help.checkForUpdates"),
                    tr("command.view.messageLog"),
                    tr("command.view.debugLog"),
                    tr("command.help.reportProblem"),
                    tr("command.help.pauta"),
                    tr("command.help.about", AppInfo.NAME));
            int at = -1;
            for (String row : expected) {
                int found = rows.indexOf(row);
                assertTrue(found > at, row + " after the one before it in " + rows);
                at = found;
            }
        }
    }

    @Test
    void documentationOpensTheWebsitesDocsAndKeyboardShortcutsTheKeyboardPage(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("help.documentation");
            Fx.waitUntil("the docs opened", () -> f.opened.contains(AppInfo.DOCS));
            f.action("help.keyboardShortcuts");
            Fx.waitUntil(
                    "the keyboard page",
                    () -> Fx.call(f.window::settingsStateForTest).contains("page=KEYBOARD"));
            assertEquals("https://torrenta-project.dev/docs/", AppInfo.DOCS);
            f.action("settings-close");
        }
    }

    /** PWIN-07: the command behind the Pauta window's link opens the website's conformance page. */
    @Test
    void pautaDocsOpensTheWebsitesConformancePage(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("help.pautaDocs");
            Fx.waitUntil("the conformance page opened", () -> f.opened.contains(AppInfo.pautaDocsUrl()));
            assertEquals("https://torrenta-project.dev/docs/pauta/", AppInfo.pautaDocsUrl());
        }
    }

    /** ICON-20: New Torrent wears the toolbar's page glyph in the File menu too. */
    @Test
    void newTorrentWearsItsGlyphInTheFileMenu(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("menu:File");
            List<String> rows = Fx.call(f.window::menuLines);
            assertTrue(
                    rows.stream()
                            .anyMatch(l ->
                                    l.startsWith(tr("command.file.create").replace("…", "")) && l.contains("[icon]")),
                    rows.toString());
        }
    }
}
