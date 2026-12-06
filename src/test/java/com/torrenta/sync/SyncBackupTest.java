package com.torrenta.sync;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SET-20 (Pauta 6.2.0): the files a sync round writes are copied first, and the newest ten kept. */
class SyncBackupTest {

    @Test
    void theRoundsFilesAreCopiedAndNothingElse(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(com.torrenta.store.Settings.FILE_NAME), "ui.theme=nord-dark\n");
        Files.writeString(dir.resolve("tags.json"), "[\"keep\"]");
        Files.writeString(dir.resolve("watch-folders.json"), "[]");
        Files.createDirectories(dir.resolve("search-providers"));
        Files.writeString(dir.resolve("search-providers/mine.json"), "{}");

        Path into = SyncBackup.take(dir, LocalDateTime.of(2026, 12, 3, 8, 15, 30, 123_000_000));

        assertEquals(dir.resolve("backups/sync-2026-12-03-081530-123"), into);
        assertEquals("ui.theme=nord-dark\n", Files.readString(into.resolve(com.torrenta.store.Settings.FILE_NAME)));
        assertEquals("[\"keep\"]", Files.readString(into.resolve("tags.json")));
        assertEquals("{}", Files.readString(into.resolve("search-providers/mine.json")));
        assertFalse(Files.exists(into.resolve("categories.json")), "only what is there");
        assertFalse(Files.exists(into.resolve("watch-folders.json")), "never synced, never backed up");
    }

    @Test
    void theNewestTenAreKept(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(com.torrenta.store.Settings.FILE_NAME), "a=1\n");
        LocalDateTime start = LocalDateTime.of(2026, 12, 3, 8, 0);
        for (int i = 0; i < 13; i++) SyncBackup.take(dir, start.plusMinutes(i));
        try (Stream<Path> kept = Files.list(dir.resolve("backups"))) {
            var names = kept.map(p -> p.getFileName().toString()).sorted().toList();
            assertEquals(SyncBackup.KEEP, names.size());
            assertEquals(SyncBackup.name(start.plusMinutes(3)), names.getFirst(), "the oldest three gone");
        }
    }

    @Test
    void twoInTheSameMillisecondDoNotCollide(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(com.torrenta.store.Settings.FILE_NAME), "a=1\n");
        LocalDateTime at = LocalDateTime.of(2026, 12, 3, 8, 0);
        Path first = SyncBackup.take(dir, at);
        Path second = SyncBackup.take(dir, at);
        assertTrue(Files.isDirectory(first) && Files.isDirectory(second));
        assertFalse(first.equals(second));
    }
}
