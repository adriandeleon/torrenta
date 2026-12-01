import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Compares two recordings of {@code Record.java} by shape: qBittorrent's against Torrenta's.
 *
 * <pre>java scripts/webapi/Compare.java QBITTORRENT_DIR TORRENTA_DIR</pre>
 *
 * <p>For every answer both recorded: a field one has and the other lacks, and a field whose value
 * is of another kind (number, string, bool, null, array, object; 0 and 0.0 are both numbers), down
 * through the rows of a list and the values of a map; then every request whose status differs.
 * Values are not compared: two servers with two clocks never agree on them. Exits 1 when anything
 * differs.
 */
public final class Compare {

    static String kind(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean) return "bool";
        if (v instanceof Json.Num) return "number";
        if (v instanceof String) return "string";
        if (v instanceof List<?>) return "array";
        return "object";
    }

    /** A map keyed by hash or address is a table: every key 20 characters or more, or with a colon. */
    private static boolean keyed(Map<?, ?> m) {
        return !m.isEmpty() && m.keySet().stream().map(String::valueOf).allMatch(k -> k.length() >= 20 || k.contains(":"));
    }

    static void compare(String where, Object a, Object b, List<String> out) {
        if (!kind(a).equals(kind(b))) {
            out.add(where + ": " + kind(a) + " there, " + kind(b) + " here");
            return;
        }
        if (a instanceof Map<?, ?> ma && b instanceof Map<?, ?> mb) {
            if (keyed(ma) && keyed(mb)) {
                // Row against the same row where both have it, else against their first.
                Object first = ma.values().iterator().next();
                for (Map.Entry<?, ?> e : mb.entrySet()) {
                    String k = String.valueOf(e.getKey());
                    Object theirs = ma.containsKey(k) ? ma.get(k) : first;
                    compare(where + "[" + k.substring(0, Math.min(8, k.length())) + "]", theirs, e.getValue(), out);
                }
                return;
            }
            boolean subset = where.equals("preferences"); // Torrenta reports the keys it has a setting for
            boolean moment = where.endsWith("-diff"); // what a diff carries is what moved at that instant
            TreeSet<String> keys = new TreeSet<>();
            ma.keySet().forEach(k -> keys.add(String.valueOf(k)));
            mb.keySet().forEach(k -> keys.add(String.valueOf(k)));
            for (String k : keys) {
                boolean inA = ma.containsKey(k), inB = mb.containsKey(k);
                if ((!inA || !inB) && moment) continue;
                if (!inB && subset) continue;
                if (!inB) out.add(where + "." + k + ": missing here");
                else if (!inA) out.add(where + "." + k + ": not qBittorrent's");
                else compare(where + "." + k, ma.get(k), mb.get(k), out);
            }
        } else if (a instanceof List<?> la && b instanceof List<?> lb && !la.isEmpty() && !lb.isEmpty()) {
            for (int i = 0; i < Math.min(la.size(), lb.size()); i++)
                compare(where + "[" + i + "]", la.get(Math.min(i, la.size() - 1)), lb.get(i), out);
        }
    }

    private static Object read(Path file) throws IOException {
        return Json.parse(Files.readString(file));
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("usage: java scripts/webapi/Compare.java QBITTORRENT_DIR TORRENTA_DIR");
            System.exit(2);
        }
        Path theirs = Path.of(args[0]), ours = Path.of(args[1]);
        List<String> out = new ArrayList<>();
        List<Path> answers;
        try (Stream<Path> files = Files.list(theirs)) {
            answers = files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        for (Path f : answers) {
            String name = f.getFileName().toString();
            if (name.equals("statuses.json") || !Files.exists(ours.resolve(name))) continue;
            compare(name.substring(0, name.length() - ".json".length()), read(f), read(ours.resolve(name)), out);
        }
        Map<?, ?> a = (Map<?, ?>) read(theirs.resolve("statuses.json"));
        Map<?, ?> b = (Map<?, ?>) read(ours.resolve("statuses.json"));
        TreeSet<String> both = new TreeSet<>();
        a.keySet().forEach(k -> {
            if (b.containsKey(k)) both.add(String.valueOf(k));
        });
        for (String name : both) {
            String sa = ((Json.Num) ((Map<?, ?>) a.get(name)).get("status")).text();
            String sb = ((Json.Num) ((Map<?, ?>) b.get(name)).get("status")).text();
            if (!sa.equals(sb)) out.add(name + ": status " + sa + " there, " + sb + " here");
        }
        out.forEach(System.out::println);
        System.out.println(out.size() + " differences");
        System.exit(out.isEmpty() ? 0 : 1);
    }
}
