package com.torrenta.ui;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.torrenta.engine.EngineEvent.Level;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** MLOG-05 (Pauta 6.2.0): a status message's severity comes from its key. */
class StatusSeverityTest {

    @Test
    void theLastSegmentNamesTheSeverity() {
        assertEquals(Level.ERROR, StatusSeverity.ofKey("status.labelsWriteFailed"));
        assertEquals(Level.ERROR, StatusSeverity.ofKey("status.undo.failed"));
        assertEquals(Level.ERROR, StatusSeverity.ofKey("status.uncaughtError"));
        assertEquals(Level.WARNING, StatusSeverity.ofKey("status.player.cannotFind"));
        assertEquals(Level.WARNING, StatusSeverity.ofKey("status.addInvalid"));
        assertEquals(Level.INFO, StatusSeverity.ofKey("status.added"));
        assertEquals(Level.INFO, StatusSeverity.ofKey("status.failed.done"), "the last segment only");
        assertEquals(Level.INFO, StatusSeverity.ofKey("dialog.add.failed"), "status.* keys only");
    }

    /** Every key the window says through {@code say} is in the catalogue, so its severity is a name, not a guess. */
    @Test
    void everyKeySaidIsInTheCatalogue() throws IOException {
        Properties english = new Properties();
        try (var in = StatusSeverityTest.class.getResourceAsStream("/com/torrenta/i18n/messages.properties")) {
            english.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        String source = Files.readString(Path.of("src/main/java/com/torrenta/ui/MainWindow.java"));
        Matcher said = Pattern.compile("\\bsay\\(\"([^\"]+)\"").matcher(source);
        List<String> missing = new ArrayList<>();
        int count = 0;
        while (said.find()) {
            count++;
            if (!english.containsKey(said.group(1))) missing.add(said.group(1));
        }
        assertEquals(List.of(), missing);
        assertEquals(true, count > 40, "the window's status messages go through say: " + count);
        assertEquals(
                false, source.contains("setStatus(tr(\"status."), "a status.* key is said, its severity its name's");
    }
}
