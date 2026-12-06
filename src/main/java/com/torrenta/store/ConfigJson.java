package com.torrenta.store;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * The config folder's JSON (PLAT-14, Pauta 6.2.0): one {@link ObjectMapper}, which reads and writes
 * every file the stores keep as plain records, so no store builds or parses JSON by hand.
 *
 * <p>Files are indented with sorted keys, so a hand edit and a diff read easily and the same content
 * is the same bytes. A field the record does not know is ignored, so a file an older build wrote, or
 * one a person added a line to, still reads; the file's own {@code schema} decides what is newer.
 */
public final class ConfigJson {

    /** The mapper every store shares; thread-safe once configured. */
    public static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            // A decimal read back as written (0.10 stays 0.10), which a double would not keep.
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private ConfigJson() {}

    /** {@code file} read as {@code type}; an {@link IOException} for a file that does not parse. */
    public static <T> T read(Path file, Class<T> type) throws IOException {
        return MAPPER.readValue(file.toFile(), type);
    }

    /** {@code text} read as {@code type}. */
    public static <T> T parse(String text, Class<T> type) throws IOException {
        return MAPPER.readValue(text, type);
    }

    /** The file's {@code schema} field, 0 when it has none; an {@link IOException} when it does not parse. */
    public static int schemaOf(Path file) throws IOException {
        JsonNode node = MAPPER.readTree(file.toFile());
        JsonNode schema = node == null ? null : node.get(ConfigSchema.FIELD);
        return schema == null ? 0 : schema.asInt(0);
    }

    /** {@code value} as the file's text, ending in a newline. */
    public static String text(Object value) throws IOException {
        return MAPPER.writeValueAsString(value) + "\n";
    }

    /**
     * {@code value} written beside {@code target} and moved over it, so a crash mid-write never
     * leaves half a file.
     */
    public static void write(Path target, Object value) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, target.getFileName().toString(), ".part");
        try {
            Files.writeString(tmp, text(value), StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Settings held as text, as JSON values: a value whose text is exactly a boolean's or a
     * number's is written as one, so the file reads {@code "port": 6881} and {@code "on": true};
     * anything else stays a string. {@link #texts} gives back the same text, so nothing a person
     * typed changes on the way ({@code 007}, {@code 1.50} and {@code 1e3} stay strings). Pure.
     */
    public static SortedMap<String, Object> values(Map<String, String> texts) {
        SortedMap<String, Object> values = new TreeMap<>();
        for (Map.Entry<String, String> e : texts.entrySet()) values.put(e.getKey(), value(e.getValue()));
        return values;
    }

    /** The JSON value for one setting's text. Pure. */
    static Object value(String text) {
        if (text.equals("true")) return Boolean.TRUE;
        if (text.equals("false")) return Boolean.FALSE;
        // Plain digits only: Jackson writes an exponent's number out in full (1E+3 as 1000).
        if (NUMBER.matcher(text).matches()) {
            BigDecimal number = new BigDecimal(text);
            // -0 and -0.0 would come back without their sign.
            if (number.toString().equals(text))
                return number.scale() <= 0 ? (Object) number.toBigIntegerExact() : number;
        }
        return text;
    }

    /** A number as JSON writes it back the same: no sign but minus, no leading zero, no exponent. */
    private static final java.util.regex.Pattern NUMBER =
            java.util.regex.Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?");

    /**
     * The settings' text from their JSON values: a string as it is, a boolean or number as JSON
     * wrote it, anything else (a list or an object a person put in by hand) as its JSON. A null is
     * left out. Pure.
     */
    public static Map<String, String> texts(Map<String, ?> values) {
        Map<String, String> texts = new LinkedHashMap<>();
        for (Map.Entry<String, ?> e : values.entrySet()) {
            Object v = e.getValue();
            if (v == null) continue;
            texts.put(e.getKey(), settingText(v));
        }
        return texts;
    }

    private static String settingText(Object v) {
        if (v instanceof String s) return s;
        if (v instanceof Boolean || v instanceof Number) return v instanceof BigDecimal d ? d.toString() : v.toString();
        try {
            // On one line: a setting's text, not the file's layout.
            return MAPPER.writer().without(SerializationFeature.INDENT_OUTPUT).writeValueAsString(v);
        } catch (IOException e) {
            return v.toString();
        }
    }
}
