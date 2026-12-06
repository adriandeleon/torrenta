package com.torrenta.store;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The whole configuration as one {@code .zip} (SET-12, Pauta 6.2.0): Export writes the config folder's
 * files under a name that carries the time; Import reads one back. An import is staged in
 * {@value #PENDING} and put in place at the next start, before anything reads the folder
 * ({@link #applyPending}): the running window, the engine and the stores would otherwise write their
 * own state over it on the way out.
 *
 * <p>What travels is the settings and the lists (watch folders, feeds, search providers, categories,
 * tags, statistics) and the torrents' resume data. What does not: this run's lock and port, the
 * unpacked native library, the session logs, the sync clone and its backups, backups of broken files, and the
 * publishing keys, which are secrets and stay on this machine as they stay out of sync.
 */
public final class ConfigArchive {

    /** The folder an import waits in until the next start. */
    public static final String PENDING = "import-pending";

    /** Bigger than any config folder should be: a zip that claims more is refused, not unpacked. */
    static final long MAX_BYTES = 2L << 30;

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT);

    private ConfigArchive() {}

    /** The name Export offers: {@code torrenta-config-2026-12-01-1530.zip}. */
    public static String fileName(LocalDateTime at) {
        return "torrenta-config-" + at.format(STAMP) + ".zip";
    }

    /** Whether a file at {@code relative} (to the config folder, with {@code /}) travels. Pure. */
    public static boolean travels(String relative) {
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains("\\")) return false;
        for (String segment : relative.split("/")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
        }
        String top = relative.contains("/") ? relative.substring(0, relative.indexOf('/')) : "";
        if (List.of("native", "sync", "keys", "backups", PENDING, PENDING + ".partial")
                .contains(top)) return false;
        String name = relative.substring(relative.lastIndexOf('/') + 1);
        if (name.startsWith("instance.")) return false;
        return !name.endsWith(".log") && !name.endsWith(".bak") && !name.endsWith(".tmp") && !name.endsWith(".part");
    }

    /** Writes the folder's travelling files to {@code zip}, whole or not at all; the count of files. */
    public static int export(Path configDir, Path zip) throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(configDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String rel = relative(configDir, dir);
                return rel.isEmpty() || travels(rel + "/x") ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && travels(relative(configDir, file))) files.add(file);
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(null);
        Path dir = zip.toAbsolutePath().getParent();
        Path tmp = Files.createTempFile(dir, zip.getFileName().toString(), ".part");
        try {
            try (OutputStream out = Files.newOutputStream(tmp);
                    ZipOutputStream z = new ZipOutputStream(out)) {
                for (Path file : files) {
                    z.putNextEntry(new ZipEntry(relative(configDir, file)));
                    Files.copy(file, z);
                    z.closeEntry();
                }
            }
            Files.move(tmp, zip, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return files.size();
    }

    /**
     * Unpacks {@code zip} into the folder's {@value #PENDING}, replacing an import staged before; the
     * count of files. Refuses a zip with no settings in it (not a Torrenta export), an entry that would
     * land outside the folder or that does not travel, and one bigger than any config folder is.
     */
    public static int stage(Path zip, Path configDir) throws IOException {
        Path pending = configDir.resolve(PENDING);
        Path staging = configDir.resolve(PENDING + ".partial");
        deleteTree(staging);
        Files.createDirectories(staging);
        int count = 0;
        boolean settings = false;
        long total = 0;
        try (InputStream in = Files.newInputStream(zip);
                ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                if (e.isDirectory()) continue;
                String name = e.getName();
                if (!travels(name)) throw new IOException("not a Torrenta configuration: " + name);
                Path target = staging.resolve(name).normalize();
                if (!target.startsWith(staging)) throw new IOException("outside the folder: " + name);
                Files.createDirectories(target.getParent());
                byte[] buffer = new byte[64 * 1024];
                try (OutputStream out = Files.newOutputStream(target)) {
                    for (int n; (n = z.read(buffer)) > 0; ) {
                        total += n;
                        if (total > MAX_BYTES) throw new IOException("bigger than a configuration is");
                        out.write(buffer, 0, n);
                    }
                }
                // An export from a build before 0.5.2 carries the settings as .properties.
                if (name.equals(Settings.FILE_NAME) || name.equals(Settings.LEGACY_FILE_NAME)) settings = true;
                count++;
            }
            if (!settings) throw new IOException("no " + Settings.FILE_NAME + " in it: not a Torrenta configuration");
            deleteTree(pending);
            Files.move(staging, pending);
            return count;
        } finally {
            deleteTree(staging);
        }
    }

    /** Whether an import waits for the next start. */
    public static boolean pending(Path configDir) {
        return Files.isDirectory(configDir.resolve(PENDING));
    }

    /**
     * At start, before anything reads the folder: an import staged by the last run is put in place,
     * each file over the one there, and the staging folder goes. The count of files; 0 for none.
     */
    public static int applyPending(Path configDir) throws IOException {
        Path pending = configDir.resolve(PENDING);
        if (!Files.isDirectory(pending)) return 0;
        List<Path> files = new ArrayList<>();
        try (var walk = Files.walk(pending)) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        // An older export's .properties settings replace these: the JSON goes, so the next load
        // reads them and writes them as JSON again.
        if (Files.isRegularFile(pending.resolve(Settings.LEGACY_FILE_NAME))) {
            Files.deleteIfExists(configDir.resolve(Settings.FILE_NAME));
            Files.deleteIfExists(configDir.resolve(Settings.SESSION_FILE_NAME));
        }
        for (Path file : files) {
            String rel = relative(pending, file);
            if (!travels(rel)) continue;
            Path target = configDir.resolve(rel);
            Files.createDirectories(target.getParent());
            Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
        }
        deleteTree(pending);
        return files.size();
    }

    private static String relative(Path base, Path file) {
        return base.relativize(file).toString().replace('\\', '/');
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            List<Path> all = walk.sorted(java.util.Comparator.reverseOrder()).toList();
            for (Path p : all) Files.deleteIfExists(p);
        }
    }
}
