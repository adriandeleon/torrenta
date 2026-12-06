package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

/**
 * The schema version every config file carries (SET-09, Pauta 6.2.0), and what a load does with
 * one written by a newer build (SET-10).
 *
 * <ul>
 *   <li>A list file is {@code {"schema": N, "items": [...]}}; a bare list, as builds before
 *       versions wrote, is version 0 ({@link #unwrapList}, {@link #wrapList}).
 *   <li>An object file has a {@value #FIELD} field beside its own; none is version 0 ({@link
 *       #objectVersion}). Its readers skip a field they do not know, so an older build still reads
 *       it.
 *   <li>A properties file has a {@value #FIELD} key ({@link #propertiesVersion}).
 * </ul>
 *
 * Each store declares its {@code SCHEMA_VERSION} and one step per version below it, {@code v → v+1}
 * ({@link #migrate}); a version that only added a field has the identity step. A file newer than
 * the build is kept beside itself as {@code <name>.v<N>.bak} ({@link #keepNewer}) and the defaults
 * load: this build cannot know what the newer one meant.
 */
public final class ConfigSchema {

    private static final Logger LOG = Logger.getLogger(ConfigSchema.class.getName());

    /** The field, or key, that holds the version. */
    public static final String FIELD = "schema";

    /** A list file's entries, under this name beside the version. */
    public static final String ITEMS = "items";

    private ConfigSchema() {}

    /** A file of a version above this build's: thrown by a decoder, caught by the load. */
    public static final class NewerThanThisBuild extends IOException {
        private final int version;

        public NewerThanThisBuild(int version, int supported) {
            super("schema " + version + " is newer than this build's " + supported);
            this.version = version;
        }

        public int version() {
            return version;
        }

        @Override
        public String getMessage() {
            String m = super.getMessage();
            return m == null ? "newer schema" : m;
        }
    }

    /** A list file read: its version and its entries' JSON, a list. */
    public record Listed(int version, String items) {}

    /** {@code text} as a list file: a bare list is version 0, else the object's version and items. */
    public static Listed unwrapList(String text) throws IOException {
        JsonNode node = tree(text, "not a list file");
        if (node != null && node.isArray()) return new Listed(0, text);
        if (node == null || !node.isObject()) throw new IOException("neither a list nor a versioned list");
        JsonNode version = node.get(FIELD);
        if (version == null || !version.isInt()) throw new IOException("a versioned list without its " + FIELD);
        JsonNode items = node.get(ITEMS);
        return new Listed(
                version.intValue(),
                items == null || !items.isArray() ? "[]" : ConfigJson.MAPPER.writeValueAsString(items));
    }

    private static @Nullable JsonNode tree(String text, String what) throws IOException {
        try {
            return ConfigJson.MAPPER.readTree(text);
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            throw new IOException(what + ": " + e.getOriginalMessage(), e);
        }
    }

    /** A list file as written: its version and its entries. */
    record ListFile(int schema, JsonNode items) {}

    /** The step of a version that only added the version itself, or a field older readers skip. */
    public static final UnaryOperator<String> ADDED_A_FIELD = UnaryOperator.identity();

    /**
     * A list file's entries at the version {@code steps} brings them to: read, unwrapped and
     * migrated. A newer file throws {@link NewerThanThisBuild}, which {@link ConfigBackup#keepCorrupt}
     * keeps as {@code <name>.v<N>.bak}.
     */
    public static String readList(Path file, List<UnaryOperator<String>> steps) throws IOException {
        Listed listed = unwrapList(Files.readString(file));
        return migrate(listed.version(), steps, listed.items());
    }

    /** {@code items}, a JSON list, as a list file of {@code version}. */
    public static String wrapList(int version, String items) {
        try {
            return ConfigJson.text(new ListFile(version, ConfigJson.MAPPER.readTree(items)));
        } catch (IOException e) {
            throw new IllegalArgumentException("not a JSON list: " + e.getMessage(), e);
        }
    }

    /** An object file's version: its top-level {@value #FIELD} field, or 0 without one. */
    public static int objectVersion(String text) throws IOException {
        JsonNode node = tree(text, "not an object file");
        if (node == null || !node.isObject()) return 0;
        JsonNode version = node.get(FIELD);
        return version != null && version.isInt() ? version.intValue() : 0;
    }

    /** A properties file's version: its {@value #FIELD} key, or 0 without one (or one that does not read). */
    public static int propertiesVersion(java.util.Properties properties) {
        try {
            return Integer.parseInt(properties.getProperty(FIELD, "0").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * {@code text} of {@code from} brought to {@code steps.size()}, one step at a time: {@code
     * steps.get(v)} turns version {@code v} into {@code v + 1}. A newer version throws.
     */
    public static String migrate(int from, List<UnaryOperator<String>> steps, String text) throws NewerThanThisBuild {
        if (from > steps.size()) throw new NewerThanThisBuild(from, steps.size());
        String out = text;
        for (int v = Math.max(0, from); v < steps.size(); v++)
            out = steps.get(v).apply(out);
        return out;
    }

    /** Where a newer {@code file} of {@code version} is kept: {@code <name>.v<version>.bak}. */
    public static Path backupOf(Path file, int version) {
        return file.resolveSibling(file.getFileName() + ".v" + version + ".bak");
    }

    /** Copies {@code file} to {@link #backupOf} and logs it; never throws, as the caller is a load. */
    public static void keepNewer(Path file, int version) {
        Path backup = backupOf(file, version);
        try {
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            LOG.warning(file + " was written by a newer Torrenta (schema " + version + "); kept as " + backup
                    + ", defaults load");
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, file + " was written by a newer Torrenta, and could not be kept aside", e);
        }
    }
}
