package com.torrenta.ui;

import java.nio.file.Path;

import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The first window builds only what it shows; the Settings, Event Log and Statistics windows wait for their first opening (PERF-14). */
@FxTest
class FirstFrameTest {

    @Test
    void theSideWindowsAreBuiltWhenFirstOpenedNotBefore(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            assertEquals("", Fx.call(f.window::sideWindowsBuilt), "none before anything opens them");
            f.action("view.eventLog");
            assertEquals("log", Fx.call(f.window::sideWindowsBuilt));
            f.action("settings");
            assertTrue(Fx.call(f.window::sideWindowsBuilt).contains("settings"));
            f.action("settings-close");
            f.action("stats");
            assertTrue(Fx.call(f.window::sideWindowsBuilt).contains("stats"));
        }
    }
}
