package com.torrenta.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThemeTest {

    @Test
    void everyThemeResolvesToAStylesheetUrl() {
        for (Theme theme : Theme.values()) {
            String sheet = theme.stylesheet();
            // A full URL, not AtlantaFX's bare class-path path: a runtime switch needs the former.
            assertTrue(sheet.startsWith("jar:") || sheet.startsWith("file:"), theme + " -> " + sheet);
            // The precompiled form where there is one (AtlantaFX ships its own; -Pdist makes ours, PERF-17),
            // and the source beside it, which a zoom scales.
            assertTrue(sheet.endsWith(theme.id() + ".css") || sheet.endsWith(theme.id() + ".bss"), sheet);
            assertTrue(StyleCompiler.sourceOf(sheet).endsWith(theme.id() + ".css"), sheet);
        }
    }

    @Test
    void threePairsAndHighContrast() {
        assertEquals(7, Theme.values().length);
        assertEquals(
                4, java.util.Arrays.stream(Theme.values()).filter(Theme::isDark).count());
        assertEquals("High Contrast", Theme.HIGH_CONTRAST.displayName());
        assertEquals("Cupertino Dark", Theme.CUPERTINO_DARK.displayName());
        assertEquals("Cupertino Dark", Theme.CUPERTINO_DARK.toString(), "the ChoiceBox shows the name");
        assertFalse(Theme.NORD_LIGHT.isDark());
    }

    @Test
    void byIdFallsBackForAnythingUnknown() {
        assertSame(Theme.NORD_DARK, Theme.byId("nord-dark", Theme.DEFAULT));
        assertSame(Theme.DEFAULT, Theme.byId("", Theme.DEFAULT));
        assertSame(Theme.DEFAULT, Theme.byId("dracula", Theme.DEFAULT));
        assertSame(Theme.DEFAULT, Theme.byId(null, Theme.DEFAULT));
        assertSame(Theme.EDITORA_DARK, Theme.DEFAULT);
    }
}
