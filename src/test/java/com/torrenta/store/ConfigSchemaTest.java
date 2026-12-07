package com.torrenta.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.UnaryOperator;

import com.torrenta.engine.TorrentLabels;
import com.torrenta.engine.TorrentStorage;
import com.torrenta.rss.RssStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every config file carries a schema version, an older one is migrated, and a newer one is kept
 * aside as {@code <name>.v<N>.bak} while the defaults load (SET-09, SET-10, Pauta 6.2.0).
 */
class ConfigSchemaTest {

    private static final String NEWER = "{\"schema\": 2, \"items\": [{\"name\":\"From the future\"}]}";

    @Test
    void aBareListIsVersionZeroAndAWrappedOneRoundTrips() throws IOException {
        assertEquals(new ConfigSchema.Listed(0, "[1,2]"), ConfigSchema.unwrapList("[1,2]"));
        String wrapped = ConfigSchema.wrapList(1, "[\n {\"a\": [1, 2]}\n]\n");
        ConfigSchema.Listed listed = ConfigSchema.unwrapList(wrapped);
        assertEquals(1, listed.version());
        assertEquals(
                ConfigJson.MAPPER.readTree("[{\"a\": [1, 2]}]"),
                ConfigJson.MAPPER.readTree(listed.items()),
                "the same entries come back");
        assertEquals(0, ConfigSchema.unwrapList("{\"schema\": 0}").version());
        assertEquals("[]", ConfigSchema.unwrapList("{\"schema\": 3}").items());
        assertThrows(IOException.class, () -> ConfigSchema.unwrapList("{\"items\": []}"), "a version is required");
        assertThrows(IOException.class, () -> ConfigSchema.unwrapList("7"));
    }

    @Test
    void anObjectsVersionIsItsFieldAndNoneIsZero() throws IOException {
        assertEquals(0, ConfigSchema.objectVersion("{\"a\": 1}"));
        assertEquals(4, ConfigSchema.objectVersion("{\"a\": {\"schema\": 9}, \"schema\": 4}"));
    }

    @Test
    void migrationIsOneStepPerVersionAndANewerFileThrows() throws IOException {
        List<UnaryOperator<String>> steps = List.of(s -> s + "→1", s -> s + "→2");
        assertEquals("v0→1→2", ConfigSchema.migrate(0, steps, "v0"));
        assertEquals("v1→2", ConfigSchema.migrate(1, steps, "v1"));
        assertEquals("v2", ConfigSchema.migrate(2, steps, "v2"));
        ConfigSchema.NewerThanThisBuild newer =
                assertThrows(ConfigSchema.NewerThanThisBuild.class, () -> ConfigSchema.migrate(3, steps, "v3"));
        assertEquals(3, newer.version());
    }

