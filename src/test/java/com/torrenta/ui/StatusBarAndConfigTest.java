package com.torrenta.ui;

import java.nio.file.Files;
import java.nio.file.Path;

import com.torrenta.engine.FakeEngine;
import com.torrenta.store.ConfigArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The status bar (WIN-01) and the configuration's export and import (SET-12), in the window. */
@FxTest
class StatusBarAndConfigTest {

    @Test
    void theStatusBarShowsWithTheEchoAreaFirstAndCanBeHidden(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            assertTrue(Fx.call(f.window::statusBarShowing));
            assertEquals("status-message", Fx.call(f.window::statusBarOrder).getFirst());
            f.action("view.toggleStatusBar");
            assertFalse(Fx.call(f.window::statusBarShowing));
            assertFalse(Fx.call(f.settings::statusBar), "kept");
            f.action("view.toggleStatusBar");
            assertTrue(Fx.call(f.window::statusBarShowing));
        }
    }

    @Test
    void exportWritesTheZipAndImportStagesItForTheNextStart(@TempDir Path dir) throws Exception {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            Path zip = dir.resolve("out").resolve("torrenta-config-test.zip");
            Files.createDirectories(zip.getParent());
            f.action("config-export:" + zip);
            Fx.waitUntil("the zip written", () -> Files.exists(zip));
            f.action("config-import:" + zip);
            Fx.waitUntil("the import staged", () -> ConfigArchive.pending(dir));
        }
    }
}
