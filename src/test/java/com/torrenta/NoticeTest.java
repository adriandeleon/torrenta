package com.torrenta;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** NOTICE names Torrenta's licence and every runtime dependency, and ships in the jar (REPO-03, REPO-04). */
class NoticeTest {

    /** A runtime dependency's artifact (its prefix) and the name NOTICE gives it. */
    private static final Map<String, String> NAMES = Map.of(
            "javafx-", "OpenJFX",
            "atlantafx-", "AtlantaFX",
            "libtorrent4j", "libtorrent4j",
            "jackson-core", "Jackson core",
            "jackson-databind", "Jackson databind",
            "dbus-java-", "dbus-java",
            "slf4j-", "SLF4J");

    private static String read(String file) throws IOException {
        // A Windows checkout writes CRLF (core.autocrlf): compared as the repository holds it.
        return Files.readString(Path.of(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void theLicenceAndTheNoticeOpenWithTheAuthorsFullName() throws IOException {
        String license = read("LICENSE");
        assertTrue(license.startsWith("MIT License\n"));
        assertTrue(license.contains("\nCopyright (c) 2026 Adrián Arturo De León Saldivar\n"));
        String notice = read("NOTICE");
        assertTrue(notice.startsWith("Torrenta\nCopyright (c) 2026 Adrián Arturo De León Saldivar\n"), notice);
        assertTrue(notice.contains("licensed under the MIT License"));
    }

    @Test
    void everyRuntimeDependencyAndFontIsNamed() throws IOException {
        String pom = read("pom.xml");
        String notice = read("NOTICE");
        // The project's own list: the one that holds JavaFX, not a plugin's.
        int javafx = pom.indexOf("<artifactId>javafx-controls</artifactId>");
        String deps = pom.substring(pom.lastIndexOf("<dependencies>", javafx), pom.indexOf("</dependencies>", javafx));
        Matcher m = Pattern.compile("<dependency>(.*?)</dependency>", Pattern.DOTALL)
                .matcher(deps);
        int named = 0;
        while (m.find()) {
            String dep = m.group(1);
            if (dep.contains("<scope>test</scope>") || dep.contains("<scope>provided</scope>")) continue;
            Matcher artifact = Pattern.compile("<artifactId>(.*?)</artifactId>").matcher(dep);
            assertTrue(artifact.find());
            String id = artifact.group(1);
            String name = NAMES.entrySet().stream()
                    .filter(e -> id.startsWith(e.getKey()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(id + " has no name in NoticeTest.NAMES: add it to NOTICE"));
            assertTrue(notice.contains(name), id + " is not in NOTICE as " + name);
            named++;
        }
        assertTrue(named >= 6, "the pom's dependencies were read");
        for (String font : new String[] {"Inter", "JetBrains Mono"}) assertTrue(notice.contains(font + " — "), font);
    }

    @Test
    void theNoticeAndTheLicenceRideInTheJar() throws IOException {
        assertEquals(read("NOTICE"), read("target/classes/META-INF/NOTICE"));
        assertEquals(read("LICENSE"), read("target/classes/META-INF/LICENSE"));
    }
}