    /** A list store loads what a build before versions wrote, and writes it back versioned. */
    @Test
    void anUnversionedListLoadsAndIsWrittenBackVersioned(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(LabelStore.TAGS_FILE), "[\"hd\", \"4k\"]\n");
        LabelStore labels = new LabelStore(dir);
        labels.load();
        assertEquals(List.of("4k", "hd"), labels.tags());
        labels.addTags(List.of("new"));
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(
                LabelStore.SCHEMA_VERSION,
                ConfigSchema.unwrapList(Files.readString(dir.resolve(LabelStore.TAGS_FILE)))
                        .version());
    }

    /** Each list store keeps a newer file as .v2.bak and starts from its defaults. */
    @Test
    void aNewerListIsKeptAsideAndTheDefaultsLoad(@TempDir Path dir) throws IOException {
        Path tags = Files.writeString(dir.resolve(LabelStore.TAGS_FILE), NEWER);
        Path categories = Files.writeString(dir.resolve(LabelStore.CATEGORIES_FILE), NEWER);
        LabelStore labels = new LabelStore(dir);
        labels.load();
        assertTrue(labels.tags().isEmpty() && labels.categories().isEmpty());
        assertEquals(NEWER, Files.readString(ConfigSchema.backupOf(tags, 2)));
        assertEquals(NEWER, Files.readString(ConfigSchema.backupOf(categories, 2)));

        Path watch = Files.writeString(dir.resolve(WatchFolderStore.FILE), NEWER);
        WatchFolderStore folders = new WatchFolderStore(dir);
        folders.load();
        assertTrue(folders.entries().isEmpty());
        assertTrue(Files.exists(ConfigSchema.backupOf(watch, 2)));

        Path rss = Files.createDirectories(dir.resolve(RssStore.DIR));
        Path feeds = Files.writeString(rss.resolve(RssStore.FEEDS_FILE), NEWER);
        Path rules = Files.writeString(rss.resolve(RssStore.RULES_FILE), NEWER);
        RssStore store = new RssStore(dir);
        store.load();
        assertTrue(store.feeds().isEmpty() && store.rules().isEmpty());
        assertTrue(Files.exists(ConfigSchema.backupOf(feeds, 2)) && Files.exists(ConfigSchema.backupOf(rules, 2)));
        assertFalse(Files.exists(ConfigBackup.backupOf(feeds)), "newer, not corrupt");
    }

    @Test
    void theSettingsCarryTheirSchemaAndANewerFileIsKeptAside(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        settings.setTheme("nord-dark");
        settings.save();
        assertTrue(Files.readString(file).contains("\"schema\" : 2"), Files.readString(file));
        Settings read = new Settings(file);
        read.load();
        assertEquals("nord-dark", read.theme());
        assertEquals(null, read.get(ConfigSchema.FIELD, null), "the schema is the file's, not a setting");

        String newer = "{\"schema\": 3, \"settings\": {\"ui.theme\": \"nord-light\"}}\n";
        Files.writeString(file, newer);
        Settings later = new Settings(file);
        later.load();
        assertFalse("nord-light".equals(later.theme()), "a newer file's settings are not taken");
        assertEquals(newer, Files.readString(ConfigSchema.backupOf(file, 3)));

        // An older build's file newer than this build is kept aside as well.
        Files.delete(file);
        Path legacy = dir.resolve(Settings.LEGACY_FILE_NAME);
        Files.writeString(legacy, "schema=3\nui.theme=nord-light\n");
        Settings fromLegacy = new Settings(file);
        fromLegacy.load();
        assertFalse("nord-light".equals(fromLegacy.theme()));
        assertTrue(Files.exists(ConfigSchema.backupOf(legacy, 3)));
    }

    @Test
    void theStatisticsCarryTheirSchemaAndANewerFileIsKeptAside(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(StatsStore.FILE_NAME);
        StatsStore stats = new StatsStore(file);
        stats.save(new StatsStore.Totals(10, 20, 30));
        assertTrue(Files.readString(file).contains("\"schema\" : 2"));
        assertEquals(new StatsStore.Totals(10, 20, 30), stats.load());
        Files.writeString(file, "{\"schema\": 3, \"downloadBytes\": 99}");
        assertEquals(StatsStore.Totals.ZERO, stats.load());
        assertTrue(Files.exists(ConfigSchema.backupOf(file, 3)));
    }

    @Test
    void theSidecarsCarryTheirSchemaAndRefuseANewerOne() throws IOException {
        assertEquals(1, ConfigSchema.objectVersion(new String(TorrentLabels.NONE.encode(), StandardCharsets.UTF_8)));
        assertThrows(
                ConfigSchema.NewerThanThisBuild.class,
                () -> TorrentLabels.decode("{\"schema\":2,\"category\":\"x\"}".getBytes(StandardCharsets.UTF_8)));
        assertThrows(
                ConfigSchema.NewerThanThisBuild.class,
                () -> TorrentStorage.decode("{\"schema\":2,\"destination\":\"/d\"}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(
                "x",
                TorrentLabels.decode("{\"category\":\"x\"}".getBytes(StandardCharsets.UTF_8))
                        .category());
    }

    @Test
    void aKeyFromANewerBuildIsKeptAside(@TempDir Path dir) throws IOException {
        KeyStore keys = new KeyStore(dir);
        Path file = keys.file("later");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"schema\": 3, \"publicKey\": \"00\"}\n");
        assertTrue(keys.load("later").isEmpty());
        assertTrue(Files.exists(ConfigSchema.backupOf(file, 3)));
        assertEquals(3, KeyStore.formatOf("{\"schema\": 3}"));
        assertEquals(2, KeyStore.formatOf("# x\nformat=2\n"), "an older file's format line");
    }
}
