package com.torrenta.ui;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * QUAL-13 (Pauta 6.2.0): every switch, number and choice on every Settings page survives a restart.
 * Each is changed as a person would (a box ticked, the next choice picked, a number stepped up), the
 * settings are written, and a Settings window on a fresh {@code Settings} read from the same folder
 * shows every control as it was left. Text fields are their pages' own tests' (each has a rule).
 */
@FxTest
class SettingsRoundTripFxTest {

    /** Rows whose control reaches outside the test: the login entry is the system's, not the file's. */
    private static final Set<String> OUTSIDE = Set.of(tr("settings.general.autostart"));

    /** Pages that keep nothing of their own in the settings file, or connect to something when changed. */
    private static final Set<SettingsWindow.Category> SKIPPED = Set.of(SettingsWindow.Category.SYNC);

    @Test
    void everySwitchNumberAndChoiceSurvivesARestart(@TempDir Path dir) {
        Map<String, String> defaults;
        Map<String, String> changed;
        SettingsFixture first = SettingsFixture.open(dir);
        try {
            defaults = snapshot(first);
            for (SettingsWindow.Category page : SettingsWindow.Category.values()) {
                if (SKIPPED.contains(page)) continue;
                first.page(page);
                Fx.run(() -> change(first));
                Fx.pulse();
                Fx.run(first.window::closeDialogsForCapture);
            }
            changed = snapshot(first);
            first.saved(); // flushed: the restart reads the file
        } finally {
            Fx.closeAll();
        }

        int differ = 0;
        for (Map.Entry<String, String> e : changed.entrySet())
            if (!e.getValue().equals(defaults.get(e.getKey()))) differ++;
        assertTrue(differ > 60, "controls changed: " + differ + " of " + changed.size());

        SettingsFixture second = SettingsFixture.reopen(dir);
        try {
            Map<String, String> after = snapshot(second);
            List<String> lost = changed.keySet().stream()
                    .filter(k -> !changed.get(k).equals(after.get(k)))
                    .map(k -> k + ": left " + changed.get(k) + ", back " + after.get(k))
                    .toList();
            assertEquals(List.of(), lost, "every control as it was left");
            assertEquals(changed.keySet(), after.keySet(), "the same controls");
        } finally {
            Fx.closeAll();
        }
    }

    /** Every control's value on every page, by page, row title and place in the row. */
    private static Map<String, String> snapshot(SettingsFixture f) {
        Map<String, String> out = new LinkedHashMap<>();
        for (SettingsWindow.Category page : SettingsWindow.Category.values()) {
            if (SKIPPED.contains(page)) continue;
            f.page(page);
            out.putAll(Fx.call(() -> read(f, page)));
        }
        return out;
    }

    private static Map<String, String> read(SettingsFixture f, SettingsWindow.Category page) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<Node>> row : rows(f).entrySet()) {
            int n = 0;
            for (Node control : row.getValue()) {
                String key = page + " / " + row.getKey() + " #" + n++;
                switch (control) {
                    case CheckBox box -> out.put(key, String.valueOf(box.isSelected()));
                    case ChoiceBox<?> choice -> out.put(key, String.valueOf(choice.getValue()));
                    case ComboBox<?> combo -> out.put(key, String.valueOf(combo.getValue()));
                    case Spinner<?> spinner -> out.put(key, String.valueOf(spinner.getValue()));
                    default -> {}
                }
            }
        }
        return out;
    }

    /** Ticks every box, picks every choice's next item and steps every number up, on the page shown. */
    private static void change(SettingsFixture f) {
        for (List<Node> controls : rows(f).values()) {
            for (Node control : controls) {
                if (control.isDisabled()) continue;
                switch (control) {
                    case CheckBox box -> box.fire();
                    case ChoiceBox<?> choice -> {
                        int size = choice.getItems().size();
                        if (size > 1)
                            choice.getSelectionModel()
                                    .select((choice.getSelectionModel().getSelectedIndex() + 1) % size);
                    }
                    case ComboBox<?> combo -> {
                        int size = combo.getItems().size();
                        if (size > 1)
                            combo.getSelectionModel()
                                    .select((combo.getSelectionModel().getSelectedIndex() + 1) % size);
                    }
                    case Spinner<?> spinner -> spinner.increment(1);
                    default -> {}
                }
            }
        }
    }

    /** The page's rows by title, each with its switches, choices and numbers in order. FX thread. */
    private static Map<String, List<Node>> rows(SettingsFixture f) {
        Map<String, List<Node>> out = new LinkedHashMap<>();
        for (HBox row : Modals.all(
                f.window.scene().getRoot(), HBox.class, h -> h.getStyleClass().contains("settings-row"))) {
            if (!row.isVisible() || !(row.getChildren().getFirst() instanceof VBox text)) continue;
            if (!(text.getChildren().getFirst() instanceof Label name) || OUTSIDE.contains(name.getText())) continue;
            List<Node> controls = new java.util.ArrayList<>();
            for (Node child : row.getChildren().subList(1, row.getChildren().size()))
                controls.addAll(Modals.all(
                        child,
                        Node.class,
                        n -> n instanceof CheckBox
                                || n instanceof ChoiceBox
                                || n instanceof ComboBox
                                || n instanceof Spinner));
            if (!controls.isEmpty()) out.putIfAbsent(name.getText(), controls);
        }
        return out;
    }
}
