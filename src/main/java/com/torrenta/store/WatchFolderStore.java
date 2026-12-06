package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.torrenta.engine.WatchFolder;
import org.jspecify.annotations.Nullable;

/**
 * The watch folders: {@code watch-folders.json} in the config folder, one entry per folder.
 *
 * <p>A small JSON document a person can edit, written whole and atomically on every change, as
 * the label store's files are. Not in the settings file, and never synced: a folder is this
 * machine's. Kept in memory after {@link #load()}; an unreadable file is logged and treated as
 * empty, never thrown. Synchronized: the Settings window writes on the FX thread while the
 * watcher reads from its own.
 */
public final class WatchFolderStore {

    private static final Logger LOG = Logger.getLogger(WatchFolderStore.class.getName());

    public static final String FILE = "watch-folders.json";

    /** The files' schema (SET-09): 1 added the version, around the same list as before. */
    public static final int SCHEMA_VERSION = 1;

    static final java.util.List<java.util.function.UnaryOperator<String>> MIGRATIONS =
            java.util.List.of(ConfigSchema.ADDED_A_FIELD);

    private final Path dir;
    private final List<WatchFolder> entries = new ArrayList<>();

    public WatchFolderStore(Path dir) {
        this.dir = dir;
    }

    /** Reads the file; missing is empty, unreadable is empty and a log line. */
    public synchronized void load() {
        entries.clear();
        Path file = dir.resolve(FILE);
        if (!Files.isRegularFile(file)) return;
        try {
            entries.addAll(parse(ConfigSchema.readList(file, MIGRATIONS)));
        } catch (IOException | RuntimeException e) {
            ConfigBackup.keepCorrupt(file, e);
            LOG.log(Level.WARNING, "Could not read " + file + "; no watch folders", e);
            entries.clear();
        }
    }

    /** Every entry, in the file's order. */
    public synchronized List<WatchFolder> entries() {
        return List.copyOf(entries);
    }

    /** Replaces the list and writes it at once. */
    public synchronized void set(List<WatchFolder> list) throws IOException {
        entries.clear();
        entries.addAll(list);
        List<WatchFolder> copy = List.copyOf(entries);
        StoreWrites.later(dir.resolve(FILE), () -> ConfigSchema.wrapList(SCHEMA_VERSION, format(copy)));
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

    // ---- the format, pure -----------------------------------------------------------------------

    /** One watch folder as the file holds it. */
    record Entry(
            @Nullable String folder,
            @Nullable String afterAdd,
            @Nullable String saveTo,
            @Nullable String savePath,
            @Nullable String category,
            @Nullable Boolean startPaused) {

        static Entry of(WatchFolder w) {
            return new Entry(
                    w.folder(),
                    w.afterAdd().name().toLowerCase(Locale.ROOT),
                    w.saveTo().name().toLowerCase(Locale.ROOT),
                    w.savePath(),
                    w.category(),
                    w.startPaused());
        }
    }

    /**
     * {@code [{"folder":"…","afterAdd":"rename","saveTo":"default","savePath":"","category":"",
     * "startPaused":false}, …]}.
     */
    public static String format(Collection<WatchFolder> entries) {
        return ConfigJson.list(entries.stream().map(Entry::of).toList());
    }

    /**
     * The inverse; an entry without a folder is skipped, an unknown choice falls back to the
     * default, anything else unreadable throws.
     */
    public static List<WatchFolder> parse(String text) throws IOException {
        List<WatchFolder> out = new ArrayList<>();
        for (Entry e : ConfigJson.items(text == null ? "" : text, Entry.class, "watch folders")) {
            String folder = e.folder() == null ? "" : e.folder();
            if (folder.isBlank()) continue;
            out.add(new WatchFolder(
                    folder,
                    e.afterAdd() == null
                            ? WatchFolder.AfterAdd.RENAME
                            : choice(WatchFolder.AfterAdd.class, e.afterAdd(), WatchFolder.AfterAdd.RENAME),
                    e.saveTo() == null
                            ? WatchFolder.SaveTo.DEFAULT
                            : choice(WatchFolder.SaveTo.class, e.saveTo(), WatchFolder.SaveTo.DEFAULT),
                    e.savePath() == null ? "" : e.savePath(),
                    e.category() == null ? "" : e.category(),
                    Boolean.TRUE.equals(e.startPaused())));
        }
        return out;
    }

    private static <E extends Enum<E>> E choice(Class<E> type, String text, E fallback) {
        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
