package com.torrenta.ui;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.SVGPath;

import com.torrenta.content.FileKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IconsTest {

    /** Every glyph is a fresh Group holding one styled, scaled SVGPath with a path in it. */
    @Test
    void everyGlyphIsAStyledScaledPath() throws Exception {
        List<String> seen = new ArrayList<>();
        for (Method m : Icons.class.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 0) continue;
            if (!Node.class.isAssignableFrom(m.getReturnType())) continue;
            Node a = (Node) m.invoke(null);
            Node b = (Node) m.invoke(null);
            assertTrue(a != b, m.getName() + ": a node has one parent, so each call must be fresh");
            Group group = (Group) a;
            assertEquals(1, group.getChildren().size(), m.getName());
            SVGPath svg = (SVGPath) group.getChildren().get(0);
            assertFalse(svg.getContent().isBlank(), m.getName());
            boolean line = svg.getStyleClass().contains("icon-line");
            boolean filled = svg.getStyleClass().contains("toolbar-icon");
            assertTrue(line ^ filled, m.getName() + " is one family, not both or neither");
            // Every toolbar glyph is 17px (the redesign's), the sidebar's folder 13px; a Material
            // glyph, were one left, would be 17px too.
            double expected = m.getName().endsWith("Small") ? 13.0 / 16 : (line ? 17.0 / 16 : 17.0 / 24);
            assertEquals(expected, svg.getScaleX(), 1e-9, m.getName());
            if (!m.getName().endsWith("Small")) assertTrue(line, m.getName() + ": the toolbar is one line family");
            seen.add(m.getName());
        }
        assertTrue(
                seen.containsAll(List.of(
                        "newFile",
                        "newFile",
                        "open",
                        "magnet",
                        "pause",
                        "run",
                        "forceRun",
                        "refresh",
                        "trash",
                        "find",
                        "history",
                        "settings",
                        "palette",
                        "folderSmall",
                        "folder",
                        "file")),
                seen.toString());
    }

    /** Resized for a menu, a 16-unit line glyph is drawn at scale 1; the Group reports the size. */
    @Test
    void aGlyphResizesForAMenu() {
        Icons.Glyph glyph = Icons.copy().at(Icons.MENU_SIZE);
        SVGPath svg = (SVGPath) glyph.getChildren().get(0);
        assertEquals(1.0, svg.getScaleX(), 1e-9);
        assertEquals(1.0, svg.getScaleY(), 1e-9);
        assertEquals(16.0, Icons.MENU_SIZE);
    }

    /** Every command the menus list has a glyph, so no item in a menu is the odd one without. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "file.create",
                "file.open",
                "file.addMagnet",
                "file.addFromClipboard",
                "view.search",
                "app.settings",
                "torrent.pauseResume",
                "torrent.forceResume",
                "torrent.recheck",
                "torrent.reannounce",
                "torrent.sequential",
                "torrent.superSeed",
                "torrent.limits",
                "queue",
                "torrent.queue.top",
                "torrent.queue.up",
                "torrent.queue.down",
                "torrent.queue.bottom",
                "torrent.setLocation",
                "torrent.chooseFiles",
                "torrent.setCategory",
                "torrent.editTags",
                "torrent.copyName",
                "torrent.copyHash",
                "torrent.copyMagnet",
                "torrent.copyUpdatableLink",
                "torrent.newVersion",
                "torrent.rename",
                "torrent.export",
                "torrent.openFolder",
                "torrent.remove",
                "torrent.removeWithData",
                "filter.focus",
                "view.transfers",
                "view.rss",
                "view.next",
                "view.previous",
                "view.focusSidebar",
                "tool.detail",
                "edit.selectAll",
                "view.eventLog",
                "help.checkForUpdates",
                "help.reportProblem",
                "help.about",
                "help.documentation",
                "help.keyboardShortcuts",
                "speed.toggleAlternative",
                "app.quit"
            })
    void everyMenuCommandHasAGlyph(String id) {
        Icons.Glyph a = Icons.forCommand(id);
        assertNotNull(a, id);
        assertTrue(a != Icons.forCommand(id), id + ": each call is a fresh node");
    }

    /** The Show: filters and the density toggle are palette-only and get none. */
    @Test
    void paletteOnlyCommandsHaveNoGlyph() {
        assertNull(Icons.forCommand("filter.show.all"));
        assertNull(Icons.forCommand("view.toggleDensity"));
    }

    /** Every Settings page has a glyph of its own, so no two rows of the sidebar look alike. */
    @Test
    void everySettingsPageHasItsOwnGlyph() {
        java.util.Set<String> paths = new java.util.HashSet<>();
        for (SettingsWindow.Category page : SettingsWindow.Category.values()) {
            Icons.Glyph glyph = Icons.forSettingsPage(page.id);
            assertNotNull(glyph, page.name());
            assertTrue(glyph != Icons.forSettingsPage(page.id), page + ": each call is a fresh node");
            String content = ((SVGPath) glyph.getChildren().get(0)).getContent();
            assertTrue(paths.add(content), page + " shares its glyph with another page");
        }
        assertNull(Icons.forSettingsPage("nothing"));
    }

    @Test
    void everyFileKindHasAGlyph() {
        for (FileKind kind : FileKind.values()) assertNotNull(Icons.forKind(kind), kind.name());
    }
}
