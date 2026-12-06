package com.torrenta.search;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * A JSON answer as a tree a definition's paths walk: objects as {@link Map}s, arrays as
 * {@link List}s, strings, numbers ({@link Long} or {@link Double}), booleans and
 * {@link #NULL}. Read once by Jackson's {@code ObjectMapper} (a definition file is config, PLAT-14),
 * whose tree is then turned into these.
 *
 * <p>A path is JSON Pointer's shape: {@code /response/docs/0/title}, with {@code ~1} for a slash
 * and {@code ~0} for a tilde in a key; the leading slash is optional and the empty path is the
 * root. Pure.
 */
public final class JsonExtractor {

    /** A JSON {@code null}, kept distinct from "no such member". */
    public static final Object NULL = new Object() {
        @Override
        public String toString() {
            return "null";
        }
    };

    /** A mapper of its own: an answer from the network is held to a nesting depth. */
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            com.fasterxml.jackson.databind.json.JsonMapper.builder(com.fasterxml.jackson.core.JsonFactory.builder()
                            .streamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder()
                                    .maxNestingDepth(200)
                                    .build())
                            .build())
                    .build();

    private JsonExtractor() {}

    /** The whole document; malformed JSON throws. */
    public static Object read(String text) throws IOException {
        com.fasterxml.jackson.databind.JsonNode root;
        try {
            root = JSON.readTree(text == null ? "" : text);
        } catch (com.fasterxml.jackson.core.JacksonException | RuntimeException e) {
            throw new IOException("not JSON: " + e.getMessage(), e);
        }
        if (root == null || root.isMissingNode()) throw new IOException("the answer is empty");
        return value(root);
    }

    private static Object value(com.fasterxml.jackson.databind.JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> e : node.properties())
                map.put(e.getKey(), value(e.getValue()));
            return map;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            for (com.fasterxml.jackson.databind.JsonNode item : node) list.add(value(item));
            return list;
        }
        if (node.isTextual()) return node.textValue();
        if (node.isIntegralNumber()) return node.canConvertToLong() ? (Object) node.longValue() : node.doubleValue();
        if (node.isNumber()) return node.doubleValue();
        if (node.isBoolean()) return node.booleanValue();
        return NULL;
    }

    /**
     * The value at {@code path} under {@code root}: a member by name in an object, by index in a
     * list; null when any step is missing (a JSON null is {@link #NULL}).
     */
    public static @Nullable Object at(@Nullable Object root, String path) {
        Object current = root;
        for (String step : steps(path)) {
            if (current instanceof Map<?, ?> map) {
                if (!map.containsKey(step)) return null;
                current = map.get(step);
            } else if (current instanceof List<?> list) {
                int index;
                try {
                    index = Integer.parseInt(step);
                } catch (NumberFormatException e) {
                    return null;
                }
                if (index < 0 || index >= list.size()) return null;
                current = list.get(index);
            } else {
                return null;
            }
        }
        return current;
    }

    /** The value at {@code path} as text: a string as it is, a number plainly, a boolean as a word; null for a container, a null or nothing. */
    public static @Nullable String text(Object root, String path) {
        return text(at(root, path));
    }

    /** A scalar's text; null for a container, a JSON null or no value. */
    public static @Nullable String text(@Nullable Object value) {
        if (value == null || value == NULL || value instanceof Map || value instanceof List) return null;
        if (value instanceof Double d) {
            return d == Math.rint(d) && !Double.isInfinite(d) ? Long.toString(d.longValue()) : d.toString();
        }
        return value.toString();
    }

    /**
     * The rows at {@code path}: a list's elements, an object's values (an API that keys its rows
     * by id), or nothing.
     */
    public static List<Object> rows(Object root, String path) {
        Object at = at(root, path);
        if (at instanceof List<?> list) return new ArrayList<>(list);
        if (at instanceof Map<?, ?> map) return new ArrayList<>(map.values());
        return List.of();
    }

    /** The path's steps, unescaped; {@code ""} and {@code "/"} are no steps at all. */
    static List<String> steps(String path) {
        List<String> out = new ArrayList<>();
        if (path == null) return out;
        String p = path.trim();
        if (p.startsWith("/")) p = p.substring(1);
        if (p.isEmpty()) return out;
        for (String step : p.split("/", -1)) out.add(step.replace("~1", "/").replace("~0", "~"));
        return out;
    }
}
