package com.torrenta;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.torrenta.cli.CommandLine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The repository's documents keep their shapes (REPO-01, REPO-02, REPO-06, REPO-07, DOCS-12, Pauta 6.2.0). */
class RepositoryDocsTest {

    private static String read(String file) throws IOException {
        // A Windows checkout writes CRLF (core.autocrlf): compared as the repository holds it.
        return Files.readString(Path.of(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void theReadmeIsAShortLandingPage() throws IOException {
        String readme = read("README.md");
        assertTrue(
                readme.lines().count() <= 250,
                "README.md runs to " + readme.lines().count() + " lines");
        assertTrue(readme.contains("branding/torrenta.png"), "logo");
        // DOCS-18: the hero in the light and the dark theme, retaken by scripts/screenshots.sh.
        assertTrue(readme.contains("docs/images/screenshot-light.png"), "hero screenshot, light");
        assertTrue(readme.contains("docs/images/screenshot-dark.png"), "hero screenshot, dark");
        assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of("docs/images/screenshot-light.png")));
        assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of("docs/images/screenshot-dark.png")));
        assertTrue(readme.contains("https://torrenta-project.dev/"), "links the website");
        for (String part : List.of("Highlights", "Install", "Build", "Command line", "Config folder", "License"))
            assertTrue(readme.contains("\n## " + part + "\n"), part);
    }

    @Test
    void theReadmesCommandLineIsTheOneTorrentaPrints() throws IOException {
        String readme = read("README.md");
        int start = readme.indexOf("```\nUsage: ") + 4;
        int end = readme.indexOf("\n```", start);
        assertEquals(CommandLine.usage("torrenta"), readme.substring(start, end));
    }

    @Test
    void theChangelogFollowsKeepAChangelog() throws IOException {
        List<String> lines = read("CHANGELOG.md").lines().toList();
        List<String> versions = lines.stream().filter(l -> l.startsWith("## ")).toList();
        assertEquals("## [Unreleased]", versions.getFirst());
        Pattern released = Pattern.compile("## \\[\\d+\\.\\d+\\.\\d+] - \\d{4}-\\d{2}-\\d{2}");
        for (String v : versions.subList(1, versions.size()))
            assertTrue(released.matcher(v).matches(), v);
        Pattern kinds = Pattern.compile("### (Added|Changed|Deprecated|Removed|Fixed|Security)");
        for (String l : lines) {
            if (l.startsWith("### ")) assertTrue(kinds.matcher(l).matches(), l);
            if (l.startsWith("- ")) assertTrue(l.startsWith("- **"), "an entry opens with a bold summary: " + l);
        }
    }

    @Test
    void theDeveloperGuidesAreWhereTheyAreLookedForAndIndexed() throws IOException {
        String index = read("docs/README.md");
        for (String guide : List.of(
                "architecture.md",
                "conventions.md",
                "testing.md",
                "gotchas.md",
                "release.md",
                "building-and-packaging.md")) {
            assertTrue(Files.isRegularFile(Path.of("docs", guide)), guide);
            assertTrue(index.contains("](" + guide + ")"), "docs/README.md links " + guide);
        }
        assertTrue(Files.isDirectory(Path.of("docs/decisions")));
        try (Stream<Path> files = Files.list(Path.of("docs"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                String name = f.getFileName().toString();
                if (!name.equals("README.md"))
                    assertTrue(index.contains("](" + name + ")"), "docs/README.md links " + name);
            }
        }
        Pattern record = Pattern.compile("\\d{4}-[a-z0-9-]+\\.md");
        try (Stream<Path> files = Files.list(Path.of("docs/decisions"))) {
            for (Path f : files.toList()) {
                String name = f.getFileName().toString();
                if (name.equals("README.md")) continue;
                assertTrue(record.matcher(name).matches(), name);
                String text = read(f.toString());
                for (String part : List.of("## Context", "## Decision", "## Consequences"))
                    assertTrue(text.contains(part), name + " has " + part);
            }
        }
    }

    @Test
    void contributingNamesTheCommandsAndPointsIntoDocs() throws IOException {
        String contributing = read("CONTRIBUTING.md");
        for (String command : List.of("./mvnw javafx:run", "./mvnw verify", "./mvnw spotless:apply"))
            assertTrue(contributing.contains(command), command);
        assertTrue(contributing.contains("pull request"));
        Matcher link = Pattern.compile("\\]\\(docs/").matcher(contributing);
        assertTrue(link.find(), "links into docs/");
    }

    @Test
    void agentsMdReadsTheGuidesItLeftAsPartOfItself() throws IOException {
        String agents = read("AGENTS.md");
        for (String section : List.of("## Commands", "## Worktrees", "## Change checklist"))
            assertTrue(agents.contains("\n" + section + "\n"), section);
        for (String guide : List.of("architecture", "gotchas", "conventions", "testing"))
            assertTrue(agents.contains("\n@docs/" + guide + ".md\n"), guide);
        assertTrue(read("CLAUDE.md").lines().count() <= 10);
    }

    /** REPO-11: every script is Java the JDK runs as it is, or sh/bash. */
    @Test
    void everyScriptIsJavaOrShell() throws IOException {
        Pattern other = Pattern.compile(".*\\.(py|js|mjs|cjs|ts|rb|pl|ps1|bat|cmd|groovy|kts|lua|php)$");
        Pattern shebang = Pattern.compile("^#! *(/usr)?/bin/(env +(-S +)?)?((ba|da)?sh|java)( |$).*");
        try (Stream<Path> files = Files.walk(Path.of("scripts"))) {
            for (Path f : files.filter(Files::isRegularFile).toList()) {
                assertTrue(!other.matcher(f.toString()).matches(), f + " is not Java or shell");
                List<String> lines = Files.readAllLines(f, StandardCharsets.ISO_8859_1);
                if (!lines.isEmpty() && lines.getFirst().startsWith("#!"))
                    assertTrue(shebang.matcher(lines.getFirst()).matches(), f + ": " + lines.getFirst());
            }
        }
    }
}
