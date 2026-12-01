package com.torrenta.ui;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import javafx.collections.ListChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Cell;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import org.jspecify.annotations.Nullable;

/**
 * The window's right-click menus, held to the family's three rules (Pauta 6.2.0):
 *
 * <ul>
 *   <li>MENU-06: one at a time. A menu {@link #register}ed here hides every other registered one
 *       as it shows.
 *   <li>MENU-07: a press anywhere outside it closes it, inside the control it was opened on too,
 *       which JavaFX's own auto-hide ignores. A mouse-press filter on every stage's scene ({@link
 *       #installEverywhere}) hides the showing menu and lets the press through, so a click still
 *       selects and a right-click opens the next menu at once.
 *   <li>MENU-09: the Menu key and Shift+F10 open the selected row's menu, scrolled into view and
 *       anchored to the row ({@link #keyboardOpensTheSelectedRow}). JavaFX raises the request for
 *       both keys, the same on every OS.
 * </ul>
 *
 * Drop-downs opened by a plain click (the menu bar, a menu button such as the detail pane's ···)
 * are not registered and keep the stock behaviour.
 */
final class ContextMenus {

    /** The menu's property holding the row a keyboard request showed it on. */
    static final String KEYBOARD_ANCHOR = "torrenta.keyboardAnchor";

    private static final Set<ContextMenu> REGISTERED = Collections.newSetFromMap(new WeakHashMap<>());

    private static boolean installed;

    private ContextMenus() {}

    /** {@code menu}, now one of the app's right-click menus; returned for chaining. FX thread. */
    static ContextMenu register(ContextMenu menu) {
        if (REGISTERED.add(menu)) {
            menu.addEventHandler(WindowEvent.WINDOW_SHOWING, e -> hideAllBut(menu));
        }
        return menu;
    }

    /** Hides every registered menu showing but {@code keep}. */
    static void hideAllBut(@Nullable ContextMenu keep) {
        for (ContextMenu other : java.util.List.copyOf(REGISTERED)) {
            if (other != keep && other.isShowing()) other.hide();
        }
    }

    /** The registered menu showing now, if any: the tests'. */
    static @Nullable ContextMenu showing() {
        for (ContextMenu m : java.util.List.copyOf(REGISTERED)) if (m.isShowing()) return m;
        return null;
    }

    /** FX thread, once: every stage, open now or later, gets the press filter (MENU-07). */
    static void installEverywhere() {
        if (installed) return;
        installed = true;
        for (Window w : Window.getWindows()) watch(w);
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) for (Window w : change.getAddedSubList()) watch(w);
        });
    }

    private static void watch(Window window) {
        // A popup is the menu itself, or another drop-down: a press in it is inside.
        if (!(window instanceof Stage)) return;
        if (window.getScene() != null) filter(window.getScene());
        window.sceneProperty().addListener((o, was, now) -> {
            if (now != null) filter(now);
        });
    }

    private static final Object FILTERED = new Object();

    private static void filter(Scene scene) {
        if (scene.getProperties().putIfAbsent(ContextMenus.class, FILTERED) != null) return;
        // Not consumed: the press goes on to select, or to open the next menu.
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> hideAllBut(null));
    }

    /**
     * {@code control}'s rows answer the Menu key and Shift+F10 (MENU-09): the selected row scrolled
     * into view, then its menu (the row's own, else the control's) shown below it. With no row
     * selected the request is left as it was.
     */
    static void keyboardOpensTheSelectedRow(Control control) {
        control.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, e -> {
            if (!e.isKeyboardTrigger() || e.isConsumed()) return;
            int index = selectedIndex(control);
            if (index < 0) return;
            e.consume();
            scrollTo(control, index);
            control.applyCss();
            control.layout();
            IndexedCell<?> row = rowAt(control, index);
            ContextMenu menu =
                    row != null && row.getContextMenu() != null ? row.getContextMenu() : control.getContextMenu();
            if (menu == null) return;
            Node anchor = row != null ? row : control;
            // What it was shown on, for a test: JavaFX may move a tall menu to fit the screen.
            menu.getProperties().put(KEYBOARD_ANCHOR, anchor);
            Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
            if (b == null) menu.show(anchor, Side.BOTTOM, 0, 0);
            else menu.show(anchor, b.getMinX() + 12, b.getMaxY());
        });
    }

    private static int selectedIndex(Control control) {
        if (control instanceof TableView<?> t) return t.getSelectionModel().getSelectedIndex();
        if (control instanceof TreeTableView<?> t) return t.getSelectionModel().getSelectedIndex();
        if (control instanceof TreeView<?> t) return t.getSelectionModel().getSelectedIndex();
        if (control instanceof ListView<?> l) return l.getSelectionModel().getSelectedIndex();
        return -1;
    }

    private static void scrollTo(Control control, int index) {
        if (control instanceof TableView<?> t) t.scrollTo(index);
        else if (control instanceof TreeTableView<?> t) t.scrollTo(index);
        else if (control instanceof TreeView<?> t) t.scrollTo(index);
        else if (control instanceof ListView<?> l) l.scrollTo(index);
    }

    /** The row cell drawing {@code index} now, after the scroll's layout; null if none does. */
    private static @Nullable IndexedCell<?> rowAt(Control control, int index) {
        String row = control instanceof TableView<?>
                ? ".table-row-cell"
                : control instanceof TreeTableView<?>
                        ? ".tree-table-row-cell"
                        : control instanceof TreeView<?> ? ".tree-cell" : ".list-cell";
        for (Node n : control.lookupAll(row)) {
            if (n instanceof IndexedCell<?> cell && cell.getIndex() == index && !((Cell<?>) cell).isEmpty())
                return cell;
        }
        return null;
    }
}
