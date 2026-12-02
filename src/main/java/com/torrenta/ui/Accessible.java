package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Node;
import javafx.scene.Parent;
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
import javafx.scene.layout.GridPane;

/**
 * Names for a screen reader (ACC-01, Pauta 6.2.0): every control a person can reach with Tab or the
 * mouse has its own text, a {@code Label} whose {@code labelFor} is it, or its accessible text. The
 * forms are named from their labels here, once ({@link #labelForms}, {@link #label}); a control with
 * no label beside it gets {@link #name}. {@code AccessibleNamesTest} sweeps every window for one left.
 */
final class Accessible {

    private Accessible() {}

    /** Gives {@code control} {@code text} as its name, and returns it: for a list or a field with no label. */
    static <T extends Control> T name(T control, String text) {
        control.setAccessibleText(text);
        return control;
    }

    /**
     * {@code label} names the controls in {@code target} that have no name of their own: the first through
     * {@code labelFor}, any other with the label's text.
     */
    static void label(Label label, Node target) {
        boolean first = label.getLabelFor() == null;
        for (Control c : unnamedIn(target)) {
            if (first) {
                label.setLabelFor(c);
                first = false;
            } else if (label.getText() != null && !label.getText().isBlank()) {
                c.setAccessibleText(label.getText());
            }
        }
    }

    /**
     * Every form under {@code root} (a {@code GridPane} with a label in one column and what it labels in the
     * next) is named from its labels. {@code DialogFit} runs it as each dialog shows.
     */
    static void labelForms(Node root) {
        if (root instanceof GridPane grid) labelGrid(grid);
        if (root instanceof Parent p && !reachable(root)) {
            for (Node child : p.getChildrenUnmodifiable()) labelForms(child);
        }
    }

    private static void labelGrid(GridPane grid) {
        for (Node node : grid.getChildren()) {
            if (!(node instanceof Label label) || label.getLabelFor() != null) continue;
            int column = index(GridPane.getColumnIndex(label));
            int row = index(GridPane.getRowIndex(label));
            for (Node other : grid.getChildren()) {
                if (other != label
                        && index(GridPane.getColumnIndex(other)) == column + 1
                        && index(GridPane.getRowIndex(other)) == row) {
                    label(label, other);
                    break;
                }
            }
        }
    }

    private static int index(@org.jspecify.annotations.Nullable Integer i) {
        return i == null ? 0 : i;
    }

    /** The reachable controls in {@code node} (itself included) with no name, not looking inside one. */
    static List<Control> unnamedIn(Node node) {
        List<Control> out = new ArrayList<>();
        collect(node, out);
        return out;
    }

    private static void collect(Node node, List<Control> out) {
        if (node instanceof ScrollBar) return;
        if (reachable(node)) {
            Control c = (Control) node;
            if (!named(c)) out.add(c);
            return;
        }
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collect(child, out);
    }

    /** The kinds of control a person focuses or clicks: buttons and toggles, fields, pickers, lists. */
    static boolean reachable(Node node) {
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

    /** Whether {@code c} has a name of its own: its accessible text, or a labelled control's text. */
    static boolean named(Control c) {
        String accessible = c.getAccessibleText();
        if (accessible != null && !accessible.isBlank()) return true;
        return c instanceof Labeled l && l.getText() != null && !l.getText().isBlank();
    }
}
