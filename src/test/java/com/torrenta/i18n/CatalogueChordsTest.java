package com.torrenta.i18n;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * KBD-13 (Pauta 6.2.0): no catalogue text writes a command's chord; a chord is shown from the active
 * keymap. A control's fixed keys (Shift+Enter in the Add dialog, Shift+Delete on the list) may be.
 */
class CatalogueChordsTest {

    /** A modifier joined to a key, or an Emacs-style chord. */
    private static final Pattern CHORD =
            Pattern.compile("\\b(Ctrl|Strg|Cmd|Alt|Option|Shift|Meta)\\+\\S|⌘|(?<![\\w-])[CMs]-[a-z0-9]\\b");

    /** Fixed keys of a control, which no keymap moves. */
    private static final Set<String> FIXED =
            Set.of("key.shiftDelete", "settings.adding.startPaused.desc", "command.settings.adding.startPaused.desc");

    @Test
    void noCatalogueTextWritesAChord() throws IOException {
        List<String> found = new ArrayList<>();
        for (String suffix : List.of("", "_de", "_es", "_fr", "_it", "_pt")) {
            Properties p = new Properties();
            try (var in = CatalogueChordsTest.class.getResourceAsStream(
                    "/com/torrenta/i18n/messages" + suffix + ".properties")) {
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            for (String key : p.stringPropertyNames()) {
                if (FIXED.contains(key)) continue;
                if (CHORD.matcher(p.getProperty(key)).find()) found.add("messages" + suffix + ": " + key);
            }
        }
        java.util.Collections.sort(found);
        assertEquals(List.of(), found, "show the chord from the keymap, never in the text");
    }
}
