package com.torrenta.store;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Export and import of the whole configuration (SET-12, Pauta 6.2.0). */
class ConfigArchiveTest {

    @Test
    void theNameCarriesTheTimeOfTheExport() {
        assertEquals(
                "torrenta-config-2026-12-01-1530.zip", ConfigArchive.fileName(LocalDateTime.of(2026, 12, 1, 15, 30)));
    }

    @Test
    void theSettingsListsAndResumeDataTravelThisRunsStateAndSecretsDoNot() {
        for (String yes : List.of(
                "settings.json",
                "session.json",
                "stats.json",
                "settings.properties",
                "watch-folders.json",
                "rss/feeds.json",
                "torrents/abc.fastresume",
                "tags.json")) assertTrue(ConfigArchive.travels(yes), yes);
        for (String no : List.of(
                "instance.lock",
                "instance.port",
                "instance.token",
                "native/2.1/libtorrent4j.so",
                "sync/repo/settings.properties",
                "backups/sync-2026-12-03-081530-123/settings.properties",
                "keys/mine.key",
                "torrenta-session.log",
                "settings.properties.corrupt.bak",
                "settings.properties.pre-json.bak",
                "import-pending/settings.properties",
                "../outside",
                "/etc/passwd",
                "a//b",
                "")) assertFalse(ConfigArchive.travels(no), no);
    }

    @Test
    void anExportComesBackAtTheNextStartOverWhatIsThere(@TempDir Path dir) throws IOException {
        Path config = Files.createDirectories(dir.resolve("config"));
        Files.writeString(config.resolve("settings.properties"), "ui.theme=dark\n");
        Files.createDirectories(config.resolve("torrents"));
        Files.writeString(config.resolve("torrents/abc.fastresume"), "resume");
        Files.writeString(config.resolve("instance.lock"), "");
        Files.writeString(config.resolve("torrenta-session.log"), "log");
        Files.createDirectories(config.resolve("keys"));
        Files.writeString(config.resolve("keys/mine.key"), "secret");
        Path zip = dir.resolve(ConfigArchive.fileName(LocalDateTime.of(2026, 12, 1, 15, 30)));

        assertEquals(2, ConfigArchive.export(config, zip));
        assertEquals(List.of("settings.properties", "torrents/abc.fastresume"), entries(zip));

        Path other = Files.createDirectories(dir.resolve("other"));
        Files.writeString(other.resolve("settings.properties"), "ui.theme=light\n");
        Files.writeString(other.resolve("tags.json"), "[]");
        assertEquals(2, ConfigArchive.stage(zip, other));
        assertTrue(ConfigArchive.pending(other));
        // Staged, not yet in place: the running app's own state is still what it reads.
        assertEquals("ui.theme=light\n", Files.readString(other.resolve("settings.properties")));

        assertEquals(2, ConfigArchive.applyPending(other));
        assertFalse(ConfigArchive.pending(other));
        assertEquals("ui.theme=dark\n", Files.readString(other.resolve("settings.properties")));
        assertEquals("resume", Files.readString(other.resolve("torrents/abc.fastresume")));
        assertEquals("[]", Files.readString(other.resolve("tags.json")), "a file the zip lacks is left");
        assertEquals(0, ConfigArchive.applyPending(other), "once");
    }

    /** An export from a build before 0.5.2 carries settings.properties: it replaces the JSON there. */
    @Test
    void anOlderExportsSettingsReplaceTheJsonAtTheNextStart(@TempDir Path dir) throws IOException {
        Path zip = zip(dir.resolve("old.zip"), Settings.LEGACY_FILE_NAME);
        Path config = Files.createDirectories(dir.resolve("config"));
        Settings here = new Settings(config.resolve(Settings.FILE_NAME));
        here.setTheme("nord-light");
        here.save();
        assertEquals(1, ConfigArchive.stage(zip, config));
        Files.writeString(
                config.resolve(ConfigArchive.PENDING).resolve(Settings.LEGACY_FILE_NAME), "ui.theme=nord-dark\n");

        ConfigArchive.applyPending(config);
        Settings after = new Settings(config.resolve(Settings.FILE_NAME));
        after.load();
        assertEquals("nord-dark", after.theme(), "the imported settings, not the JSON that was there");
        assertTrue(Files.isRegularFile(config.resolve(Settings.FILE_NAME)), "and written as JSON again");
    }

    @Test
    void aZipThatIsNotAConfigurationIsRefusedAndNothingIsStaged(@TempDir Path dir) throws IOException {
        Path config = Files.createDirectories(dir.resolve("config"));
        Path slip = zip(dir.resolve("slip.zip"), "settings.properties", "../escaped");
        assertThrows(IOException.class, () -> ConfigArchive.stage(slip, config));
        Path noSettings = zip(dir.resolve("other.zip"), "notes.txt");
        assertThrows(IOException.class, () -> ConfigArchive.stage(noSettings, config));
        Path lock = zip(dir.resolve("lock.zip"), "settings.properties", "instance.token");
        assertThrows(IOException.class, () -> ConfigArchive.stage(lock, config));
        assertFalse(ConfigArchive.pending(config));
        assertFalse(Files.exists(dir.resolve("escaped")));
        try (var left = Files.list(config)) {
            assertEquals(0, left.count(), "no staging folder left behind");
        }
    }

    private static Path zip(Path zip, String... names) throws IOException {
        try (OutputStream out = Files.newOutputStream(zip);
                ZipOutputStream z = new ZipOutputStream(out)) {
            for (String name : names) {
                z.putNextEntry(new ZipEntry(name));
                z.write("x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return zip;
    }

    private static List<String> entries(Path zip) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream z = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) names.add(e.getName());
        }
        return names;
    }
}
