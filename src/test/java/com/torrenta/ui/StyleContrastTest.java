package com.torrenta.ui;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.scene.paint.Color;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The WCAG arithmetic over the shipped style sheets (pure: reads the CSS text; {@code Color.web}
 * needs no toolkit), Editora's test for Pauta ICON-09 to ICON-12 on Torrenta's default pair, the
 * two Editora themes. Invisible in a diff: a tint that reads 3.8:1, a readable label in the
 * subtle ink, a focus ring nobody can see.
 */
class StyleContrastTest {

    private static final String STYLES = "/com/torrenta/styles/";

    private static final List<String> FLAGSHIP = List.of("editora-light", "editora-dark");

    private static final List<String> ROLES = List.of("accent", "warning", "success", "danger");

    private static String read(String name) throws Exception {
        try (var in = StyleContrastTest.class.getResourceAsStream(STYLES + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
        }
    }

    /** The {@code -color-*} tokens of a theme's first {@code .root} block. */
    private static Map<String, String> palette(String theme) throws Exception {
        String css = read(theme + ".css");
        int start = css.indexOf(".root {");
        String block = css.substring(start, css.indexOf("\n}", start));
        Map<String, String> tokens = new HashMap<>();
        Matcher m = Pattern.compile("(-color-[a-z0-9-]+)\\s*:\\s*([^;]+);").matcher(block);
        while (m.find()) tokens.put(m.group(1), m.group(2).trim());
        return tokens;
    }

    private static Color color(Map<String, String> palette, String token) {
        String value = palette.get(token);
        while (palette.containsKey(value)) value = palette.get(value);
        return Color.web(value);
    }

    private static double luminance(Color c) {
        return 0.2126 * channel(c.getRed()) + 0.7152 * channel(c.getGreen()) + 0.0722 * channel(c.getBlue());
    }

    private static double channel(double v) {
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** ACC-09: the high-contrast theme reads at 7:1, every ink on every ground, and on a filled role. */
    @Test
    void theHighContrastThemeReadsAtSevenToOne() throws Exception {
        Map<String, String> p = palette("high-contrast");
        for (String ink : List.of(
                "-color-fg-default",
                "-color-fg-muted",
                "-color-fg-subtle",
                "-color-accent-fg",
                "-color-warning-fg",
                "-color-success-fg",
                "-color-danger-fg")) {
            for (String ground :
                    List.of("-color-bg-default", "-color-bg-subtle", "-color-bg-overlay", "-color-bg-inset")) {
                double ratio = contrast(color(p, ink), color(p, ground));
                assertTrue(ratio >= 7, ink + " on " + ground + " is " + ratio);
            }
        }
        for (String role : ROLES) {
            double ratio = contrast(color(p, "-color-fg-emphasis"), color(p, "-color-" + role + "-emphasis"));
            assertTrue(ratio >= 7, "fg-emphasis on " + role + " is " + ratio);
        }
        // Only the palette differs from the theme it is made from.
        String hc = read("high-contrast.css");
        String dark = read("editora-dark.css");
        assertEquals(dark.substring(dark.indexOf("\n}")), hc.substring(hc.indexOf("\n}")));
    }

    /** ICON-09: secondary text is muted, 4.5:1 on the grounds text sits on. */
    @Test
    void mutedInkIsReadableOnEveryGround() throws Exception {
        for (String theme : FLAGSHIP) {
            Map<String, String> p = palette(theme);
            for (String ground : List.of("-color-bg-default", "-color-bg-subtle", "-color-bg-overlay")) {
                double ratio = contrast(color(p, "-color-fg-muted"), color(p, ground));
                assertTrue(ratio >= 4.5, theme + ": fg-muted on " + ground + " is " + ratio);
            }
        }
    }

    /**
     * ICON-09: the subtle ink (under 3:1 on Light's subtle ground) is for what nobody reads. Every
     * rule that sets a text fill to it is named here, so a readable one cannot slip in.
     */
    private static final Set<String> SUBTLE_TEXT =
            Set.of(".add-files .priority-skip"); // a skipped file's priority: it is the disabled state

    @Test
    void textThatIsReadIsNeverInTheSubtleInk() throws Exception {
        Pattern subtle = Pattern.compile("-fx-text-fill\\s*:\\s*-color-fg-subtle\\b");
        List<String> offenders = new ArrayList<>();
        for (String sheet : List.of("app.css", "add-dialog.css", "settings.css")) {
            Matcher rule = Pattern.compile("([^{}]+)\\{([^{}]*)\\}").matcher(read(sheet));
            while (rule.find()) {
                if (!subtle.matcher(rule.group(2)).find()) continue;
                for (String selector : rule.group(1).split(",")) {
                    String s = selector.strip().replaceAll("\\s+", " ");
                    if (!SUBTLE_TEXT.contains(s)) offenders.add(sheet + ": " + s);
                }
            }
        }
        assertEquals(List.of(), offenders);
    }

    /** ICON-10: each role's tint on its own fill and on both grounds. */
    @Test
    void tintedTextReachesAaOnItsOwnFillAndOnBothGrounds() throws Exception {
        for (String theme : FLAGSHIP) {
            Map<String, String> p = palette(theme);
            for (String role : ROLES) {
                Color fg = color(p, "-color-" + role + "-fg");
                for (String ground : List.of("-color-" + role + "-subtle", "-color-bg-subtle", "-color-bg-default")) {
                    double ratio = contrast(fg, color(p, ground));
                    assertTrue(ratio >= 4.5, theme + ": " + role + "-fg on " + ground + " is " + ratio);
                }
            }
        }
    }

    /** ICON-11: the on-emphasis ink on every role's emphasis fill. */
    @Test
    void inkOnAnEmphasisFillIsReadable() throws Exception {
        for (String theme : FLAGSHIP) {
            Map<String, String> p = palette(theme);
            for (String role : ROLES) {
                double ratio = contrast(color(p, "-color-fg-emphasis"), color(p, "-color-" + role + "-emphasis"));
                assertTrue(ratio >= 4.5, theme + ": fg-emphasis on " + role + "-emphasis is " + ratio);
            }
        }
    }

    /** ICON-12 and KBD-16: one ring colour, named on {@code .root}, 3:1 on every surface; the block last. */
    @Test
    void theFocusRingIsOneTokenSeenOnEverySurfaceAndTheSheetsLastWord() throws Exception {
        String app = read("app.css");
        assertTrue(app.contains("-focus-ring: -color-accent-emphasis;"));
        for (String theme : FLAGSHIP) {
            Map<String, String> p = palette(theme);
            for (String surface :
                    List.of("-color-bg-default", "-color-bg-subtle", "-color-bg-inset", "-color-bg-overlay")) {
                double ratio = contrast(color(p, "-color-accent-emphasis"), color(p, surface));
                assertTrue(ratio >= 3.0, theme + ": the ring on " + surface + " is " + ratio);
            }
        }
        for (String control : List.of(
                ".button",
                ".toggle-button",
                ".menu-button",
                ".hyperlink",
                ".combo-box-base",
                ".check-box",
                ".radio-button",
                ".text-field")) {
            assertTrue(app.contains(control + ":focus-visible"), control);
        }
        // Nothing after the block sets a border again: equal specificity is decided by order.
        String after = app.substring(app.lastIndexOf(".text-field:focus-visible"));
        assertEquals(1, after.split("\\{").length - 1, "the ring's block is the sheet's last");
    }

    /**
     * ICON-07 (Pauta 6.2.0): each state colour is one token, declared once in app.css's {@code .root}, and
     * no rule in the app's sheets names the theme's role behind it or writes a {@code ladder()} out again.
     */
    @Test
    void eachStateColourIsOneTokenAndTheRulesUseIt() throws Exception {
        String app = read("app.css");
        Matcher declared = Pattern.compile("(?m)^\\s*(-state-[a-z-]+)\\s*:").matcher(app);
        Map<String, Integer> counts = new HashMap<>();
        while (declared.find()) counts.merge(declared.group(1), 1, Integer::sum);
        for (String token : List.of("-state-error", "-state-warning", "-state-success", "-state-key"))
            assertEquals(1, counts.getOrDefault(token, 0), token + " declared once");
        counts.forEach((token, n) -> assertEquals(1, n, token + " declared once"));
        for (String sheet : List.of("app.css", "add-dialog.css", "settings.css")) {
            for (String line : read(sheet).split("\n")) {
                boolean token = line.strip().matches("-(state|torrenta)-[a-z-]+\\s*:.*");
                if (token) continue;
                assertTrue(
                        !line.matches(".*-color-(danger|warning|success)-.*"),
                        sheet + " names a state's role instead of its token: " + line.strip());
                assertTrue(!line.contains("ladder("), sheet + " writes a ladder out again: " + line.strip());
            }
        }
    }
}
