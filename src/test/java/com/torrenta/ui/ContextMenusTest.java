package com.torrenta.ui;

import java.nio.file.Path;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One right-click menu at a time, closed by a press anywhere, opened from the keyboard (MENU-06, -07, -09). */
@FxTest
class ContextMenusTest {

    @SuppressWarnings("unchecked")
    private static TableView<TorrentRow> table(WindowFixture f) {
        return (TableView<TorrentRow>) f.stage.getScene().getRoot().lookup(".table-view");
    }

    private static MouseEvent press(Node on) {
        Bounds b = on.localToScreen(on.getBoundsInLocal());
        double x = b.getMinX() + 5, y = b.getMinY() + 5;
        return new MouseEvent(
                MouseEvent.MOUSE_PRESSED,
                5,
                5,
                x,
                y,
                MouseButton.PRIMARY,
                1,
                false,
                false,
                false,
                false,
                true,
                false,
                false,
                false,
                false,
                false,
                null);
    }

    @Test
    void aPressInsideTheListClosesItsMenuAndASecondMenuClosesTheFirst(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, MainWindowCommandsTest.twoTorrents())) {
            f.action("select-all");
            f.action("context-menu");
            Fx.waitUntil("the list's menu", () -> ContextMenus.showing() != null);
            ContextMenu listMenu = ContextMenus.showing();
            // A press in the very control the menu was opened on, which stock auto-hide ignores.
            Fx.run(() -> table(f).fireEvent(press(table(f))));
            Fx.pulse();
            assertFalse(Fx.call(listMenu::isShowing), "closed by a press inside its own list");

            ContextMenu other = Fx.call(() -> ContextMenus.register(new ContextMenu(new MenuItem("x"))));
            Fx.run(() -> listMenu.show(f.stage));
            Fx.pulse();
            Fx.run(() -> other.show(f.stage));
            Fx.pulse();
            assertTrue(Fx.call(other::isShowing));
            assertFalse(Fx.call(listMenu::isShowing), "one right-click menu at a time");
            Fx.run(other::hide);
        }
    }

    @Test
    void theKeyboardOpensTheSelectedRowsMenuBelowIt(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, MainWindowCommandsTest.twoTorrents())) {
            f.action("select-rows:1");
            Fx.run(() -> {
                TableView<TorrentRow> t = table(f);
                t.requestFocus();
                t.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null));
            });
            Fx.waitUntil("the row's menu", () -> ContextMenus.showing() != null);
            ContextMenu menu = ContextMenus.showing();
            assertNotNull(menu);
            assertEquals(table(f).getContextMenu(), menu);
            // Shown on the selected row (JavaFX may move a tall menu up to fit the screen).
            Object anchor = Fx.call(() -> menu.getProperties().get(ContextMenus.KEYBOARD_ANCHOR));
            assertTrue(
                    anchor instanceof javafx.scene.control.TableRow<?> r && r.getIndex() == 1, String.valueOf(anchor));
            Fx.run(menu::hide);
        }
    }
}
