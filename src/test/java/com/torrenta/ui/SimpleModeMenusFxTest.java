package com.torrenta.ui;

import java.nio.file.Path;

import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MENU-04 (Pauta 6.2.0): Simple mode lays out a shorter menu, and the menus are laid out again only
 * when the mode changes, never on an Appearance change that leaves it alone.
 */
@FxTest
class SimpleModeMenusFxTest {

    @Test
    void theMenusAreLaidOutAgainOnlyWhenTheModeChanges(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            int start = Fx.call(f.window::simplePassesForTest);
            Fx.run(f.window::applyAppearanceForTest);
            Fx.run(f.window::applyAppearanceForTest);
            assertEquals(start, Fx.call(f.window::simplePassesForTest), "the mode did not change");

            f.action("view.toggleSimple");
            assertEquals(start + 1, Fx.call(f.window::simplePassesForTest), "on");
            Fx.run(f.window::applyAppearanceForTest);
            assertEquals(start + 1, Fx.call(f.window::simplePassesForTest));
            f.action("view.toggleSimple");
            assertEquals(start + 2, Fx.call(f.window::simplePassesForTest), "off");
        }
    }
}
