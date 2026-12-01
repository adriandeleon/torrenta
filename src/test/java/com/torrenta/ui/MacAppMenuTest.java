package com.torrenta.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** macOS's application menu items (ABOUT-01, WIN-15): the title rule, and nothing done elsewhere. */
@ExtendWith(FxToolkit.class)
class MacAppMenuTest {

    @Test
    void theSettingsRowShowsItsChordInWordsOrNothing() {
        assertEquals("Settings…   ⌘,", MacAppMenu.title("Settings…", "⌘,"));
        assertEquals("Settings…", MacAppMenu.title("Settings…", ""));
    }

    @Test
    @DisabledOnOs(OS.MAC)
    void offMacOsThereIsNoApplicationMenuToAddTo() {
        String said = Fx.call(() -> MacAppMenu.install("About Torrenta", () -> {}, () -> "Settings…", () -> {}));
        assertTrue(said.startsWith("none"), said);
        Fx.run(MacAppMenu::refresh); // nothing installed: nothing to write
    }
}
