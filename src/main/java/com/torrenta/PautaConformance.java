package com.torrenta;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import org.jspecify.annotations.Nullable;

/**
 * How fully Torrenta conforms to its Pauta edition (PAUTA-02), the app template's helper: computed
 * from the exceptions in {@code pauta.json}, never stored. About and the Pauta window take it from
 * here; the README is held to it by {@code PautaConformanceTest}.
 *
 * <p>Partial when a MUST is pending, Core when a SHOULD is pending, Complete otherwise. A deviation
 * or a not-applicable entry leaves the result alone, and so does a MAY. The {@code checked} list
 * (PAUTA-18) is a record and never enters it. Read with jackson-core's streaming parser into plain
 * maps and lists: the app has no databind.
 */
public final class PautaConformance {

    /** The bundled exceptions, beside {@code build-info.properties}. */
    static final String RESOURCE = "/com/torrenta/pauta.json";

    /** Complete, Core or Partial. Their names live in the catalogs ({@code pauta.conformance.<key>}). */
    public enum Conformance {
        COMPLETE,
        CORE,
        PARTIAL;

        /** The catalog key part: {@code complete}, {@code core}, {@code partial}. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The English word, as the README badge and the environment block write it. */
        public String english() {
            return name().charAt(0) + key().substring(1);
        }
    }

    /** The kinds of exception, in the order the Pauta window lists them (PWIN-05). */
    public enum Kind {
        PENDING("pending", "pending"),
        DEVIATION("deviation", "deviation"),
        APP_ONLY("app-only", "appOnly"),
        NOT_APPLICABLE("not-applicable", "notApplicable");

        private final String json;
        private final String key;

        Kind(String json, String key) {
            this.json = json;
            this.key = key;
        }

        /** How {@code pauta.json} spells it. */
        public String json() {
            return json;
        }

        /** The catalog key part: {@code pauta.kind.<key>}. */
        public String key() {
            return key;
        }

        static Kind parse(String value) {
            for (Kind kind : values()) if (kind.json.equals(value)) return kind;
            throw new IllegalArgumentException("Unknown exception kind: " + value);
        }
    }

    /**
     * One rule the app does not meet as written: its ID, level and URL as the edition's {@code
     * rules.json} has them, the kind, one plain sentence for the user, and for a deviation its
     * decision record, for a pending entry its issue.
     */
    public record Entry(
            String rule,
            String level,
            String url,
            Kind kind,
            String reason,
            @Nullable String link) {}

    /** One rule a person checked by hand and found met (PAUTA-18). A record only. */
    public record Checked(
            String rule,
            String edition,
            String date,
            @Nullable String version) {}

    private static final JsonFactory JSON = new JsonFactory();

    private static volatile @Nullable List<Entry> exceptions;

    private PautaConformance() {}

