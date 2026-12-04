package com.torrenta.i18n;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** INTL-09, -10, -12 and -13 (Pauta 6.2.0), held over all six catalogues. */
class IntlRulesTest {

    private static final List<String> LANGUAGES = List.of("", "_de", "_es", "_fr", "_it", "_pt");

    private static Properties catalogue(String suffix) throws IOException {
        Properties p = new Properties();
        try (var in = IntlRulesTest.class.getResourceAsStream("/com/torrenta/i18n/messages" + suffix + ".properties")) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return p;
    }

    /** INTL-09: a text with a placeholder is a pattern, so every apostrophe in it is written twice. */
    @Test
    void aPatternDoublesEveryApostrophe() throws IOException {
        List<String> lone = new ArrayList<>();
        for (String lang : LANGUAGES) {
            Properties p = catalogue(lang);
            for (String key : p.stringPropertyNames()) {
                String value = p.getProperty(key);
                if (!Pattern.compile("\\{\\d").matcher(value).find()) continue;
                if (value.replace("''", "").contains("'")) lone.add(lang + " " + key);
            }
        }
        assertEquals(List.of(), lone, "a lone apostrophe in a pattern starts a quote and swallows the text");
    }

    /** INTL-10: a port is a number shown without grouping: 51413, never 51,413 or 51.413. */
    @Test
    void aPortIsNeverGrouped() throws IOException {
        Map<String, Integer> ports = Map.of(
                "settings.remote.useFree",
                0,
                "webapi.status.portInUse",
                0,
                "engine.event.portMapped",
                0,
                "status.port.open",
                0,
                "status.port.checking",
                0,
                "status.port.blocked",
                0,
                "status.port.down",
                0);
        for (String lang : LANGUAGES) {
            Properties p = catalogue(lang);
            Locale locale = lang.isEmpty() ? Locale.ENGLISH : Locale.forLanguageTag(lang.substring(1));
            for (var e : ports.entrySet()) {
                String text = new MessageFormat(p.getProperty(e.getKey()), locale)
                        .format(new Object[] {51413, "UPnP", "TCP"});
                assertTrue(text.contains("51413"), lang + " " + e.getKey() + ": " + text);
            }
        }
    }

    /** INTL-12: a count chooses its word: one piece, two pieces, in every language. */
    @Test
    void aCountChoosesItsWord() throws IOException {
        Properties en = catalogue("");
        assertEquals("1 torrent", MessageFormat.format(en.getProperty("window.torrentsCount"), 1));
        assertEquals("3 torrents", MessageFormat.format(en.getProperty("window.torrentsCount"), 3));
        assertEquals(
                "Hashing · 1 of 1 piece", MessageFormat.format(en.getProperty("dialog.create.hashingProgress"), 1, 1));
        assertEquals("1 feed failed", MessageFormat.format(en.getProperty("rss.status.feedsFailed"), 1));
        assertEquals("IP filter: 0 ranges", MessageFormat.format(en.getProperty("engine.event.ipFilter"), 0));
        List<String> plain = new ArrayList<>();
        for (String lang : LANGUAGES) {
            Properties p = catalogue(lang);
            for (String key : List.of(
                    "omni.confirm",
                    "window.torrentsCount",
                    "status.port.blocked.tip",
                    "dialog.create.hashingProgress",
                    "rss.status.feedsFailed",
                    "dialog.add.dedup.inTorrents",
                    "engine.event.ipFilter",
                    "engine.event.daemonBlocklist",
                    "a11y.pieces")) if (!p.getProperty(key).contains(",choice,")) plain.add(lang + " " + key);
        }
        assertEquals(List.of(), plain);
        // No "(s)" shortcut anywhere.
        for (String lang : LANGUAGES) {
            Properties p = catalogue(lang);
            for (String key : p.stringPropertyNames())
                assertFalse(p.getProperty(key).contains("(s)"), lang + " " + key);
        }
    }

    /** INTL-13: a key's name is the keyboard's, never translated: Shift, Ctrl, Enter, Delete. */
    @Test
    void noKeyNameIsTranslated() throws IOException {
        Pattern translated = Pattern.compile(
                "(?<!\\w)(Strg|Umschalt|Entf|Leertaste|Rücktaste|Mayús|Supr|Maj|Suppr|Entrée|Échap|Maiusc|Canc|Invio|Intro|Retroceso|Retrocesso|Retour arrière)(?!\\w)");
        List<String> found = new ArrayList<>();
        for (String lang : LANGUAGES) {
            Properties p = catalogue(lang);
            for (String key : p.stringPropertyNames())
                if (translated.matcher(p.getProperty(key)).find()) found.add(lang + " " + key);
        }
        assertEquals(List.of(), found);
    }
}
