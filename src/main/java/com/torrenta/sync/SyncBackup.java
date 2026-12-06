package com.torrenta.sync;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * A copy of the files a sync round may write, taken before it writes any (SET-20, Pauta 6.2.0): the
 * settings, the categories and tags, the Torznab servers and the definition files, into
 * {@code backups/sync-<time>/} in the config folder. The last {@value #KEEP} are kept. A round whose
 * backup fails applies nothing.
 */
public final class SyncBackup {

    /** The folder the backups go in, under the config folder. */
    public static final String FOLDER = "backups";

    /** How many backups are kept, the newest. */
    static final int KEEP = 10;

    /** The files a round may write, as named in the config folder. */
    static final List<String> FILES =
            List.of(com.torrenta.store.Settings.FILE_NAME, "categories.json", "tags.json", "search-providers.json");

    /** The definition files' folder. */
    static final String DEFINITIONS = "search-providers";

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss-SSS", Locale.ROOT);

    private SyncBackup() {}

    /** Copies what is there of the round's files; returns the backup's folder. */
    public static Path take(Path configDir, LocalDateTime at) throws IOException {
        Path root = configDir.resolve(FOLDER);
        Path into = root.resolve(name(at));
        for (int n = 2; Files.exists(into); n++) into = root.resolve(name(at) + "-" + n);
        Files.createDirectories(into);
        for (String file : FILES) {
            Path from = configDir.resolve(file);
            if (Files.isRegularFile(from)) Files.copy(from, into.resolve(file), StandardCopyOption.COPY_ATTRIBUTES);
        }
        Path definitions = configDir.resolve(DEFINITIONS);
        if (Files.isDirectory(definitions)) {
            Path to = Files.createDirectories(into.resolve(DEFINITIONS));
            try (Stream<Path> files = Files.list(definitions)) {
                for (Path f : files.filter(Files::isRegularFile).toList())
                    Files.copy(f, to.resolve(f.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
        prune(root);
        return into;
    }

    /** {@code sync-2026-12-03-081530-123}. Pure. */
    static String name(LocalDateTime at) {
        return "sync-" + at.format(STAMP);
    }

    /** Removes all but the newest {@value #KEEP} sync backups; names sort by time. */
    static void prune(Path root) throws IOException {
        List<Path> backups;
        try (Stream<Path> all = Files.list(root)) {
            backups = new ArrayList<>(all.filter(p -> p.getFileName().toString().startsWith("sync-"))
                    .filter(Files::isDirectory)
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString())
                            .reversed())
                    .toList());
        }
        for (Path old : backups.subList(Math.min(KEEP, backups.size()), backups.size())) delete(old);
    }

    private static void delete(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }
}
