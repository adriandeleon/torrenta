package com.torrenta.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;

/**
 * The rule ACC-01 (Pauta 6.2.0) holds every window to: each control a person can reach with Tab or
 * the mouse has a name a screen reader reads — its own text, a {@code Label} whose {@code labelFor}
 * is it, or its accessible text. A control's own insides (a spinner's field, a list's cells, a combo
 * box's button) are its, so the walk does not go into them.
 */
final class AccessibleNames {

    private AccessibleNames() {}

    /** The controls a person can reach and a screen reader cannot name, as {@code Type#id.class < parent…}. */
    static List<String> unnamed(Scene scene) {
        Set<Node> labelled = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Control> reachable = new ArrayList<>();
        List<javafx.scene.control.IndexedCell<?>> cells = new ArrayList<>();
        walk(scene.getRoot(), labelled, reachable, cells);
        List<String> out = new ArrayList<>();
        for (javafx.scene.control.IndexedCell<?> cell : cells) {
            if (!readsAsSomething(cell)) out.add("cell " + describe(cell));
        }
        for (Control c : reachable) {
            if (c.isMouseTransparent()) continue;
            if (named(c) || labelled.contains(c)) continue;
            out.add(describe(c));
        }
        return out;
    }

    private static void walk(
            Node node, Set<Node> labelled, List<Control> reachable, List<javafx.scene.control.IndexedCell<?>> cells) {
        if (node instanceof Label l && l.getLabelFor() != null) labelled.add(l.getLabelFor());
        if (node instanceof ScrollBar) return;
        if (node instanceof javafx.scene.control.IndexedCell<?> cell) {
            if (!cell.isEmpty() && cell.getItem() != null && cell.isVisible()) cells.add(cell);
            return;
        }
        if (reachable(node)) {
            reachable.add((Control) node);
            // A list's own insides are its; its cells are rows a screen reader reads, looked at apart.
            if (!(node instanceof ListView<?>
                    || node instanceof TableView<?>
                    || node instanceof TreeView<?>
                    || node instanceof TreeTableView<?>)) return;
        }
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) walk(child, labelled, reachable, cells);
        }
    }

    /** The kinds of control a person focuses or clicks: buttons and toggles, fields, pickers, lists. */
    private static boolean reachable(Node node) {
        return node instanceof ButtonBase
                || node instanceof TextInputControl
                || node instanceof ComboBoxBase<?>
                || node instanceof ChoiceBox<?>
                || node instanceof Spinner<?>
                || node instanceof Slider
                || node instanceof ListView<?>
                || node instanceof TableView<?>
                || node instanceof TreeView<?>
                || node instanceof TreeTableView<?>;
    }

    /**
     * What JavaFX's {@code Labeled} gives a screen reader for a row: its accessible text, else its text, else
     * its graphic's accessible text (a {@code Labeled} graphic's text). A row that lays out its own nodes
     * reads as nothing unless it says something itself.
     */
    private static boolean readsAsSomething(javafx.scene.control.IndexedCell<?> cell) {
        if (present(cell.getAccessibleText()) || present(cell.getText())) return true;
        if (cell instanceof javafx.scene.control.TableRow<?> || cell instanceof javafx.scene.control.TreeTableRow<?>)
            return true; // a table's row is read through its cells
        Node graphic = cell.getGraphic();
        if (graphic == null) return true; // a cell with nothing in it, such as an unused column's
        if (present(graphic.getAccessibleText())) return true;
        return graphic instanceof Labeled l && present(l.getText());
    }

    private static boolean present(@org.jspecify.annotations.Nullable String s) {
        return s != null && !s.isBlank();
    }

    private static boolean named(Control c) {
        String accessible = c.getAccessibleText();
        if (accessible != null && !accessible.isBlank()) return true;
        return c instanceof Labeled l && l.getText() != null && !l.getText().isBlank();
    }

    private static String describe(Node node) {
        StringBuilder path = new StringBuilder(one(node));
        Node up = node.getParent();
        for (int i = 0; up != null && i < 4; i++, up = up.getParent())
            path.append(" < ").append(one(up));
        return path.toString();
    }

    private static String one(Node node) {
        String id = node.getId() == null ? "" : "#" + node.getId();
        String classes = String.join(".", node.getStyleClass());
        return node.getClass().getSimpleName() + id + (classes.isEmpty() ? "" : "." + classes);
    }

    /**
     * MENU-05: the lists, tables and trees in {@code scene} with no right-click menu, as {@code Type.class
     * < parent…}. A list that only navigates (the sidebars, a palette's) is left out, as the rule leaves it.
     */
    static List<String> listsWithoutMenu(Scene scene) {
        List<String> out = new ArrayList<>();
        collectLists(scene.getRoot(), out);
        return out;
    }

    private static final List<String> NAVIGATION = List.of("palette-list", "settings-sidebar", "sidebar-tree");

    private static void collectLists(Node node, List<String> out) {
        boolean list = node instanceof ListView<?>
                || node instanceof TableView<?>
                || node instanceof TreeView<?>
                || node instanceof TreeTableView<?>;
        if (list) {
            Control c = (Control) node;
            if (c.getContextMenu() == null && c.getStyleClass().stream().noneMatch(NAVIGATION::contains))
                out.add(describe(c));
            return;
        }
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collectLists(child, out);
    }
}
