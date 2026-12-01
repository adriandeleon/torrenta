import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Records a qBittorrent-API server's answers to one fixed scenario, for the contract test.
 *
 * <pre>java scripts/webapi/Record.java http://127.0.0.1:8080 admin PASSWORD seed.torrent pack.torrent OUT</pre>
 *
 * <p>Plays the same requests against any server that speaks qBittorrent's WebUI API (a real
 * qBittorrent to record the contract, a headless Torrenta to compare against it) and writes each
 * answer under OUT: a JSON object or list as {@code <name>.json}, anything else as
 * {@code <name>.txt}, and every request's status and body in {@code statuses.json}, in the format
 * the recordings in the test resources were written in. The scenario adds two .torrent files and
 * one magnet, files them under a category and tags, and reads every Tier 1 and Tier 2 endpoint
 * Torrenta speaks.
 *
 * <p>SEED is a torrent whose data is already in the server's default save path (it seeds); PACK is
 * a multi-file one that is added stopped. The JDK alone; nothing is sent anywhere but BASE.
 */
public final class Record {

    static final String MAGNET =
            "magnet:?xt=urn:btih:233640c560f1c7062595a16289846e079d074172&dn=Nobody.Serves.This";

    private final String base;
    private final Path out;
    private final HttpClient client;
    private final Map<String, Object> statuses = new LinkedHashMap<>();

