package com.torrenta.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ICON-05 and ICON-18 (Pauta 6.2.0): the theme pair is Caret & Ink, at the family's values; and the
 * state colours never decorate: a rule that paints red, amber or green names a state in its selector
 * (an error, a warning or stall, something done, found or verified).
 */
class StateColorsTest {

    private static final Path STYLES = Path.of("src/main/resources/com/torrenta/styles");

    /** The tokens that mean a state, and nothing else. */
    private static final Pattern STATE_TOKEN =
            Pattern.compile("-(state-(error|warning|success)|torrenta-(stall|done|error))(?![\\w-])");

    /** What a selector says when its colour is a state's. */
    private static final Pattern STATE_WORD = Pattern.compile(
            "error|fail|problem|invalid|danger|exposed|warning|stall|rare|checking|free-low|partial|halted"
                    + "|diagnosis|update-available|done|found|downloaded|uptodate|protected|complete|port-open"
                    + "|port-down|healthy|thin|dead");

    @Test
    void aStateColourPaintsOnlyAState() throws IOException {
        List<String> decoration = new ArrayList<>();
        for (String sheet : List.of("app.css", "add-dialog.css", "settings.css")) {
            String css = Files.readString(STYLES.resolve(sheet)).replaceAll("(?s)/\\*.*?\\*/", "");
            Matcher rule = Pattern.compile("([^{}]+)\\{([^}]*)}").matcher(css);
            while (rule.find()) {
                String selector = rule.group(1).strip();
                String body = rule.group(2);
                if (selector.equals(".root") || !STATE_TOKEN.matcher(body).find()) continue;
                if (!STATE_WORD.matcher(selector).find())
                    decoration.add(sheet + ": " + selector.replaceAll("\\s+", " "));
            }
        }
        assertEquals(
                List.of(), decoration, "red, amber and green say a state; name it in the selector or use the accent");
    }

    @Test
    void theThemePairIsCaretAndInkAtTheFamilysValues() throws IOException {
        String light = Files.readString(STYLES.resolve("editora-light.css"));
        String dark = Files.readString(STYLES.resolve("editora-dark.css"));
        for (String value : List.of(
                "-color-accent-fg: #0d786b",
                "-color-warning-fg: #8d6309",
                "-color-danger-fg: #c03434",
                "-color-success-fg: #2c784c")) assertTrue(light.contains(value), "light: " + value);
        for (String value : List.of(
                "-color-accent-fg: #43dec5",
                "-color-warning-fg: #e3a93c",
                "-color-danger-fg: #ee7a6e",
                "-color-success-fg: #5bc98a")) assertTrue(dark.contains(value), "dark: " + value);
        assertEquals(Theme.EDITORA_DARK, Theme.DEFAULT, "a first run is Caret & Ink");
    }
}
