package com.torrenta.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javafx.css.Stylesheet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PERF-17 (Pauta 6.2.0): every stylesheet gets its precompiled .bss, which reads back; no toolkit. */
class StyleCompilerTest {

    private static final List<String> SHEETS = List.of(
            "app.css",
            "add-dialog.css",
            "settings.css",
            "ui-font.css",
            "editora-dark.css",
            "editora-light.css",
            "high-contrast.css");

    @Test
    void everyStylesheetIsPrecompiledAndReadsBack(@TempDir Path dir) throws Exception {
        for (String name : SHEETS) {
            try (var in = StyleCompilerTest.class.getResourceAsStream("/com/torrenta/styles/" + name)) {
                Files.write(dir.resolve(name), in.readAllBytes());
            }
        }
        List<Path> written = StyleCompiler.compile(dir);
        assertEquals(SHEETS.size(), written.size());
        for (Path bss : written) {
            assertTrue(Files.size(bss) > 0, bss.toString());
            Stylesheet binary = Stylesheet.loadBinary(bss.toUri().toURL());
            assertFalse(binary.getRules().isEmpty(), "the rules are in " + bss.getFileName());
        }
    }

    @Test
    void aSheetWhoseBinaryLosesAValueIsRefused(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("tips.css"), ".tooltip { -fx-show-delay: 400ms; }\n.x { -fx-padding: 4px; }\n");
        IOException refused = assertThrows(IOException.class, () -> StyleCompiler.compile(dir));
        assertTrue(refused.getMessage().contains("-fx-show-delay"), refused.getMessage());
        assertFalse(Files.exists(dir.resolve("tips.bss")), "no .bss left for the app to load");
    }

    @Test
    void theNamesGoBothWays() {
        assertEquals("app.bss", StyleCompiler.binaryName("app.css"));
        assertEquals("notes.txt", StyleCompiler.binaryName("notes.txt"));
        assertEquals("jar:file:/x.jar!/s/app.css", StyleCompiler.sourceOf("jar:file:/x.jar!/s/app.bss"));
        assertEquals("data:text/css,x", StyleCompiler.sourceOf("data:text/css,x"));
    }

    @Test
    void aSheetWithNoPrecompiledFormHasNone() {
        // The tests run on the classes Maven compiled, where only -Pdist writes a .bss.
        assertNull(StyleCompiler.precompiled(StyleCompilerTest.class, "/com/torrenta/styles/nothing.css"));
        assertNull(StyleCompiler.precompiled(StyleCompilerTest.class, "/com/torrenta/styles/app.txt"));
    }
}
