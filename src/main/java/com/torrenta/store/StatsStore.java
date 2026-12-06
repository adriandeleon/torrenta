package com.torrenta.store;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * The all-time totals that outlive a session: bytes down and up, seconds active. One small JSON
 * file, {@code stats.json} in the config folder (a {@link StatsFile}, PLAT-14), this machine's and
 * never synced: it is a record of what this computer moved, not a preference.
 *
 * <p>The engine owns the arithmetic: it loads the totals at start, and writes {@code loaded +
 * this session} every few minutes and at stop, so a crash costs a few minutes of counting and
 * nothing is ever counted twice. Writes are atomic (a temp file beside the target, then a move).
 */
public final class StatsStore {

    private static final Logger LOG = Logger.getLogger(StatsStore.class.getName());

    public static final String FILE_NAME = "stats.json";

    /** Where builds before 0.5.2 kept the totals; read once, then set aside as {@code .pre-json.bak}. */
    public static final String LEGACY_FILE_NAME = "stats.properties";

    /** The file's schema (SET-09): 1 added the {@code schema} key, 2 moved the totals to JSON. */
    public static final int SCHEMA_VERSION = 2;

    static final String DOWNLOAD = "download.bytes";
    static final String UPLOAD = "upload.bytes";
    static final String ACTIVE = "active.seconds";

    /** The file's content. */
    record StatsFile(int schema, long downloadBytes, long uploadBytes, long activeSeconds) {}

    private final Path file;

    public StatsStore(Path file) {
        this.file = file;
    }

    public Path file() {
        return file;
    }

    /**
     * The totals on disk; zero when there is no file yet or it cannot be read (and said once). An
     * older build's {@code stats.properties} is read when there is no {@code stats.json}, written
     * as JSON at once and set aside.
     */
    public Totals load() {
        if (!Files.isRegularFile(file)) return loadLegacy(file.resolveSibling(LEGACY_FILE_NAME));
        try {
            int version = ConfigJson.schemaOf(file);
            if (version > SCHEMA_VERSION) {
                // A newer Torrenta's totals: kept aside, counted from zero here (SET-10).
                ConfigSchema.keepNewer(file, version);
                return Totals.ZERO;
            }
            return totals(ConfigJson.read(file, StatsFile.class));
        } catch (IOException | IllegalArgumentException e) {
            LOG.warning("The statistics file " + file + " is unreadable (" + e.getMessage() + "); starting from zero");
            return Totals.ZERO;
        }
    }

    private Totals loadLegacy(Path legacy) {
        if (!Files.isRegularFile(legacy)) return Totals.ZERO;
        Totals totals;
        try {
            String text = Files.readString(legacy, StandardCharsets.UTF_8);
            Properties p = new Properties();
            p.load(new StringReader(text));
            int version = ConfigSchema.propertiesVersion(p);
            if (version > SCHEMA_VERSION) {
                ConfigSchema.keepNewer(legacy, version);
                return Totals.ZERO;
            }
            totals = decodeLegacy(text);
        } catch (IOException | IllegalArgumentException e) {
            LOG.warning(
                    "The statistics file " + legacy + " is unreadable (" + e.getMessage() + "); starting from zero");
            return Totals.ZERO;
        }
        try {
            save(totals);
            Files.move(
                    legacy,
                    legacy.resolveSibling(legacy.getFileName() + Settings.LEGACY_SUFFIX),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.warning(
                    "Could not move the statistics to " + file + " (" + e.getMessage() + "); read again next start");
        }
        return totals;
    }

    public void save(Totals totals) throws IOException {
        ConfigJson.write(file, content(totals));
    }

    /** The file's content for {@code totals}. Pure. */
    static StatsFile content(Totals totals) {
        return new StatsFile(SCHEMA_VERSION, totals.download(), totals.upload(), totals.activeSeconds());
    }

    /** The totals in a file's content; a negative count is an error. Pure. */
    static Totals totals(StatsFile read) {
        for (long n : new long[] {read.downloadBytes(), read.uploadBytes(), read.activeSeconds()})
            if (n < 0) throw new IllegalArgumentException("a negative count: " + n);
        return new Totals(read.downloadBytes(), read.uploadBytes(), read.activeSeconds());
    }

    /**
     * The totals in an older build's {@code stats.properties}; a missing key is zero, a value that is
     * not a number is an error.
     */
    static Totals decodeLegacy(String text) {
        Properties p = new Properties();
        try {
            p.load(new StringReader(text));
        } catch (IOException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        return new Totals(number(p, DOWNLOAD), number(p, UPLOAD), number(p, ACTIVE));
    }

    private static long number(Properties p, String key) {
        String value = p.getProperty(key, "0").trim();
        try {
            long n = Long.parseLong(value);
            if (n < 0) throw new IllegalArgumentException(key + " is negative: " + value);
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " is not a number: " + value);
        }
    }

    /** What is kept: payload bytes down and up, and seconds with the engine running. */
    public record Totals(long download, long upload, long activeSeconds) {

        public static final Totals ZERO = new Totals(0, 0, 0);

        /** These totals with a session's counts added. */
        public Totals plus(long download, long upload, long activeSeconds) {
            return new Totals(this.download + download, this.upload + upload, this.activeSeconds + activeSeconds);
        }

        public Totals plus(Totals other) {
            return plus(other.download, other.upload, other.activeSeconds);
        }
    }
}