    /** The bundled file as maps and lists. */
    static Map<String, Object> bundled() {
        try (InputStream in = PautaConformance.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE + " is not bundled");
            return object(read(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The app's own exceptions, read and parsed once; the window calls this at start-up off the FX
     * thread so About and the Pauta window parse nothing on it (PERF-01).
     */
    public static List<Entry> exceptions() {
        List<Entry> parsed = exceptions;
        if (parsed == null) {
            parsed = parse(bundled());
            exceptions = parsed;
        }
        return parsed;
    }

    /** The app's own conformance. */
    public static Conformance conformance() {
        return of(exceptions());
    }

    /** Reads {@code pauta.json}'s {@code exceptions} array. */
    static List<Entry> parse(Map<String, Object> root) {
        List<Entry> entries = new ArrayList<>();
        for (Object item : list(root.get("exceptions"))) {
            Map<String, Object> node = object(item);
            entries.add(new Entry(
                    text(node, "rule"),
                    text(node, "level"),
                    text(node, "url"),
                    Kind.parse(text(node, "kind")),
                    text(node, "reason"),
                    node.get("link") instanceof String link ? link : null));
        }
        return List.copyOf(entries);
    }

    /** Reads {@code pauta.json}'s {@code checked} array; a file without one records nothing. */
    static List<Checked> parseChecked(Map<String, Object> root) {
        List<Checked> checked = new ArrayList<>();
        for (Object item : list(root.get("checked"))) {
            Map<String, Object> node = object(item);
            checked.add(new Checked(
                    text(node, "rule"),
                    text(node, "edition"),
                    text(node, "date"),
                    node.get("version") instanceof String version ? version : null));
        }
        return List.copyOf(checked);
    }

    /** Partial when any MUST is pending, Core when any SHOULD is pending, Complete otherwise. */
    public static Conformance of(List<Entry> exceptions) {
        boolean should = false;
        for (Entry entry : exceptions) {
            if (entry.kind() != Kind.PENDING) continue;
            if ("MUST".equals(entry.level())) return Conformance.PARTIAL;
            if ("SHOULD".equals(entry.level())) should = true;
        }
        return should ? Conformance.CORE : Conformance.COMPLETE;
    }

    /** How many pending exceptions have this level: the number Core's and Partial's sentences give. */
    public static long pending(List<Entry> exceptions, String level) {
        return exceptions.stream()
                .filter(e -> e.kind() == Kind.PENDING && e.level().equals(level))
                .count();
    }

    /** How many exceptions of each kind, in list order; a kind with none is left out. */
    public static Map<Kind, Integer> counts(List<Entry> exceptions) {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        for (Entry entry : exceptions) counts.merge(entry.kind(), 1, Integer::sum);
        return counts;
    }

    /** Pending first, then deviations, app-only, not applicable; MUSTs before SHOULDs, then by ID (PWIN-05). */
    public static List<Entry> sorted(List<Entry> exceptions) {
        return exceptions.stream()
                .sorted(Comparator.comparing(Entry::kind)
                        .thenComparingInt(PautaConformance::levelRank)
                        .thenComparing(Entry::rule))
                .toList();
    }

    private static int levelRank(Entry entry) {
        return switch (entry.level()) {
            case "MUST" -> 0;
            case "SHOULD" -> 1;
            default -> 2;
        };
    }

    /**
     * The environment block's line (ABOUT-09): {@code Pauta conformance: Core (2 exceptions)}. Plain
     * English, like the rest of the block: it goes into bug reports.
     */
    public static String environmentLine(List<Entry> exceptions) {
        int n = exceptions.size();
        String count = n == 0 ? "no exceptions" : n == 1 ? "1 exception" : n + " exceptions";
        return "Pauta conformance: " + of(exceptions).english() + " (" + count + ")";
    }

    /** A pending entry's issue number, {@code #212}, or {@code null} when the link is not an issue. */
    public static @Nullable String issueNumber(String link) {
        int at = link.indexOf("/issues/");
        return at < 0 ? null : "#" + link.substring(at + "/issues/".length());
    }

    /** A deviation's decision record number, {@code 0007}, or {@code null} when the link is not one. */
    public static @Nullable String decisionNumber(String link) {
        int at = link.indexOf("/docs/decisions/");
        if (at < 0) return null;
        String file = link.substring(at + "/docs/decisions/".length());
        int dash = file.indexOf('-');
        return dash > 0 ? file.substring(0, dash) : null;
    }

    // ---- the small JSON reader: objects as maps in file order, arrays as lists, scalars as values ----

    /** Reads one JSON document; the tests read the edition's {@code rules.json} through it too. */
    static Object read(InputStream in) throws IOException {
        try (JsonParser parser = JSON.createParser(in)) {
            JsonToken first = parser.nextToken();
            if (first == null) throw new IOException("empty JSON");
            return value(parser, first);
        }
    }

    /** A JSON null: left out of a map, so a field set to null reads as absent. */
    private static final Object NULL = new Object();

    private static Object value(JsonParser parser, JsonToken token) throws IOException {
        return switch (token) {
            case START_OBJECT -> {
                Map<String, Object> map = new LinkedHashMap<>();
                for (JsonToken t = parser.nextToken(); t != JsonToken.END_OBJECT; t = parser.nextToken()) {
                    String name = parser.currentName();
                    Object v = value(parser, parser.nextToken());
                    if (v != NULL) map.put(name, v);
                }
                yield map;
            }
            case START_ARRAY -> {
                List<Object> list = new ArrayList<>();
                for (JsonToken t = parser.nextToken(); t != JsonToken.END_ARRAY; t = parser.nextToken())
                    list.add(value(parser, t));
                yield list;
            }
            case VALUE_STRING -> parser.getText();
            case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> parser.getNumberValue();
            case VALUE_TRUE -> Boolean.TRUE;
            case VALUE_FALSE -> Boolean.FALSE;
            case VALUE_NULL -> NULL;
            default -> throw new IOException("unexpected " + token);
        };
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(@Nullable Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(@Nullable Object value) {
        return value instanceof List<?> list ? (List<Object>) list : List.of();
    }

    static String text(Map<String, Object> node, String field) {
        return node.get(field) instanceof String s ? s : "";
    }
}
