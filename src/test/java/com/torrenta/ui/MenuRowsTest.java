package com.torrenta.ui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The menus' rows (MENU-02, MENU-12, MENU-15, MENU-18; Pauta 6.2.0). */
@FxTest
class MenuRowsTest {

    private static FakeEngine engine() {
        return new FakeEngine()
                .put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5))
                .put(FakeEngine.torrent("b2", "Beta", TorrentState.SEEDING, 1.0));
    }

    /** MENU-02: every row of the in-window bar is a laid-out row with no accelerator. */
    @Test
    void noMenuBarRowCarriesAnAccelerator(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            List<MenuItem> rows = Fx.call(() -> {
                List<MenuItem> out = new ArrayList<>();
                for (Menu menu : f.window.menuBarMenus()) collect(menu.getItems(), out);
                return out;
            });
            assertTrue(rows.size() > 40, "rows: " + rows.size());
            for (MenuItem row : rows) {
                assertNull(row.getAccelerator(), MenuRow.titleOf(row));
                if (!(row instanceof Menu)) assertInstanceOf(CustomMenuItem.class, row, MenuRow.titleOf(row));
            }
        }
    }

    /** MENU-15: a row shows the active keymap's chord, a rebind rewrites it, and the scene fires it. */
    @Test
    void aRebindRewritesEveryRowsChordAndTheChordStillRuns(@TempDir Path dir) {
        FakeEngine engine = engine();
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            String before =
                    Fx.call(() -> f.window.barRowForTest("torrent.recheck").chord());
            assertFalse(before.isEmpty(), "Force Recheck has a chord by default");
            f.action("settings-keys:torrent.recheck:Shortcut+Alt+K|Shortcut+Alt+K");
            f.action("settings-close");
            KeyCombination moved = KeyCombination.keyCombination("Shortcut+Alt+K");
            assertEquals(
                    moved.getDisplayText(),
                    Fx.call(() -> f.window.barRowForTest("torrent.recheck").chord()));
            f.action("select-first");
            f.action("context-menu");
            Fx.pulse();
            MenuItem right = Fx.call(() -> f.window.contextRowForTest("torrent.recheck"));
            assertEquals(
                    moved.getDisplayText(), Fx.call(() -> right.getAccelerator().getDisplayText()));
            assertFalse(
                    Fx.call(() -> right.getAccelerator() instanceof KeyCodeCombination),
                    "a right-click row only shows its chord");
            Fx.run(() -> ContextMenus.hideAllBut(null));
            int calls = Fx.call(() -> engine.calls().size());
            f.action("focus-key:SHORTCUT+ALT+K");
            Fx.waitUntil(
                    "the chord ran Force Recheck",
                    () -> engine.calls().stream().skip(calls).anyMatch(c -> c.startsWith("recheck")));
        }
    }

    /** MENU-02: a menu's chords start at one column; each title is as wide as the widest. */
    @Test
    void aMenusTitlesShareOneWidth(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            f.action("menu:View");
            Fx.pulse();
            List<Double> widths = Fx.call(() -> {
                List<Double> out = new ArrayList<>();
                Menu view = f.window.menuBarMenus().get(2);
                for (MenuItem item : view.getItems()) {
                    if (!(item instanceof CustomMenuItem custom)
                            || item instanceof SeparatorMenuItem
                            || !item.isVisible()) continue;
                    javafx.scene.layout.HBox box = (javafx.scene.layout.HBox) custom.getContent();
                    out.add(((javafx.scene.control.Label) box.getChildren().get(1)).getMinWidth());
                }
                return out;
            });
            assertFalse(widths.isEmpty());
            assertTrue(widths.getFirst() > 0, "measured");
            for (double w : widths) assertEquals(widths.getFirst(), w, 0.01);
        }
    }

    /**
     * JavaFX fires a CustomMenuItem only on a click on its content node, so the row's padding was
     * dead: a click there left the menu open and needed a second. A click anywhere on the row runs it.
     */
    @Test
    void aClickAnywhereOnARowRunsItTheFirstTime() {
        AtomicInteger fired = new AtomicInteger();
        ContextMenu menu = Fx.call(() -> {
            Stage stage = new Stage();
            StackPane root = new StackPane();
            Scene scene = new Scene(root, 400, 300);
            scene.getStylesheets().add(UiZoom.sheet("app.css"));
            stage.setScene(scene);
            stage.show();
            MenuRow row = MenuRow.of(null, false);
            row.setTitle("Probe");
            row.item().setOnAction(e -> fired.incrementAndGet());
            return new ContextMenu(row.item());
        });
        // At the row's centre, in its top padding, its bottom padding and its left padding.
        double[][] spots = {{0.5, 0.5}, {0.5, 0.06}, {0.5, 0.94}, {0.03, 0.5}};
        for (double[] spot : spots) {
            int before = fired.get();
            Fx.run(() -> menu.show(Window.getWindows().getFirst(), 40, 40));
            Fx.pulse();
            Fx.pulse();
            double[] at = Fx.call(() -> {
                Node container = menu.getScene().getRoot().lookup(".menu-item");
                Bounds b = container.localToScreen(container.getBoundsInLocal());
                return new double[] {b.getMinX() + b.getWidth() * spot[0], b.getMinY() + b.getHeight() * spot[1]};
            });
            Fx.run(() -> {
                Robot robot = new Robot();
                robot.mouseMove(at[0], at[1]);
                robot.mousePress(MouseButton.PRIMARY);
                robot.mouseRelease(MouseButton.PRIMARY);
            });
            Fx.pulse();
            Fx.pulse();
            String where = spot[0] + "," + spot[1];
            assertEquals(before + 1, fired.get(), "one click at " + where + " runs the row once");
            assertFalse(Fx.call(menu::isShowing), "and closes the menu, at " + where);
        }
    }

    /** MENU-12: the rows that remove, delete or clear are drawn as dangerous, the rest not. */
    @Test
    void destructiveRowsAreDangerous(@TempDir Path dir) {
        assertTrue(MenuRow.destructive("torrent.remove"));
        assertTrue(MenuRow.destructive("torrent.removeWithData"));
        assertTrue(MenuRow.destructive("rss.removeFeed"));
        assertTrue(MenuRow.destructive("filter.deleteView"));
        assertTrue(MenuRow.destructive("debugLog.clear"));
        assertTrue(MenuRow.destructive("settings.tags.remove"));
        assertFalse(MenuRow.destructive("settings.general.removeToTrash"), "a setting, not an act");
        assertFalse(MenuRow.destructive("torrent.pauseResume"));
        assertFalse(MenuRow.destructive("view.zoomReset"));
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            assertTrue(Fx.call(() ->
                            f.window.barRowForTest("torrent.remove").item().getStyleClass())
                    .contains(MenuRow.DANGER));
            assertTrue(Fx.call(() ->
                            f.window.contextRowForTest("torrent.removeWithData").getStyleClass())
                    .contains(MenuRow.DANGER));
            assertFalse(Fx.call(() ->
                            f.window.barRowForTest("torrent.recheck").item().getStyleClass())
                    .contains(MenuRow.DANGER));
        }
        assertTrue(css("app.css").contains(".menu-item.danger .menu-item-title"));
    }

    /** MENU-18: rows padded 8 × 12, a card of radius 8 whose shadow's offset is at least its radius. */
    @Test
    void theRowAndTheCardAreTheFamilys() throws IOException {
        String app = css("app.css");
        assertTrue(app.contains(".menu-item {\n    -fx-padding: 8px 12px 8px 12px;"), "row padding");
        Matcher card = Pattern.compile(
                        "\\.context-menu \\{\\s*-fx-background-radius: 8px, 7px;\\s*-fx-effect: dropshadow\\(gaussian, [^,]+, (\\d+), [\\d.]+, 0, (\\d+)\\);")
                .matcher(app);
        assertTrue(card.find(), "the card's radius and shadow");
        assertTrue(Integer.parseInt(card.group(2)) >= Integer.parseInt(card.group(1)), "offset ≥ radius");
        assertEquals(22, MenuRow.ICON_COLUMN);
        assertEquals(8, MenuRow.TITLE_GAP);
        assertTrue(MenuRow.CHORD_GAP >= 18);
        assertEquals("Pause, Space", MenuRow.spoken(MenuRow.CHECK + "Pause", "Space"));
        assertEquals("Pause", MenuRow.spoken("Pause", ""));
    }

    private static void collect(List<MenuItem> items, List<MenuItem> out) {
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem) continue;
            out.add(item);
            if (item instanceof Menu sub) collect(sub.getItems(), out);
        }
    }

    private static String css(String name) {
        try (InputStream in = MenuRowsTest.class.getResourceAsStream("/com/torrenta/styles/" + name)) {
            // A Windows checkout writes CRLF; the rules are compared as written, with LF.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
