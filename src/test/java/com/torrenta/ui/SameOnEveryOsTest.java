package com.torrenta.ui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.torrenta.Os;
import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The window has the same commands, menu rows and settings pages on Windows, macOS and Linux
 * (OS-01, OS-03, Pauta 6.2.0): built once as each, through {@link Os#overrideForTest}.
 */
@FxTest
class SameOnEveryOsTest {

    @AfterEach
    void backToThisMachine() {
        Os.clearOverride();
    }

    @Test
    void theCommandsTheMenusAndTheSettingsPagesAreTheSameAsEachOs(@TempDir Path dir) throws Exception {
        Map<Os.Kind, List<String>> commands = new LinkedHashMap<>();
        Map<Os.Kind, List<String>> menus = new LinkedHashMap<>();
        Map<Os.Kind, String> settingsRows = new LinkedHashMap<>();
        for (Os.Kind kind : Os.Kind.values()) {
            Os.overrideForTest(kind);
            Path own = Files.createDirectories(dir.resolve(kind.name()));
            try (WindowFixture f = WindowFixture.open(own, new FakeEngine())) {
                commands.put(kind, Fx.call(f.window::commandIds));
                menus.put(kind, Fx.call(f.window::menuRowsForTest));
                f.action("settings");
                settingsRows.put(kind, Fx.call(f.window::settingsRowsForTest));
                f.action("settings-close");
            }
        }
        for (Os.Kind kind : Os.Kind.values()) {
            assertEquals(commands.get(Os.Kind.LINUX), commands.get(kind), "commands as " + kind);
            assertEquals(menus.get(Os.Kind.LINUX), menus.get(kind), "menu rows as " + kind);
            // Every page's rows: the metered row is disabled on macOS, never left out (OS-01).
            assertEquals(settingsRows.get(Os.Kind.LINUX), settingsRows.get(kind), "settings rows as " + kind);
        }
        assertTrue(settingsRows.get(Os.Kind.MAC).contains(com.torrenta.i18n.Messages.tr("settings.speed.onMetered")));
    }

    @Test
    void theOsIsReadInOnePlaceAndOverridden() {
        assertEquals(Os.Kind.MAC, Os.parse("Mac OS X"));
        assertEquals(Os.Kind.MAC, Os.parse("Darwin"), "not Windows for the win in it");
        assertEquals(Os.Kind.WINDOWS, Os.parse("Windows 11"));
        assertEquals(Os.Kind.LINUX, Os.parse("Linux"));
        assertEquals(Os.Kind.LINUX, Os.parse("FreeBSD"), "anything else runs as Linux");
        Os.overrideForTest(Os.Kind.WINDOWS);
        assertEquals(true, Os.isWindows());
        assertEquals(Os.Kind.WINDOWS, Os.parse(Os.name()));
        assertEquals("NUL", Os.nullDevice().getPath());
    }
}
