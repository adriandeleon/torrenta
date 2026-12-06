package com.torrenta.store;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.torrenta.engine.MutableKey;
import com.torrenta.engine.Publication;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The updatable torrents this machine publishes, one {@code keys/<name>.key} each: the key pair,
 * the salt, the current version and the highest number published. Owner-only where the file
 * system has modes, written beside the file and moved into place, and never synced: the secret
 * key is what lets anyone publish versions, and losing the file ends them.
 */
public final class KeyStore {

    private static final Logger LOG = Logger.getLogger(KeyStore.class.getName());

    public static final String DIR = "keys";
    public static final String SUFFIX = ".key";

    private final Path dir;

    /** @param configDir the folder the {@code keys} folder is in */
    public KeyStore(Path configDir) {
        this.dir = configDir.resolve(DIR);
    }

    public Path dir() {
        return dir;
    }

    public Path file(String name) {
        return dir.resolve(name + SUFFIX);
    }

    /** Why {@code name} cannot name a new publication, or empty: a file name on every system. */
    public String problem(String name) {
        String why = nameProblem(name);
        if (!why.isEmpty()) return why;
        return Files.exists(file(name.trim())) ? tr("publish.problem.taken", name.trim()) : "";
    }

    /** The rule alone, pure: letters, digits, dot, dash and underscore, 1 to 64, no leading dot. */
    public static String nameProblem(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) return tr("publish.problem.empty");
        if (n.length() > 64 || !n.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) return tr("publish.problem.name");
        return "";
    }

    /** Every publication found, by name; a file that does not read is said in the debug log and left out. */
    public synchronized List<Publication> list() {
        List<Publication> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*" + SUFFIX)) {
            for (Path f : files) {
                String file = f.getFileName().toString();
                String name = file.substring(0, file.length() - SUFFIX.length());
                try {
                    out.add(read(name, f));
                } catch (IOException | IllegalArgumentException e) {
                    LOG.log(Level.WARNING, "Cannot read the key " + f + ": " + e.getMessage());
                    keepIfNewer(f);
                }
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Cannot list " + dir, e);
        }
        out.sort(java.util.Comparator.comparing(p -> p.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    public synchronized Optional<Publication> load(String name) {
        Path f = file(name);
        if (!Files.isRegularFile(f)) return Optional.empty();
        try {
            return Optional.of(read(name, f));
        } catch (IOException | IllegalArgumentException e) {
            LOG.log(Level.WARNING, "Cannot read the key " + f + ": " + e.getMessage());
            keepIfNewer(f);
            return Optional.empty();
        }
    }

    /**
     * The publication in {@code f}; one an older build wrote as {@code key=value} lines is written
     * again as JSON at once (PLAT-14), the same file replaced in one move, so a crash leaves one or
     * the other and never neither.
     */
    private Publication read(String name, Path f) throws IOException {
        String text = Files.readString(f);
        Publication p = decode(name, text);
        if (!isJson(text)) {
            save(p);
            LOG.info("The key " + f.getFileName() + " moved to JSON");
        }
        return p;
    }

    /** The publication whose current version is torrent {@code id}. */
    public Optional<Publication> ofTorrent(String id) {
        if (id == null || id.isEmpty()) return Optional.empty();
        return list().stream().filter(p -> p.torrentId().equals(id)).findFirst();
    }

    public synchronized void save(Publication p) throws IOException {
        if (!nameProblem(p.name()).isEmpty()) throw new IOException(nameProblem(p.name()));
        Files.createDirectories(dir);
        restrictDir(dir);
        Path target = file(p.name());
        Path tmp = Files.createTempFile(dir, ".torrenta-", ".part");
        try {
            ProfileStore.restrict(tmp);
            Files.writeString(tmp, encode(p));
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void restrictDir(Path dir) {
        try {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        } catch (UnsupportedOperationException | IOException e) {
            LOG.log(Level.FINE, "No POSIX modes for " + dir, e);
        }
    }

    /**
     * A key file's schema (SET-09): 1 was the {@code format} line of the {@code key=value} file before
     * 0.5.2, 2 is the JSON file (PLAT-14), the same values.
     */
    public static final int SCHEMA_VERSION = 2;

    /** A key a newer Torrenta wrote, which this build cannot read, is kept aside before any save (SET-10). */
    private static void keepIfNewer(Path f) {
        try {
            int format = formatOf(Files.readString(f));
            if (format > SCHEMA_VERSION) ConfigSchema.keepNewer(f, format);
        } catch (IOException | RuntimeException e) {
            // Unreadable either way: the warning above said so.
        }
    }

    /** Pure: the file's schema, the JSON's {@code schema} or the older file's {@code format} line; 0 without one. */
    static int formatOf(String text) {
        if (isJson(text)) {
            try {
                return ConfigSchema.objectVersion(text);
            } catch (IOException e) {
                return 0;
            }
        }
        for (String line : text.split("\\R")) {
            if (line.startsWith("format=")) {
                try {
                    return Integer.parseInt(line.substring("format=".length()).trim());
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }

    private static boolean isJson(String text) {
        return text.stripLeading().startsWith("{");
    }

    // ---- the format, pure -----------------------------------------------------------------------

    /** What a key file says to whoever opens it, since JSON has no comments. */
    static final String NOTE = "Torrenta: the key of an updatable torrent. Anyone with this file can publish its"
            + " versions; without it no new version can be published. Keep a copy somewhere safe.";

    /** A key file: the pair, the salt and the torrent's current version, bytes in hex. */
    record KeyFile(
            int schema,
            @Nullable String note,
            @Nullable String publicKey,
            @Nullable String secretKey,
            @Nullable String salt,
            @Nullable String infoHash,
            @Nullable Long seq,
            @Nullable String torrent) {}

    /** The file's JSON, hex for bytes, with a note on top for whoever opens it. */
    public static String encode(Publication p) {
        HexFormat hex = HexFormat.of();
        try {
            return ConfigJson.text(new KeyFile(
                    SCHEMA_VERSION,
                    NOTE,
                    hex.formatHex(p.key().publicKey()),
                    hex.formatHex(p.key().secretKey()),
                    hex.formatHex(p.salt()),
                    p.infoHash(),
                    p.seq(),
                    p.torrentId()));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The publication in {@code text}, the JSON or an older build's {@code key=value} lines; a newer
     * or unknown format, a missing key or bad hex is refused.
     */
    public static Publication decode(String name, String text) {
        if (!isJson(text)) return decodeLines(name, text);
        // Strict, unlike the lists: a key's number must never be guessed, so a field of the wrong
        // kind refuses the file rather than taking a default.
        KeyFile f;
        try {
            int version = ConfigSchema.objectVersion(text);
            if (version > SCHEMA_VERSION) throw new IllegalArgumentException("schema " + version + " is newer");
            f = ConfigJson.parse(text, KeyFile.class);
        } catch (IOException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        if (f.publicKey() == null || f.secretKey() == null) throw new IllegalArgumentException("no key pair");
        HexFormat hex = HexFormat.of();
        return new Publication(
                name,
                new MutableKey(hex.parseHex(f.publicKey()), hex.parseHex(f.secretKey())),
                hex.parseHex(f.salt() == null ? "" : f.salt()),
                f.infoHash() == null ? "" : f.infoHash(),
                f.seq() == null ? 0 : f.seq(),
                f.torrent() == null ? "" : f.torrent());
    }

    /** An older build's file: lines of {@code key=value}, {@code format=1}, hex for bytes. */
    static Publication decodeLines(String name, String text) {
        java.util.Map<String, String> values = new java.util.HashMap<>();
        for (String line : text.split("\\R")) {
            String l = line.strip();
            if (l.isEmpty() || l.startsWith("#")) continue;
            int eq = l.indexOf('=');
            if (eq <= 0) throw new IllegalArgumentException("not a key=value line: " + l);
            values.put(l.substring(0, eq).strip(), l.substring(eq + 1).strip());
        }
        if (!"1".equals(values.get("format"))) throw new IllegalArgumentException("unknown format");
        HexFormat hex = HexFormat.of();
        String pub = values.get("public");
        String secret = values.get("secret");
        if (pub == null || secret == null) throw new IllegalArgumentException("no key pair");
        long seq;
        try {
            seq = Long.parseLong(values.getOrDefault("seq", "0"));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("seq is not a number");
        }
        return new Publication(
                name,
                new MutableKey(hex.parseHex(pub), hex.parseHex(secret)),
                hex.parseHex(values.getOrDefault("salt", "")),
                values.getOrDefault("infoHash", ""),
                seq,
                values.getOrDefault("torrent", ""));
    }
}
