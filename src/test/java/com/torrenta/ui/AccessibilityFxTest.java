package com.torrenta.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Cell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeView;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ACC-02 and ACC-06 in the real window (Pauta 6.2.0). */
@FxTest
class AccessibilityFxTest {

    /**
     * ACC-02: every node the window builds that answers a click and is not a control with a
     * behaviour of its own (a button, a list, a row) is a pressable that says it is a button and
     * answers {@code FIRE}.
     */
    @Test
    void everythingThatAnswersAClickIsAButtonToAScreenReader(@TempDir Path dir) {
        // Empty: the welcome's keys show. Then with torrents: the status bar, the chips, the strip.
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            assertTrue(Fx.call(() -> clickables(f.stage.getScene().getRoot())).size() >= 8);
            Fx.run(() -> assertAllPressable(f.stage.getScene().getRoot()));
        }
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
        try (WindowFixture f = WindowFixture.open(dir.resolve("2"), engine)) {
            f.action("omnibox:is:downloading~");
            Fx.run(() -> assertAllPressable(f.stage.getScene().getRoot()));
        }
    }

    private static void assertAllPressable(Node root) {
        List<Node> found = clickables(root);
        assertFalse(found.isEmpty());
        for (Node n : found) {
            String what = n.getClass().getSimpleName() + " " + n.getStyleClass();
            assertTrue(n instanceof ActionLabel || n instanceof ActionBox, "not pressable: " + what);
            AccessibleRole role = n.getAccessibleRole();
            assertTrue(role == AccessibleRole.BUTTON || role == AccessibleRole.TOGGLE_BUTTON, what + " is " + role);
        }
    }

    private static List<Node> clickables(Node root) {
        List<Node> out = new ArrayList<>();
        collect(root, out, root);
        return out;
    }

    private static void collect(Node node, List<Node> out, Node root) {
        if (node.getOnMouseClicked() != null
                && !(node instanceof ButtonBase
                        || node instanceof Cell<?>
                        || node instanceof ListView<?>
                        || node instanceof TreeView<?>
                        || node instanceof TableView<?>)) out.add(node);
        // A control's own skin (a tab strip's arrows, a scroll bar) is the toolkit's, accessible already.
        if (node instanceof javafx.scene.control.Control && node != root) return;
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collect(child, out, root);
    }

    /** ACC-02: a press by a screen reader does what a click does; a switch answers its state. */
    @Test
    void aPressableIsPressedThroughFireAndASwitchSaysItsState() {
        Fx.run(() -> {
            int[] pressed = {0};
            ActionLabel label = new ActionLabel("Undo");
            label.setAction(() -> pressed[0]++);
            label.press();
            assertEquals(1, pressed[0]);
            boolean[] on = {false};
            label.setToggle(() -> on[0]);
            assertEquals(AccessibleRole.TOGGLE_BUTTON, label.getAccessibleRole());
            assertEquals(false, label.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            on[0] = true;
            label.stateChanged();
            assertEquals(true, label.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            ActionBox box = new ActionBox();
            box.setAction(() -> pressed[0]++);
            box.press();
            assertEquals(2, pressed[0]);
            assertEquals(AccessibleRole.BUTTON, box.getAccessibleRole());
        });
    }

    /** ACC-06: F6 walks the sidebar, the list and the details; Shift+F6 walks back. */
    @Test
    void f6WalksTheRegions(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            f.action("select-first");
            Fx.run(() -> f.window.focusRegionForTest(1));
            int start = Fx.call(f.window::regionForTest);
            f.action("focus-key:F6");
            int next = Fx.call(f.window::regionForTest);
            assertEquals(FocusRegions.step(new boolean[] {true, true, true}, start, 1), next, "F6 from " + start);
            f.action("focus-key:F6");
            f.action("focus-key:F6");
            assertEquals(start, Fx.call(f.window::regionForTest), "three regions: round again in three");
            f.action("focus-key:SHIFT+F6");
            assertEquals(
                    FocusRegions.step(new boolean[] {true, true, true}, start, -1),
                    Fx.call(f.window::regionForTest),
                    "Shift+F6 back");
            f.action("focus-key:F6");
            assertEquals(start, Fx.call(f.window::regionForTest));
        }
    }
}
