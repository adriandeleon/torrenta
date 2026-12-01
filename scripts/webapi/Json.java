import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The JSON the web API scripts read and write, with the JDK alone: a reader into maps, lists,
 * strings, booleans, nulls and {@link Num}s, and a writer that prints exactly what Python's
 * {@code json.dumps(value, indent=1, sort_keys=True)} printed, so a recording made by
 * {@code Record.java} reads the same as the ones {@code webapi-record.py} made before it.
 */
final class Json {

    /** A number as written, and whether it was a float: JSON's {@code 1} and {@code 1.0} differ in Python. */
    record Num(String text, boolean real) {}

    private final String s;
    private int i;

    private Json(String s) {
        this.s = s;
    }

    static Object parse(String text) {
        Json p = new Json(text);
        p.space();
        Object v = p.value();
        p.space();
        if (p.i != text.length()) throw p.error("text after the value");
        return v;
    }

    private IllegalArgumentException error(String what) {
        return new IllegalArgumentException(what + " at " + i);
    }

    private void space() {
        while (i < s.length() && " \t\r\n".indexOf(s.charAt(i)) >= 0) i++;
    }

    private Object value() {
        if (i >= s.length()) throw error("end of text");
        char c = s.charAt(i);
        switch (c) {
            case '{' -> {
                i++;
                Map<String, Object> map = new LinkedHashMap<>();
                space();
                if (s.charAt(i) == '}') {
                    i++;
                    return map;
                }
                while (true) {
                    space();
                    String key = string();
                    space();
                    expect(':');
                    space();
                    map.put(key, value());
                    space();
                    if (s.charAt(i) == ',') i++;
                    else {
                        expect('}');
                        return map;
                    }
                }
            }
            case '[' -> {
                i++;
                List<Object> list = new ArrayList<>();
                space();
                if (s.charAt(i) == ']') {
                    i++;
                    return list;
                }
                while (true) {
                    space();
                    list.add(value());
                    space();
                    if (s.charAt(i) == ',') i++;
                    else {
                        expect(']');
                        return list;
                    }
                }
            }
            case '"' -> {
                return string();
            }
            default -> {
                if (s.startsWith("true", i)) {
                    i += 4;
                    return Boolean.TRUE;
                }
                if (s.startsWith("false", i)) {
                    i += 5;
                    return Boolean.FALSE;
                }
                if (s.startsWith("null", i)) {
                    i += 4;
                    return null;
                }
                int start = i;
                boolean real = false;
                while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
                    if (".eE".indexOf(s.charAt(i)) >= 0) real = true;
                    i++;
                }
                if (start == i) throw error("not a value");
                return new Num(s.substring(start, i), real);
            }
        }
    }

    private void expect(char c) {
        if (i >= s.length() || s.charAt(i) != c) throw error("expected '" + c + "'");
        i++;
    }

    private String string() {
        expect('"');
        StringBuilder out = new StringBuilder();
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return out.toString();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char e = s.charAt(i++);
            switch (e) {
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    out.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    i += 4;
                }
                default -> out.append(e);
            }
        }
    }

    // ---- writing, as Python's json.dumps(v, indent=1, sort_keys=True) ----

    static String dump(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value, 0);
        return out.toString();
    }

    private static void write(StringBuilder out, Object v, int depth) {
        if (v == null) out.append("null");
        else if (v instanceof Boolean b) out.append(b ? "true" : "false");
        else if (v instanceof Num n) out.append(n.real() ? pyFloat(n.text()) : new BigInteger(n.text()).toString());
        else if (v instanceof String str) quote(out, str);
        else if (v instanceof List<?> list) {
            if (list.isEmpty()) {
                out.append("[]");
                return;
            }
            out.append("[\n");
            for (int k = 0; k < list.size(); k++) {
                out.append(" ".repeat(depth + 1));
                write(out, list.get(k), depth + 1);
                out.append(k + 1 < list.size() ? ",\n" : "\n");
            }
            out.append(" ".repeat(depth)).append(']');
        } else if (v instanceof Map<?, ?> map) {
            if (map.isEmpty()) {
                out.append("{}");
                return;
            }
            // Python sorts by code point, as TreeMap's natural order of String does for the BMP.
            TreeMap<String, Object> sorted = new TreeMap<>();
            map.forEach((k, x) -> sorted.put((String) k, x));
            out.append("{\n");
            int k = 0;
            for (Map.Entry<String, Object> e : sorted.entrySet()) {
                out.append(" ".repeat(depth + 1));
                quote(out, e.getKey());
                out.append(": ");
                write(out, e.getValue(), depth + 1);
                out.append(++k < sorted.size() ? ",\n" : "\n");
            }
            out.append(" ".repeat(depth)).append('}');
        } else throw new IllegalArgumentException("not JSON: " + v);
    }

    /** Python's ensure_ascii quoting: the usual escapes, and everything outside ASCII as {@code \\uXXXX}. */
    private static void quote(StringBuilder out, String str) {
        out.append('"');
        for (int k = 0; k < str.length(); k++) {
            char c = str.charAt(k);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20 || c > 0x7e) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    /**
     * {@code repr(float(text))}: the shortest digits that read back as the same double, in
     * positional form from 1e-4 up to below 1e16 (with ".0" when whole), else as d.ddde±XX.
     */
    static String pyFloat(String text) {
        double d = Double.parseDouble(text);
        if (Double.isNaN(d)) return "NaN";
        if (Double.isInfinite(d)) return d > 0 ? "Infinity" : "-Infinity";
        if (d == 0) return (1 / d < 0) ? "-0.0" : "0.0";
        // Java's Double.toString is the shortest round-trip form since JDK 19.
        BigDecimal shortest = new BigDecimal(Double.toString(Math.abs(d))).stripTrailingZeros();
        String digits = shortest.unscaledValue().toString();
        int exponent = digits.length() - 1 - shortest.scale(); // of the first digit
        String sign = d < 0 ? "-" : "";
        if (exponent < -4 || exponent >= 16) {
            String mantissa = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
            return sign + mantissa + "e" + (exponent < 0 ? "-" : "+") + String.format("%02d", Math.abs(exponent));
        }
        String plain = shortest.toPlainString();
        return sign + (plain.contains(".") ? plain : plain + ".0");
    }
}
