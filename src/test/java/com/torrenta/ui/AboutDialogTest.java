package com.torrenta.ui;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Locale;

import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;

import com.torrenta.AppInfo;
import com.torrenta.ui.AboutDialog.UpdateState;
import com.torrenta.ui.AboutDialog.UpdateStatus;
import com.torrenta.update.ReleaseInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AboutDialogTest {

    @Test
    void detailsNameTheBuildTheEngineTheRuntimeAndTheConfigFolder() {
        String details = AboutDialog.environmentDetails(Path.of("/home/x/.torrenta/settings.properties"));
        assertTrue(details.startsWith(AppInfo.NAME + " " + AppInfo.VERSION), details);
        assertTrue(details.contains("Engine: libtorrent4j " + AppInfo.ENGINE_VERSION), details);
        assertTrue(details.contains("Java: " + System.getProperty("java.version")), details);
        assertTrue(details.contains("\nJavaFX: "), details);
        assertTrue(details.contains("OS: " + System.getProperty("os.name")), details);
        assertTrue(details.endsWith("Config: " + Path.of("/home/x/.torrenta")), details);
    }

    /** ABOUT-05, ABOUT-09: the edition and the computed conformance, right after the version line. */
    @Test
    void detailsNameThePautaEditionAndTheConformance() {
        String[] lines = AboutDialog.environmentDetails(null).split("\n");
        assertTrue(lines[1].equals("Pauta: " + AppInfo.PAUTA_EDITION), lines[1]);
        assertTrue(
                lines[2].equals(
                        com.torrenta.PautaConformance.environmentLine(com.torrenta.PautaConformance.exceptions())),
                lines[2]);
        assertTrue(lines[2].startsWith("Pauta conformance: Partial ("), lines[2]);
    }

    @Test
    void atPartialTheEditionLinkSaysWorkingToward() {
        assertTrue(AboutDialog.pautaLinkText().startsWith("Working toward Pauta " + AppInfo.PAUTA_EDITION));
    }

    @Test
    void noSettingsFileNoConfigLine() {
        String details = AboutDialog.environmentDetails(null);
        assertFalse(details.contains("Config:"), details);
        assertFalse(details.endsWith("\n\n"), "no dangling blank line: " + details);
    }

    @Test
    void theIconShipsWithTheApp() {
        assertTrue(AboutDialog.class.getResource("/com/torrenta/icons/icon-128.png") != null);
    }

    private static final ReleaseInfo NEWER = new ReleaseInfo("9.9.9", "https://example.org/r", "");

    @Test
    void aRunningCheckComesFirstThenANewerReleaseThenAFailure() {
        assertEquals(UpdateState.CHECKING, AboutDialog.state(new UpdateStatus(true, NEWER, "x", 5, false)));
        assertEquals(UpdateState.AVAILABLE, AboutDialog.state(new UpdateStatus(false, NEWER, "x", 5, true)));
        assertEquals(UpdateState.FAILED, AboutDialog.state(new UpdateStatus(false, null, "HTTP 500", 5, false)));
    }

    @Test
    void upToDateOnlyOnceACheckHasAnswered() {
        assertEquals(UpdateState.UP_TO_DATE, AboutDialog.state(new UpdateStatus(false, null, null, 5, true)));
        assertEquals(UpdateState.NOT_CHECKED, AboutDialog.state(new UpdateStatus(false, null, null, 0, false)));
        // ABOUT-04: a time kept from an earlier run, or a check that never answered, claims nothing.
        assertEquals(UpdateState.NOT_CHECKED, AboutDialog.state(new UpdateStatus(false, null, null, 5, false)));
    }

    /** ABOUT-10: available bold in amber, a token no other About style uses; up to date green, failed red. */
    @Test
    void anAvailableUpdateStandsOutInAmber() throws java.io.IOException {
        assertEquals("about-update-available", AboutDialog.styleOf(UpdateState.AVAILABLE));
        assertEquals("about-uptodate", AboutDialog.styleOf(UpdateState.UP_TO_DATE));
        assertEquals("about-update-failed", AboutDialog.styleOf(UpdateState.FAILED));
        assertEquals("about-update-muted", AboutDialog.styleOf(UpdateState.NOT_CHECKED));
        assertEquals("about-update-muted", AboutDialog.styleOf(UpdateState.CHECKING));
        String css;
        try (java.io.InputStream in = AboutDialog.class.getResourceAsStream("/com/torrenta/styles/app.css")) {
            css = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        java.util.Map<String, String> about = new java.util.HashMap<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\.(about-[\\w-]+) \\{([^}]*)\\}")
                .matcher(css);
        while (m.find()) about.put(m.group(1), m.group(2));
        assertTrue(about.get("about-update-available").contains("-state-warning"), "amber");
        assertTrue(about.get("about-update-available").contains("bold"), "bold");
        assertTrue(about.get("about-uptodate").contains("-state-success"), "green");
        assertTrue(about.get("about-update-failed").contains("-state-error"), "red");
        assertTrue(about.get("about-update-muted").contains("-color-fg-muted"), "muted");
        about.forEach((name, body) -> {
            if (!name.equals("about-update-available"))
                assertFalse(body.contains("-state-warning"), name + " wears the amber");
        });
    }

    @Test
    void theLastCheckIsALocalDateAndTimeOrNothing() {
        // 2026-10-23 18:10:15 UTC.
        String text = AboutDialog.lastChecked(1_792_779_015_000L, ZoneId.of("UTC"), Locale.US);
        assertTrue(text.startsWith("Oct 23, 2026"), text);
        assertTrue(text.contains("6:10:15"), text);
        assertNull(AboutDialog.lastChecked(0, ZoneId.of("UTC"), Locale.US));
    }

    private static final Rectangle2D SCREEN = new Rectangle2D(0, 0, 1920, 1080);

    @Test
    void thePanelSitsOverTheMiddleOfTheWindow() {
        Point2D at = AboutDialog.centred(new Rectangle2D(100, 50, 1200, 800), 600, 480, SCREEN);
        assertEquals(new Point2D(400, 210), at);
    }

    @Test
    void aWindowHalfOffTheScreenDoesNotTakeThePanelWithIt() {
        Point2D at = AboutDialog.centred(new Rectangle2D(1500, 900, 1200, 800), 600, 480, SCREEN);
        assertEquals(new Point2D(1320, 600), at);
        Point2D left = AboutDialog.centred(new Rectangle2D(-1000, -500, 1200, 800), 600, 480, SCREEN);
        assertEquals(new Point2D(0, 0), left);
    }
}
