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
        String said = Fx.call(() -> {
            DebugLogWindow window = new DebugLogWindow(new Stage(), () -> {});
            window.exportTo(out);
            return window.pathLine();
        });
        assertEquals(DebugLog.text(), Files.readString(out));
        assertTrue(Files.readString(out).contains("a line to export"));
        assertTrue(said.contains(out.toString()), said);
        String failed = Fx.call(() -> {
            DebugLogWindow window = new DebugLogWindow(new Stage(), () -> {});
            window.exportTo(dir.resolve("no-such-folder/x.log"));
            return window.pathLine();
        });
        assertTrue(failed.contains("no-such-folder"), failed);
    }
}
