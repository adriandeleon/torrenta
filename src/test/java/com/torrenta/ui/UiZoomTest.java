package com.torrenta.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import com.torrenta.store.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The interface zoom (WIN-12) and the menus' sizes following it (MENU-16). */
@FxTest
class UiZoomTest {

    @AfterEach
    void backToTheDefault() {
        Fx.run(() -> UiZoom.apply(Settings.DEFAULT_UI_ZOOM));
    }

    @Test
    void everyPixelLengthIsScaledAndNothingElse() {
        String css = ".a { -fx-font-size: 13px; -fx-padding: 4 8 4 8; -fx-pref-width: 22px; }\n"
                + ".b-12px { -fx-background-color: #12px34; } .c { -fx-translate-x: -2.5px; }";
        String scaled = UiZoom.scale(css, 150);
        assertTrue(scaled.contains("-fx-font-size: 19.5px"), scaled);
        assertTrue(scaled.contains("-fx-pref-width: 33px"), scaled);
        assertTrue(scaled.contains("-fx-translate-x: -3.75px"), scaled);
        assertTrue(scaled.contains("-fx-padding: 4 8 4 8"), "a bare number is left alone");
        assertTrue(scaled.contains(".b-12px"), "a selector is no length");
        assertEquals(css, UiZoom.scale(css, 100));
        assertEquals(110, UiZoom.in(100));
        assertEquals(Settings.MAX_UI_ZOOM, UiZoom.in(Settings.MAX_UI_ZOOM));
        assertEquals(Settings.MIN_UI_ZOOM, UiZoom.out(Settings.MIN_UI_ZOOM));
        assertTrue(UiZoom.dataUrl(".a{}").startsWith("data:text/css;base64,"));
    }

    @Test
    void zoomingInScalesEveryWindowAndTheMenusAndIsKept(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            f.action("view.zoomIn");
            // Scaled off the FX thread, then swapped in (PERF-01).
            Fx.waitUntil("the zoom applied", () -> Fx.call(UiZoom::percent) == 110);
            assertEquals(110, Fx.call(f.settings::uiZoom), "kept for the next start");
            assertTrue(
                    Fx.call(() ->
                            f.stage.getScene().getStylesheets().stream().anyMatch(s -> s.startsWith("data:text/css"))),
                    "the window's sheets were swapped");
            f.action("select-first");
            f.action("context-menu");
            Fx.pulse();
            List<Double> titles = new ArrayList<>();
            Fx.run(() -> {
                for (Window w : List.copyOf(Window.getWindows())) {
                    if (!(w instanceof ContextMenu menu) || !menu.isShowing()) continue;
                    for (Node n : menu.getScene().getRoot().lookupAll(".label"))
                        if (n instanceof Label l
                                && l.getParent() != null
                                && l.getParent().getStyleClass().contains("menu-item")
                                && !l.getStyleClass().contains("accelerator-text"))
                            titles.add(l.getFont().getSize());
                    menu.hide();
                }
            });
            assertFalse(titles.isEmpty());
            for (double size : titles) assertEquals(14 * 1.1, size, 0.01, "the menus follow the zoom");
            f.action("view.zoomReset");
            Fx.waitUntil("the zoom back", () -> Fx.call(UiZoom::percent) == 100);
            assertFalse(
                    Fx.call(() ->
                            f.stage.getScene().getStylesheets().stream().anyMatch(s -> s.startsWith("data:text/css"))),
                    "the bundled sheets again");
            f.action("view.zoomOut");
            assertEquals(90, Fx.call(f.settings::uiZoom));
            Fx.waitUntil("the zoom out applied", () -> Fx.call(UiZoom::percent) == 90);
        }
    }
}
