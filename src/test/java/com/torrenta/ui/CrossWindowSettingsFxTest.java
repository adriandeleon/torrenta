package com.torrenta.ui;

import java.nio.file.Path;

import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.torrenta.i18n.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * SET-05 (Pauta 6.2.0): a setting changed in one window reaches every other open window at once. The
 * main window's View → row density, run while Settings is open on its General page, shows in that
 * page's Density row without the page being opened again.
 */
@FxTest
class CrossWindowSettingsFxTest {

    /** A change made in the Settings window itself leaves its controls as they are: no reload under the person. */
    @Test
    void aChangeMadeHereDoesNotReloadThisWindow(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("settings");
            SettingsWindow settings = Fx.call(f.window::settingsWindowForTest);
            Fx.run(() -> settings.selectPageForCapture(SettingsWindow.Category.GENERAL.name()));
            Fx.pulse();
            ChoiceBox<?> density = Fx.call(() -> densityRow(settings));
            int reloads = Fx.call(settings::reloadsForTest);
            Fx.run(() -> density.getSelectionModel().selectNext());
            f.settings.flush();
            Fx.pulse();
            Fx.pulse();
            assertEquals(f.settings.density(), Fx.call(() -> ((Density) density.getValue()).id()));
            assertEquals(reloads, Fx.call(settings::reloadsForTest), "not reloaded");
        }
    }

    @Test
    void theMainWindowsChangeShowsInAnOpenSettingsWindow(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("settings");
            SettingsWindow settings = Fx.call(f.window::settingsWindowForTest);
            Fx.run(() -> settings.selectPageForCapture(SettingsWindow.Category.GENERAL.name()));
            Fx.pulse();
            ChoiceBox<?> density = Fx.call(() -> densityRow(settings));
            Object before = Fx.call(density::getValue);

            // The person switches the rows from the main window's View menu.
            f.action("view.toggleDensity");

            Fx.waitUntil("the Settings window to show the new density", () -> !before.equals(density.getValue()));
            assertNotEquals(before, Fx.call(density::getValue));
            assertEquals(f.settings.density(), Fx.call(() -> ((Density) density.getValue()).id()));
        }
    }

    private static ChoiceBox<?> densityRow(SettingsWindow window) {
        String title = tr("settings.general.density");
        for (HBox row : Modals.all(
                window.scene().getRoot(), HBox.class, h -> h.getStyleClass().contains("settings-row"))) {
            if (row.getChildren().getFirst() instanceof VBox text
                    && text.getChildren().getFirst() instanceof Label name
                    && title.equals(name.getText()))
                return (ChoiceBox<?>) row.getChildren().get(1);
        }
        throw new AssertionError("no Density row");
    }
}
