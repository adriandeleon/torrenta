package com.torrenta.packaging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The workflows' hygiene, read as text (Pauta REL-22, REL-24, REL-25, REL-26): every action pinned
 * to a commit with its version in a comment, a read-only default token in every workflow, a
 * timeout on every job that runs steps, and the Maven cache on every JDK set up. A new workflow or
 * job that forgets one fails here rather than in the next audit.
 */
class WorkflowHygieneTest {

    private static final Path WORKFLOWS = Path.of(System.getProperty("user.dir"), ".github", "workflows");
    private static final Pattern USES = Pattern.compile("^\\s*-?\\s*uses:\\s*(\\S+)(.*)$");
    private static final Pattern PINNED = Pattern.compile("[^@\\s]+@[0-9a-f]{40}");
    private static final Pattern VERSION_COMMENT = Pattern.compile("\\s+#\\s*v?[0-9]\\S*\\s*");
    private static final Pattern JOB = Pattern.compile("^  ([A-Za-z0-9_-]+):\\s*$");
    private static final Pattern TOP_LEVEL = Pattern.compile("^[A-Za-z]");

    @Test
    void everyActionIsPinnedToACommitWithItsVersion() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Path file : workflows()) {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = USES.matcher(lines.get(i));
                if (!m.matches() || m.group(1).startsWith("./")) continue;
                if (!PINNED.matcher(m.group(1)).matches()
                        || !VERSION_COMMENT.matcher(m.group(2)).matches()) {
                    problems.add(where(file, i) + m.group(1) + m.group(2));
                }
            }
        }
        assertEquals(List.of(), problems, "actions not pinned to a SHA with a version comment");
    }

    @Test
    void everyWorkflowStartsReadOnly() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Path file : workflows()) {
            List<String> lines = Files.readAllLines(file);
            int at = lines.indexOf("permissions:");
            boolean readOnly = at >= 0
                    && (lines.get(at + 1).trim().equals("contents: read")
                            || lines.get(at + 1).trim().equals("{}"));
            if (lines.contains("permissions: {}")) readOnly = true;
            if (!readOnly) problems.add(file.getFileName().toString());
            if (at >= 0) {
                for (int i = at + 1; i < lines.size() && lines.get(i).startsWith("  "); i++) {
                    if (lines.get(i).contains("write")) problems.add(where(file, i) + "write at the top level");
                }
            }
        }
        assertEquals(List.of(), problems, "workflows without a top-level read-only permissions block");
    }

    @Test
    void everyJobThatRunsStepsHasATimeout() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Path file : workflows()) {
            for (Job job : jobs(Files.readAllLines(file))) {
                boolean steps = job.lines.stream().anyMatch(l -> l.equals("    steps:"));
                boolean timeout = job.lines.stream().anyMatch(l -> l.startsWith("    timeout-minutes:"));
                if (steps && !timeout) problems.add(file.getFileName() + ": " + job.name);
            }
        }
        assertEquals(List.of(), problems, "jobs without timeout-minutes");
    }

    @Test
    void everyJdkSetUpCachesMaven() throws IOException {
        List<String> problems = new ArrayList<>();
        int found = 0;
        for (Path file : workflows()) {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = USES.matcher(lines.get(i));
                if (!m.matches() || !m.group(1).startsWith("actions/setup-java@")) continue;
                found++;
                if (!stepOf(lines, i).contains("cache: maven")) problems.add(where(file, i) + "no cache: maven");
            }
        }
        assertFalse(found == 0, "no setup-java step found: is the working directory the project root?");
        assertEquals(List.of(), problems, "setup-java steps without the Maven cache");
    }

    /** The step's lines around a line of it: back to its {@code - } item, on to the next item or less. */
    private static List<String> stepOf(List<String> lines, int at) {
        int start = at;
        while (start > 0 && !lines.get(start).trim().startsWith("- ")) start--;
        int indent = indent(lines.get(start));
        List<String> step = new ArrayList<>();
        step.add(lines.get(start).trim());
        for (int i = start + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) continue;
            if (indent(line) <= indent) break;
            step.add(line.trim());
        }
        return step;
    }

    private record Job(String name, List<String> lines) {}

    private static List<Job> jobs(List<String> lines) {
        List<Job> jobs = new ArrayList<>();
        int at = lines.indexOf("jobs:");
        if (at < 0) return jobs;
        Job current = null;
        for (int i = at + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (TOP_LEVEL.matcher(line).lookingAt()) break;
            Matcher m = JOB.matcher(line);
            if (m.matches()) {
                current = new Job(m.group(1), new ArrayList<>());
                jobs.add(current);
            } else if (current != null) {
                current.lines.add(line);
            }
        }
        return jobs;
    }

    private static int indent(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') n++;
        return n;
    }

    private static String where(Path file, int index) {
        return file.getFileName() + ":" + (index + 1) + ": ";
    }

    private static List<Path> workflows() throws IOException {
        try (Stream<Path> files = Files.list(WORKFLOWS)) {
            List<Path> found = files.filter(
                            p -> p.toString().endsWith(".yml") || p.toString().endsWith(".yaml"))
                    .sorted()
                    .toList();
            assertFalse(found.isEmpty(), "no workflows under " + WORKFLOWS);
            return found;
        }
    }
}
