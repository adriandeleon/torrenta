package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.torrenta.engine.Category;
import com.torrenta.engine.TorrentLabels;
import org.jspecify.annotations.Nullable;

/**
 * The categories and tags that exist, whether or not a torrent carries them: {@code
 * categories.json} and {@code tags.json} in the config folder.
 *
 * <p>Which torrent carries which is the engine's business and lives beside the resume data; this
 * is the list the dialogs and the sidebar offer. Both files are small JSON documents a person can
 * edit, written whole and atomically on every change, as the settings file is. Kept in memory
 * after {@link #load()}; an unreadable file is logged and treated as empty, never thrown.
 * Synchronized: the dialogs write on the FX thread while the window reads from its poll.
 */
public final class LabelStore {

    private static final Logger LOG = Logger.getLogger(LabelStore.class.getName());

    public static final String CATEGORIES_FILE = "categories.json";
    public static final String TAGS_FILE = "tags.json";

    /** The files' schema (SET-09): 1 added the version, around the same list as before. */
    public static final int SCHEMA_VERSION = 1;

    static final java.util.List<java.util.function.UnaryOperator<String>> MIGRATIONS =
            java.util.List.of(ConfigSchema.ADDED_A_FIELD);

    private final Path dir;
    private final TreeMap<String, Category> categories = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final TreeSet<String> tags = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private volatile Runnable onChanged = () -> {};

    public LabelStore(Path dir) {
        this.dir = dir;
    }

    public Path dir() {
        return dir;
    }

    /** Runs {@code listener} after every write, on the writing thread; how a change reaches settings sync. */
    public void setOnChanged(java.lang.@org.jspecify.annotations.Nullable Runnable listener) {
        onChanged = listener == null ? () -> {} : listener;
    }

    /** Reads both files; missing is empty, unreadable is empty and a log line. */
    public synchronized void load() {
        categories.clear();
        tags.clear();
        Path c = dir.resolve(CATEGORIES_FILE);
        if (Files.isRegularFile(c)) {
            try {
                for (Category category : parseCategories(ConfigSchema.readList(c, MIGRATIONS)))
                    categories.put(category.name(), category);
            } catch (IOException | RuntimeException e) {
                ConfigBackup.keepCorrupt(c, e);
                LOG.log(Level.WARNING, "Could not read " + c + "; no categories", e);
                categories.clear();
            }
        }
        Path t = dir.resolve(TAGS_FILE);
        if (Files.isRegularFile(t)) {
            try {
                tags.addAll(parseTags(ConfigSchema.readList(t, MIGRATIONS)));
            } catch (IOException | RuntimeException e) {
                ConfigBackup.keepCorrupt(t, e);
                LOG.log(Level.WARNING, "Could not read " + t + "; no tags", e);
                tags.clear();
            }
        }
    }

    /** Every category, by name ignoring case. */
    public synchronized List<Category> categories() {
        return List.copyOf(categories.values());
    }

    public synchronized Optional<Category> category(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        return Optional.ofNullable(categories.get(name.trim()));
    }

    /** Every tag, sorted ignoring case. */
    public synchronized List<String> tags() {
        return List.copyOf(tags);
    }

    /** Adds the category, or replaces the one of that name (its save path, say). Written at once. */
    public synchronized void putCategory(Category category) throws IOException {
        categories.remove(category.name());
        categories.put(category.name(), category);
        writeCategories();
    }

    public synchronized void removeCategory(String name) throws IOException {
        if (categories.remove(name == null ? "" : name.trim()) != null) writeCategories();
    }

    /** Adds the ones not there yet, normalised as a torrent's tags are; written if any was new. */
    public synchronized void addTags(Collection<String> names) throws IOException {
        if (tags.addAll(TorrentLabels.normalizeTags(names))) writeTags();
    }

    public synchronized void removeTag(String name) throws IOException {
        if (tags.remove(name == null ? "" : name.trim())) writeTags();
    }

    private void writeCategories() throws IOException {
        // The text made on the writer's thread from a copy (PERF-01): the caller never waits for the disk.
        List<Category> copy = List.copyOf(categories.values());
        StoreWrites.later(
                dir.resolve(CATEGORIES_FILE), () -> ConfigSchema.wrapList(SCHEMA_VERSION, formatCategories(copy)));
        onChanged.run();
    }

    private void writeTags() throws IOException {
        List<String> copy = List.copyOf(tags);
        StoreWrites.later(dir.resolve(TAGS_FILE), () -> ConfigSchema.wrapList(SCHEMA_VERSION, formatTags(copy)));
        onChanged.run();
    }

    /** Written beside the file and moved into place, so a crash mid-write never truncates it. */
    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".part");
        try {
            Files.writeString(tmp, text);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ---- the two formats, pure ------------------------------------------------------------------

    /** One category as the file holds it. */
    record CategoryEntry(@Nullable String name, @Nullable String savePath) {}

    /** {@code [{"name":"…","savePath":"…"}, …]}. */
    public static String formatCategories(Collection<Category> categories) {
        return ConfigJson.list(categories.stream()
                .map(c -> new CategoryEntry(c.name(), c.savePath()))
                .toList());
    }

    /** The inverse; an entry without a usable name is skipped, anything else unreadable throws. */
    public static List<Category> parseCategories(String text) throws IOException {
        List<Category> out = new ArrayList<>();
        for (CategoryEntry e : ConfigJson.items(text == null ? "" : text, CategoryEntry.class, "categories")) {
            String name = e.name() == null ? "" : e.name();
            if (!name.isBlank()) out.add(new Category(name, e.savePath() == null ? "" : e.savePath()));
        }
        return out;
    }

    /** {@code ["…", …]}. */
    public static String formatTags(Collection<String> tags) {
        return ConfigJson.list(List.copyOf(tags));
    }

    /** The inverse, normalised; anything that is not a list throws, an entry that is not text is skipped. */
    public static List<String> parseTags(String text) throws IOException {
        return TorrentLabels.normalizeTags(ConfigJson.items(text == null ? "" : text, String.class, "tags"));
    }
}
