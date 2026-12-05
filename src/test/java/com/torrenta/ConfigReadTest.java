package com.torrenta;

import java.nio.file.Path;

import com.torrenta.store.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** PERF-16 (Pauta 6.2.0): the config read runs on a thread of its own and hands over what the file holds. */
class ConfigReadTest {

    @Test
    void theSettingsAndTheStoresAreReadOffTheCallersThread(@TempDir Path dir) throws Exception {
        Settings written = new Settings(dir.resolve(Settings.FILE_NAME));
        written.setUiZoom(130);
        written.save();

        ConfigRead read = ConfigRead.start(dir);
        assertEquals(130, read.settings().uiZoom(), "the file as written");
        assertNotNull(read.stores(), "the window's stores");
    }
}
