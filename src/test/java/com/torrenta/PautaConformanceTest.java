package com.torrenta;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.torrenta.PautaConformance.Checked;
import com.torrenta.PautaConformance.Conformance;
import com.torrenta.PautaConformance.Entry;
import com.torrenta.PautaConformance.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pauta's Conformance page, the app template's test: the helper computes Complete, Core or Partial
 * (PAUTA-02); {@code pauta.json} agrees with the edition's {@code rules.json}, copied to {@code
 * src/test/resources/pauta-rules.json} (PAUTA-09, PAUTA-10), its {@code checked} list included
 * (PAUTA-18); and the README's badge and line name the edition and the conformance the helper
 * returns (PAUTA-15). Torrenta was never made from the template, so it has no app-only entries.
 */
class PautaConformanceTest {

    private static Entry entry(String rule, String level, Kind kind) {
        String link = kind == Kind.NOT_APPLICABLE ? null : "https://github.com/x/y/issues/1";
        return new Entry(rule, level, "https://pauta-project.dev/6.0.0/x/#" + rule.toLowerCase(), kind, "R.", link);
    }

    private static Map<String, Object> json(String text) throws Exception {
        return PautaConformance.object(
                PautaConformance.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
    }

    // ---- the helper (PAUTA-02) ----

    @Test
    void noExceptionsIsComplete() {
        assertEquals(Conformance.COMPLETE, PautaConformance.of(List.of()));
    }

    @Test
    void aPendingMustIsPartialAndAPendingShouldIsCore() {
        assertEquals(Conformance.PARTIAL, PautaConformance.of(List.of(entry("A-01", "MUST", Kind.PENDING))));
        assertEquals(Conformance.CORE, PautaConformance.of(List.of(entry("A-02", "SHOULD", Kind.PENDING))));
        assertEquals(
                Conformance.PARTIAL,
                PautaConformance.of(
                        List.of(entry("A-02", "SHOULD", Kind.PENDING), entry("A-01", "MUST", Kind.PENDING))));
    }

    @Test
    void deviationsNotApplicableEntriesAndMaysLeaveTheConformanceAlone() {
        List<Entry> none = List.of(
                entry("A-01", "MUST", Kind.NOT_APPLICABLE),
                entry("A-02", "SHOULD", Kind.NOT_APPLICABLE),
                entry("A-03", "SHOULD", Kind.DEVIATION),
                entry("A-04", "MAY", Kind.PENDING),
                entry("A-07", "MUST", Kind.APP_ONLY));
        assertEquals(Conformance.COMPLETE, PautaConformance.of(none));
        List<Entry> core = new java.util.ArrayList<>(none);
        core.add(entry("A-05", "SHOULD", Kind.PENDING));
        assertEquals(Conformance.CORE, PautaConformance.of(core));
    }

    @Test
    void theNamesAreTheWordsTheReadmeAndTheEnvironmentWrite() {
        assertEquals("Complete", Conformance.COMPLETE.english());
        assertEquals("Core", Conformance.CORE.english());
        assertEquals("partial", Conformance.PARTIAL.key());
        assertEquals("notApplicable", Kind.NOT_APPLICABLE.key());
        assertEquals("not-applicable", Kind.NOT_APPLICABLE.json());
        assertThrows(IllegalArgumentException.class, () -> Kind.parse("waived"));
    }

    @Test
    void pendingFirstThenDeviationsThenNotApplicableMustsBeforeShouldsThenById() {
        List<Entry> sorted = PautaConformance.sorted(List.of(
                entry("Z-01", "MUST", Kind.NOT_APPLICABLE),
                entry("B-02", "SHOULD", Kind.DEVIATION),
                entry("C-03", "SHOULD", Kind.PENDING),
                entry("D-04", "MUST", Kind.PENDING),
                entry("A-05", "MUST", Kind.PENDING),
                entry("A-06", "MAY", Kind.PENDING)));
        assertEquals(
                List.of("A-05", "D-04", "C-03", "A-06", "B-02", "Z-01"),
                sorted.stream().map(Entry::rule).toList());
    }

    @Test
    void countsAndTheEnvironmentLine() {
        List<Entry> list = List.of(
                entry("A-01", "MUST", Kind.PENDING),
                entry("A-02", "SHOULD", Kind.PENDING),
                entry("A-03", "SHOULD", Kind.DEVIATION));
        assertEquals(Map.of(Kind.PENDING, 2, Kind.DEVIATION, 1), PautaConformance.counts(list));
        assertEquals(1, PautaConformance.pending(list, "MUST"));
        assertEquals(1, PautaConformance.pending(list, "SHOULD"));
        assertEquals("Pauta conformance: Partial (3 exceptions)", PautaConformance.environmentLine(list));
        assertEquals(
                "Pauta conformance: Core (1 exception)",
                PautaConformance.environmentLine(List.of(entry("A-02", "SHOULD", Kind.PENDING))));
        assertEquals("Pauta conformance: Complete (no exceptions)", PautaConformance.environmentLine(List.of()));
    }

    @Test
    void issueAndDecisionNumbers() {
        assertEquals("#212", PautaConformance.issueNumber("https://github.com/a/b/issues/212"));
        assertNull(PautaConformance.issueNumber("https://github.com/a/b/blob/master/docs/decisions/0007-x.md"));
        assertEquals(
                "0007", PautaConformance.decisionNumber("https://github.com/a/b/blob/master/docs/decisions/0007-x.md"));
        assertNull(PautaConformance.decisionNumber("https://github.com/a/b/issues/212"));
    }

    @Test
    void parsesEveryFieldAndANullAsAbsent() throws Exception {
        List<Entry> parsed = PautaConformance.parse(json("""
                {"exceptions": [
                  {"rule": "A-01", "level": "MUST", "url": "u", "kind": "pending", "reason": "R.", "link": "l"},
                  {"rule": "A-02", "level": "SHOULD", "url": "v", "kind": "not-applicable", "reason": "S.", "link": null}
                ]}"""));
        assertEquals(new Entry("A-01", "MUST", "u", Kind.PENDING, "R.", "l"), parsed.get(0));
        assertNull(parsed.get(1).link());
        assertEquals(Kind.NOT_APPLICABLE, parsed.get(1).kind());
        assertTrue(PautaConformance.parse(json("{}")).isEmpty());
    }

    @Test
    void readsTheCheckedList() throws Exception {
        Map<String, Object> root = json("""
                {"exceptions": [], "checked": [
                  {"rule": "SET-02", "edition": "6.0.0", "date": "2026-11-10"},
                  {"rule": "ACC-07", "edition": "6.0.0", "date": "2026-11-10", "version": "1.2.0"}
                ]}""");
        assertEquals(
                List.of(
                        new Checked("SET-02", "6.0.0", "2026-11-10", null),
                        new Checked("ACC-07", "6.0.0", "2026-11-10", "1.2.0")),
                PautaConformance.parseChecked(root));
        assertTrue(PautaConformance.parseChecked(json("{}")).isEmpty());
    }

    @Test
    void editionsCompareByNumberNotByText() {
        assertTrue(compare("4.10.0", "4.9.0") > 0);
        assertTrue(compare("5.0.0", "6.0.0") < 0);
        assertEquals(0, compare("6.0.0", "6.0.0"));
    }

    // ---- pauta.json against the edition (PAUTA-09, PAUTA-10) ----

    private static String read(String file) throws Exception {
        return Files.readString(Path.of(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    static String pomEdition() throws Exception {
        Matcher m =
                Pattern.compile("<pauta\\.version>([^<]+)</pauta\\.version>").matcher(read("pom.xml"));
        assertTrue(m.find(), "pom.xml defines pauta.version");
        return m.group(1).strip();
    }

    private static Map<String, Object> edition() throws Exception {
        try (InputStream in = Files.newInputStream(Path.of("src/test/resources/pauta-rules.json"))) {
            return PautaConformance.object(PautaConformance.read(in));
        }
    }

    private static Map<String, Map<String, Object>> rules() throws Exception {
        Map<String, Map<String, Object>> rules = new HashMap<>();
        for (Object rule : PautaConformance.list(edition().get("rules"))) {
            Map<String, Object> r = PautaConformance.object(rule);
            rules.put(PautaConformance.text(r, "id"), r);
        }
        return rules;
    }

    private static Map<String, Object> file() throws Exception {
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/com/torrenta/pauta.json"))) {
            return PautaConformance.object(PautaConformance.read(in));
        }
    }

    @Test
    void theRulesCopyIsTheEditionThePomNames() throws Exception {
        assertEquals(
                pomEdition(),
                PautaConformance.text(edition(), "edition"),
                "replace pauta-rules.json with this edition's");
        assertTrue(rules().size() > 100);
    }

    @Test
    void theBundledFileIsTheOneTheAppReads() throws Exception {
        assertEquals(PautaConformance.parse(file()), PautaConformance.exceptions());
    }

    @Test
    void everyEntryNamesARuleOfTheEditionWithItsLevelAndAddress() throws Exception {
        Map<String, Map<String, Object>> rules = rules();
        Set<String> seen = new HashSet<>();
        for (Object item : PautaConformance.list(file().get("exceptions"))) {
            Map<String, Object> node = PautaConformance.object(item);
            String id = PautaConformance.text(node, "rule");
            for (String field : List.of("rule", "level", "url", "kind", "reason")) {
                assertFalse(PautaConformance.text(node, field).isBlank(), id + " has no " + field);
            }
            Map<String, Object> rule = rules.get(id);
            assertNotNull(rule, id + " is not a rule of Pauta " + pomEdition());
            assertTrue(seen.add(id), id + " appears twice");
            assertEquals(PautaConformance.text(rule, "level"), PautaConformance.text(node, "level"), id + "'s level");
            assertEquals(PautaConformance.text(rule, "url"), PautaConformance.text(node, "url"), id + "'s url");
        }
    }

    @Test
    void eachKindHasWhatItNeeds() throws Exception {
        String repo = Pattern.quote(AppInfo.GITHUB_REPO);
        Pattern issue = Pattern.compile("https://github\\.com/" + repo + "/issues/\\d+");
        Pattern decision = Pattern.compile("https://github\\.com/" + repo + "/blob/master/(docs/decisions/[^/]+\\.md)");
        for (Entry e : PautaConformance.parse(file())) {
            String link = e.link();
            switch (e.kind()) {
                case NOT_APPLICABLE -> assertNull(link, e.rule() + ": a not-applicable entry has no link");
                // PAUTA-16: only a template records what only an app made from it can meet.
                case APP_ONLY -> throw new AssertionError(e.rule() + ": Torrenta is not a template");
                case PENDING -> {
                    assertNotNull(link, e.rule() + ": a pending entry links its issue");
                    assertTrue(issue.matcher(link).matches(), e.rule() + ": not an issue in this repository: " + link);
                }
                case DEVIATION -> {
                    assertEquals("SHOULD", e.level(), e.rule() + ": only a SHOULD can be a deviation");
                    assertNotNull(link, e.rule() + ": a deviation links its decision record");
                    Matcher m = decision.matcher(link);
                    assertTrue(m.matches(), e.rule() + ": not a decision record: " + link);
                    Path record = Path.of(m.group(1));
                    assertTrue(Files.exists(record), record + " is missing");
                    assertTrue(read(record.toString()).contains(e.rule()), record + " does not name " + e.rule());
                }
            }
            // PAUTA-08: one plain sentence for the user, without rule text or IDs.
            assertTrue(e.reason().endsWith("."), e.rule() + ": the reason is a sentence");
            assertFalse(e.reason().matches(".*\\b[A-Z]{2,6}-\\d{2,3}\\b.*"), e.rule() + ": the reason names a rule");
        }
    }

    // ---- the checked list (PAUTA-18) ----

    @Test
    void eachCheckedEntryIsWellFormedAndCurrent() throws Exception {
        Map<String, Map<String, Object>> rules = rules();
        Set<String> excepted = new HashSet<>();
        for (Entry e : PautaConformance.parse(file())) excepted.add(e.rule());
        String pom = pomEdition();
        Set<String> seen = new HashSet<>();
        for (Checked c : PautaConformance.parseChecked(file())) {
            String id = c.rule();
            assertFalse(c.edition().isBlank() || c.date().isBlank(), "checked " + id + " is missing a field");
            assertTrue(c.date().matches("\\d{4}-\\d{2}-\\d{2}"), "checked " + id + "'s date");
            Map<String, Object> rule = rules.get(id);
            assertNotNull(rule, "checked " + id + " is not a rule of Pauta " + pom);
            assertEquals(
                    "by hand",
                    PautaConformance.text(PautaConformance.object(rule.get("check")), "kind"),
                    "checked " + id + ": only a rule checked by hand is recorded");
            assertTrue(seen.add(id), "checked " + id + " appears twice");
            assertFalse(excepted.contains(id), id + " is both checked and an exception");
            assertTrue(compare(c.edition(), pom) <= 0, "checked " + id + ": " + c.edition() + " is newer than " + pom);
            String changed = PautaConformance.text(rule, "changed");
            if (changed.isEmpty()) changed = pom;
            assertTrue(
                    compare(c.edition(), changed) >= 0,
                    "checked " + id + " is stale: the rule changed in " + changed + "; check it again");
        }
    }

    /** Compares two editions number by number: 4.10.0 is newer than 4.9.0. */
    private static int compare(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    // ---- the README (PAUTA-15) ----

    @Test
    void theReadmeNamesTheEditionAndTheConformanceAndLinksTheDocsPage() throws Exception {
        String edition = pomEdition();
        Conformance conformance = PautaConformance.conformance();
        String readme = read("README.md");
        String docs = AppInfo.pautaDocsUrl();

        Matcher badge = Pattern.compile(
                        "\\[!\\[Pauta]\\(https://img\\.shields\\.io/badge/Pauta-([0-9.]+)%20%C2%B7%20(\\w+)-(\\w+)\\)]\\(([^)]+)\\)")
                .matcher(readme);
        assertTrue(badge.find(), "README has the Pauta badge");
        assertEquals(edition, badge.group(1), "the badge's edition");
        assertEquals(conformance.english(), badge.group(2), "the badge's conformance");
        // Green for Complete, blue for Core, amber for Partial (Pauta's README badges).
        String color =
                switch (conformance) {
                    case COMPLETE -> "2ea043";
                    case CORE -> "5b8def";
                    case PARTIAL -> "d29922";
                };
        assertEquals(color, badge.group(3), "the badge's colour");
        assertEquals(docs, badge.group(4), "the badge links the conformance page");

        String opening = conformance == Conformance.PARTIAL ? "Working toward" : "Built to";
        String other = conformance == Conformance.PARTIAL ? "Built to [Pauta" : "Working toward [Pauta";
        String line = opening + " [Pauta (the adl desktop apps guidelines)](https://pauta-project.dev/), edition ["
                + edition + "](https://pauta-project.dev/" + edition + "/), [Pauta conformance: "
                + conformance.english() + "](" + docs + ").";
        assertTrue(readme.contains(line), "README's line: " + line);
        assertFalse(readme.contains(other), "README still says " + other);
    }
}
