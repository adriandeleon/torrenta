package com.torrenta;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The release's trust steps, kept where they are (Pauta REL-15, REL-18, QUAL-15). None of this runs in
 * a local build, and a regression is silent: an attestation that misses a download, a launch moved
 * before the notarization, run exactly as well as the right ones until the day it matters. The checks
 * are textual on purpose: the workflow is YAML that nothing here parses.
 */
class ReleaseSupplyChainTest {

    private static final Path REPO = Path.of(System.getProperty("user.dir"));

    private static String read(String path) throws IOException {
        return Files.readString(REPO.resolve(path)).replace("\r\n", "\n");
    }

    /** Every file jreleaser.yml attaches, its version filled in. */
    private static List<String> released() throws IOException {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("(?m)^\\s*-?\\s*path: '([^']+)'").matcher(read("jreleaser.yml"));
        while (m.find()) out.add(m.group(1).replace("{{projectVersion}}", "1.2.3"));
        return out;
    }

    /** The attestation step's subject patterns. */
    private static List<String> attested() throws IOException {
        String workflow = read(".github/workflows/release.yml");
        int at = workflow.indexOf("uses: actions/attest-build-provenance@");
        assertTrue(at >= 0, "the release attests its downloads (REL-18)");
        String rest = workflow.substring(workflow.indexOf("subject-path: |", at) + "subject-path: |".length());
        List<String> out = new ArrayList<>();
        for (String line : rest.split("\n")) {
            if (line.isBlank()) {
                if (!out.isEmpty()) break;
                continue;
            }
            if (!line.startsWith("            ")) break;
            out.add(line.strip());
        }
        return out;
    }

    @Test
    void everyDownloadHasABuildProvenanceAttestationAndNoPatternIsStale() throws IOException {
        List<String> files = released();
        List<String> patterns = attested();
        assertFalse(files.isEmpty(), "jreleaser.yml lists the downloads");
        for (String file : files) {
            boolean covered = patterns.stream()
                    .anyMatch(p ->
                            FileSystems.getDefault().getPathMatcher("glob:" + p).matches(Path.of(file)));
            assertTrue(covered, file + " is attached by jreleaser.yml but not attested: " + patterns);
        }
        for (String pattern : patterns) {
            boolean used = files.stream()
                    .anyMatch(f -> FileSystems.getDefault()
                            .getPathMatcher("glob:" + pattern)
                            .matches(Path.of(f)));
            assertTrue(used, pattern + " attests nothing jreleaser.yml attaches");
        }
        String workflow = read(".github/workflows/release.yml");
        assertTrue(
                workflow.contains("id-token: write") && workflow.contains("attestations: write"),
                "the attesting job may sign and keep the statement");
        assertTrue(
                workflow.indexOf("Attest build provenance") < workflow.indexOf("- name: JReleaser"),
                "attested before anything is published");
    }

    @Test
    void theNotarizedAppIsLaunchedFromTheStapledDmg() throws IOException {
        String workflow = read(".github/workflows/release.yml");
        int notarize = workflow.indexOf("- name: Notarize the dmg (macOS)");
        int next = workflow.indexOf("\n      - name:", notarize + 1);
        String step = workflow.substring(notarize, next < 0 ? workflow.length() : next);
        int staple = step.indexOf("xcrun stapler staple");
        int launch = step.indexOf("Contents/MacOS/Torrenta");
        assertTrue(staple >= 0 && launch > staple, "the app is launched after the dmg is stapled (REL-15)");
        assertTrue(step.indexOf("capture: engine=libtorrent", launch) > launch, "and its engine must start");
    }

    /** REL-07: every file jreleaser.yml attaches is checked before anything is attested or published. */
    @Test
    void theExpectedAssetsAreCheckedBeforePublishing() throws IOException {
        String workflow = read(".github/workflows/release.yml");
        int check = workflow.indexOf("name: Check the expected release assets");
        int attest = workflow.indexOf("name: Attest build provenance");
        int publish = workflow.indexOf("name: JReleaser");
        org.junit.jupiter.api.Assertions.assertTrue(check > 0 && check < attest && attest < publish);
        org.junit.jupiter.api.Assertions.assertTrue(workflow.contains("jreleaser.yml"), "the list is jreleaser.yml's");
    }

    /** REL-06, REL-10, REL-17: the bump after a release, the start-up cache, the Windows signature. */
    @Test
    void theReleaseBumpsTrainsAndSigns() throws IOException {
        String workflow = read(".github/workflows/release.yml");
        String pom = read("pom.xml");
        org.junit.jupiter.api.Assertions.assertTrue(workflow.contains("\n  bump:\n"), "the bump job");
        org.junit.jupiter.api.Assertions.assertTrue(workflow.contains("-SNAPSHOT\""), "to the next snapshot");
        org.junit.jupiter.api.Assertions.assertTrue(workflow.contains("TORRENTA_REQUIRE_AOT: '1'"));
        org.junit.jupiter.api.Assertions.assertTrue(pom.contains("<id>aot-train</id>"));
        org.junit.jupiter.api.Assertions.assertTrue(pom.contains("-XX:AOTCache=$APPDIR/torrenta.aot"));
        org.junit.jupiter.api.Assertions.assertTrue(
                workflow.contains("signtool"), "the .msi signed once there is a certificate");
        int sign = workflow.indexOf("name: Sign the installer (Windows)");
        int upload = workflow.indexOf("name: Upload", sign);
        org.junit.jupiter.api.Assertions.assertTrue(sign > 0 && sign < upload, "signed before the upload");
    }
}
