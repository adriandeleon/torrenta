package com.torrenta.ui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Debug Log's Export writes the log as it stands and says where (DIAG-03). */
@FxTest
class DebugLogExportTest {

    @Test
    void exportWritesTheLogAndSaysWhere(@TempDir Path dir) throws Exception {
        DebugLog.note("a line to export");
        Path out = dir.resolve(DebugLogWindow.exportName(LocalDateTime.of(2026, 12, 1, 9, 30)));
        assertEquals("torrenta-debug-2026-12-01-0930.log", out.getFileName().toString());
        DebugLogWindow window = Fx.call(() -> new DebugLogWindow(new Stage(), () -> {}));
        Fx.run(() -> window.exportTo(out));
        // Written on a virtual thread (PERF-01): the line says so once it has.
        Fx.waitUntil("the export", () -> Fx.call(window::pathLine).contains(out.toString()));
        String said = Fx.call(window::pathLine);
        assertEquals(DebugLog.text(), Files.readString(out));
        assertTrue(Files.readString(out).contains("a line to export"));
        assertTrue(said.contains(out.toString()), said);
        DebugLogWindow other = Fx.call(() -> new DebugLogWindow(new Stage(), () -> {}));
        Fx.run(() -> other.exportTo(dir.resolve("no-such-folder/x.log")));
        Fx.waitUntil("the failure said", () -> Fx.call(other::pathLine).contains("no-such-folder"));
        String failed = Fx.call(other::pathLine);
        assertTrue(failed.contains("no-such-folder"), failed);
    }
}