    private Record(String base, Path out) {
        this.base = base;
        this.out = out;
        this.client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    /** One answer: its status and its text. */
    record Answer(int status, String text) {}

    private static String form(Map<String, String> fields) {
        return fields.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    /**
     * A GET when {@code form} and {@code files} are both null, else a POST of the form (empty is
     * still a POST) or, with files, of a multipart body. Recorded under {@code name} unless told not to.
     */
    private Answer call(String name, String path, Map<String, String> form, List<Path> files, boolean record)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + "/api/v2/" + path))
                .timeout(Duration.ofSeconds(30))
                .header("Referer", base + "/");
        if (files != null) {
            String boundary = UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (Map.Entry<String, String> e : (form == null ? Map.<String, String>of() : form).entrySet())
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + e.getKey() + "\"\r\n\r\n"
                                + e.getValue() + "\r\n")
                        .getBytes(StandardCharsets.UTF_8));
            for (Path file : files) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"torrents\"; filename=\""
                                + file.getFileName() + "\"\r\nContent-Type: application/x-bittorrent\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                body.write(Files.readAllBytes(file));
                body.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            request.header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        } else if (form != null) {
            request.header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form(form)));
        } else {
            request.GET();
        }
        HttpResponse<byte[]> response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        String text = new String(response.body(), StandardCharsets.UTF_8);
        Answer answer = new Answer(response.statusCode(), text);
        if (record) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("status", new Json.Num(Integer.toString(answer.status()), false));
            entry.put("body", text.length() < 200 ? text : text.substring(0, 200));
            statuses.put(name, entry);
            Object parsed = null;
            try {
                parsed = Json.parse(text);
            } catch (RuntimeException notJson) {
                // written as it came
            }
            if (parsed instanceof Map<?, ?> || parsed instanceof List<?>)
                Files.writeString(out.resolve(name + ".json"), Json.dump(parsed) + "\n");
            else Files.writeString(out.resolve(name + ".txt"), text);
        }
        return answer;
    }

    private Answer get(String name, String path) throws IOException, InterruptedException {
        return call(name, path, null, null, true);
    }

    private Answer post(String name, String path, Map<String, String> form) throws IOException, InterruptedException {
        return call(name, path, form, null, true);
    }

    private static Map<String, String> fields(String... pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int k = 0; k < pairs.length; k += 2) m.put(pairs[k], pairs[k + 1]);
        return m;
    }

    private static Object field(Object row, String key) {
        return ((Map<?, ?>) row).get(key);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 6) {
            System.err.println(
                    "usage: java scripts/webapi/Record.java BASE USER PASSWORD seed.torrent pack.torrent OUT");
            System.exit(2);
        }
        String base = args[0].replaceAll("/+$", "");
        String user = args[1], password = args[2];
        Path seed = Path.of(args[3]), pack = Path.of(args[4]), out = Path.of(args[5]);
        Files.createDirectories(out);
        Record r = new Record(base, out);

        r.get("no-session", "app/version");
        r.post("login-wrong", "auth/login", fields("username", user, "password", password + "x"));
        r.post("login", "auth/login", fields("username", user, "password", password));
        r.get("version", "app/version");
        r.get("webapi-version", "app/webapiVersion");
        r.get("default-save-path", "app/defaultSavePath");
        r.get("preferences", "app/preferences");

        r.post("create-category", "torrents/createCategory", fields("category", "tv", "savePath", ""));
        r.post("create-category-again", "torrents/createCategory", fields("category", "tv", "savePath", ""));
        r.post("create-tags", "torrents/createTags", fields("tags", "keep,old"));
        r.call("add-seed", "torrents/add", fields(), List.of(seed), true);
        r.call("add-pack", "torrents/add", fields("category", "tv", "tags", "keep", "stopped", "true"), List.of(pack), true);
        r.post("add-magnet", "torrents/add", fields("urls", MAGNET, "stopped", "true"));
        r.post("add-nothing", "torrents/add", fields("category", "tv"));
        Thread.sleep(5_000);

        Answer info = r.call("info", "torrents/info", fields("sort", "name"), null, false);
        List<?> rows = (List<?>) Json.parse(info.text());
        String seedHash = rows.stream()
                .filter(row -> field(row, "progress") instanceof Json.Num n && Double.parseDouble(n.text()) == 1)
                .map(row -> (String) field(row, "hash"))
                .findFirst()
                .orElseThrow();
        String packHash = rows.stream()
                .filter(row -> "tv".equals(field(row, "category")))
                .map(row -> (String) field(row, "hash"))
                .findFirst()
                .orElseThrow();

        r.get("info", "torrents/info?sort=name");
        r.get("info-filtered", "torrents/info?filter=completed&category=");
        r.get("properties", "torrents/properties?hash=" + seedHash);
        r.get("properties-unknown", "torrents/properties?hash=ffffffffffffffffffffffffffffffffffffffff");
        r.get("properties-no-hash", "torrents/properties");
        r.get("files", "torrents/files?hash=" + packHash);
        r.get("trackers", "torrents/trackers?hash=" + packHash);
        r.get("webseeds", "torrents/webseeds?hash=" + packHash);
        r.get("piece-states", "torrents/pieceStates?hash=" + seedHash);
        r.get("categories", "torrents/categories");
        r.get("tags", "torrents/tags");
        r.get("transfer", "transfer/info");
        r.get("speed-mode", "transfer/speedLimitsMode");
        r.get("download-limit", "transfer/downloadLimit");
        r.post("torrent-download-limit", "torrents/downloadLimit", fields("hashes", packHash));
        Answer maindata = r.get("maindata", "sync/maindata?rid=0");
        String rid = maindata.status() == 200
                ? ((Json.Num) field(Json.parse(maindata.text()), "rid")).text()
                : "0";
        r.post("set-category", "torrents/setCategory", fields("hashes", seedHash, "category", "tv"));
        r.post("set-category-unknown", "torrents/setCategory", fields("hashes", seedHash, "category", "nope"));
        r.post("file-prio-bad", "torrents/filePrio", fields("hash", packHash, "id", "0", "priority", "4"));
        Thread.sleep(2_000);
        r.get("maindata-diff", "sync/maindata?rid=" + rid);
        r.get("peers", "sync/torrentPeers?rid=0&hash=" + seedHash);
        r.get("log", "log/main");
        r.get("unknown-endpoint", "torrents/noSuchThing");
        r.post("delete", "torrents/delete", fields("hashes", "all", "deleteFiles", "false"));
        r.post("categories-remove", "torrents/removeCategories", fields("categories", "tv"));
        r.post("tags-delete", "torrents/deleteTags", fields("tags", "keep,old"));
        r.post("logout", "auth/logout", fields());

        Files.writeString(out.resolve("statuses.json"), Json.dump(r.statuses) + "\n");
        System.out.println(r.statuses.size() + " requests recorded in " + out);
    }
}
