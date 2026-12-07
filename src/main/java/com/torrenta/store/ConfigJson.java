package com.torrenta.store;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.jspecify.annotations.Nullable;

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
            // A field a record leaves null is not written: the stores leave out what is at its default.
            .defaultPropertyInclusion(
                    JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.NON_NULL))
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            // A decimal read back as written (0.10 stays 0.10), which a double would not keep.
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            // Text is text: a number or a boolean where a name goes is the wrong kind, as it was to
            // the readers before, not a name spelled with digits.
            .withCoercionConfig(
                    com.fasterxml.jackson.databind.type.LogicalType.Textual,
                    c -> c.setCoercion(
                                    com.fasterxml.jackson.databind.cfg.CoercionInputShape.Integer,
                                    com.fasterxml.jackson.databind.cfg.CoercionAction.Fail)
                            .setCoercion(
                                    com.fasterxml.jackson.databind.cfg.CoercionInputShape.Float,
                                    com.fasterxml.jackson.databind.cfg.CoercionAction.Fail)
                            .setCoercion(
                                    com.fasterxml.jackson.databind.cfg.CoercionInputShape.Boolean,
                                    com.fasterxml.jackson.databind.cfg.CoercionAction.Fail))
            .build();

    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(ConfigJson.class.getName());

    private ConfigJson() {}

    /**
     * {@code json}, a list, read as {@code type}s one at a time: an entry that does not read as one
     * (a hand edit that put a list where a name goes) is skipped and said, and the rest are kept.
     * Anything but a list throws, for the store to keep the file aside.
     */
    public static <T> List<T> items(String json, Class<T> type, String what) throws IOException {
        JsonNode list = MAPPER.readTree(json);
        if (list == null || !list.isArray()) throw new IOException("not a list of " + what);
        return items(list, type, what);
    }

    /** {@code list}'s entries as {@code type}s, as {@link #items(String, Class, String)} reads them; none when it is no list. */
    public static <T> List<T> items(@Nullable JsonNode list, Class<T> type, String what) {
        List<T> out = new ArrayList<>();
        if (list == null || !list.isArray()) return out;
        for (JsonNode entry : list) {
            T read = entry(entry, type, what);
            if (read != null) out.add(read);
        }
        return out;
    }

    /**
     * One entry as {@code type}. A field whose value is of the wrong kind (a word where a number
     * goes) is left out, said, and the entry read again without it, so it takes its default as the
     * hand-written readers before did; an entry that still does not read is skipped. Null for none.
     */
    private static <T> @Nullable T entry(JsonNode entry, Class<T> type, String what) {
        JsonNode node = entry;
        for (int tries = 0; tries < 16; tries++) {
            try {
                return MAPPER.treeToValue(node, type);
            } catch (com.fasterxml.jackson.databind.JsonMappingException e) {
                String field = e.getPath().isEmpty() ? null : e.getPath().get(0).getFieldName();
                if (!(node instanceof com.fasterxml.jackson.databind.node.ObjectNode object)
                        || field == null
                        || !object.has(field)) {
                    LOG.warning("Skipped one of the " + what + " that does not read: " + e.getOriginalMessage());
                    return null;
                }
                LOG.warning("Left out the " + field + " of one of the " + what + ": " + e.getOriginalMessage());
                com.fasterxml.jackson.databind.node.ObjectNode less = object.deepCopy();
                less.remove(field);
                node = less;
            } catch (com.fasterxml.jackson.core.JacksonException e) {
                LOG.warning("Skipped one of the " + what + " that does not read: " + e.getOriginalMessage());
                return null;
            }
        }
        return null;
    }

    /**
     * {@code json}, an object, read as {@code type} with {@link #items}' leniency: a field of the
     * wrong kind is left out and takes its default. A {@code schema} above {@code supported} throws
     * {@link ConfigSchema.NewerThanThisBuild}, for the store to keep the file aside; anything but an
     * object throws too.
     */
    public static <T> T object(String json, Class<T> type, String what, int supported) throws IOException {
        JsonNode node = MAPPER.readTree(json);
        if (node == null || !node.isObject()) throw new IOException("not a " + what);
        JsonNode schema = node.get(ConfigSchema.FIELD);
        if (schema != null && schema.isInt() && schema.intValue() > supported)
            throw new ConfigSchema.NewerThanThisBuild(schema.intValue(), supported);
        T read = entry(node, type, what);
        if (read == null) throw new IOException("not a " + what);
        return read;
    }

    /** {@code value} as compact UTF-8 JSON: a sidecar, one line, as small as a file per torrent should be. */
    public static byte[] bytes(Object value) {
        try {
            return MAPPER.writer().without(SerializationFeature.INDENT_OUTPUT).writeValueAsBytes(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code items} as a JSON list, the text a list file's {@code items} holds. */
    public static String list(List<?> items) {
        try {
            return MAPPER.writeValueAsString(items) + "\n";
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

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
