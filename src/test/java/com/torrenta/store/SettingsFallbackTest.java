package com.torrenta.store;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import com.torrenta.engine.EngineSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A value typed by hand that does not read falls back to its default, and nothing else breaks. */
class SettingsFallbackTest {

    private static Settings load(Path dir, String... keyValues) throws IOException {
        Properties p = new Properties();
        for (int i = 0; i < keyValues.length; i += 2) p.setProperty(keyValues[i], keyValues[i + 1]);
        try (OutputStream out = Files.newOutputStream(dir.resolve(Settings.LEGACY_FILE_NAME))) {
            p.store(out, null);
        }
        Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
        settings.load();
        return settings;
    }

    @Test
    void numbersThatDoNotReadAreTheDefaults(@TempDir Path dir) throws IOException {
        Settings s = load(
                dir,
                Settings.FOLLOW_HOURS,
                "often",
                Settings.IPFILTER_LAST_REFRESH,
                "yesterday",
                Settings.LAST_UPDATE_CHECK,
                "never");
        assertEquals(6, s.followHours());
        assertEquals(0, s.ipFilterLastRefresh());
        assertEquals(0, s.lastUpdateCheck());
    }

    @Test
    void namesThatAreNoChoiceAreTheDefaults(@TempDir Path dir) throws IOException {
        Settings s = load(dir, Settings.PROXY_TYPE, "carrier-pigeon", Settings.PROTO_ENCRYPTION, "rot13");
        EngineSettings engine = s.engineSettings();
        assertEquals(EngineSettings.ProxyType.NONE, engine.proxy());
        assertEquals(
                EngineSettings.Protocol.defaults().encryption(),
                engine.protocol().encryption());
    }

    @Test
    void pathsThatAreNoPathAreLeftOut(@TempDir Path dir) throws IOException {
        Settings s = load(
                dir,
                Settings.WEBAPI_ROOTS,
                "/srv/one\nbad\u0000line\n\n/srv/two",
                Settings.WEBAPI_ROOT_FOLDER,
                "bad\u0000folder",
                Settings.DOWNLOAD_DIR,
                "bad\u0000dir");
        assertEquals(List.of(Path.of("/srv/one"), Path.of("/srv/two")), s.webApiRoots());
        assertTrue(s.webApiRootFolder().isEmpty());
        assertEquals(s.defaultDownloadDir(), s.downloadDir());
    }

    @Test
    void theGraphsWindowIsAStep(@TempDir Path dir) throws IOException {
        Settings s = load(dir);
        assertEquals(600, s.statsWindowSeconds());
        for (int[] c : new int[][] {{30, 60}, {61, 600}, {601, 3600}, {3601, 86400}}) {
            s.setStatsWindowSeconds(c[0]);
            assertEquals(c[1], s.statsWindowSeconds(), "from " + c[0]);
        }
    }

    @Test
    void createsTrackersAndAnUpdateSetAside(@TempDir Path dir) throws IOException {
        Settings s = load(dir);
        s.setCreateDefaultTrackers("udp://tracker.example:80/announce");
        assertEquals("udp://tracker.example:80/announce", s.createDefaultTrackers());
        s.setCreateDefaultTrackers(null);
        assertEquals(String.join("\n", s.engineSettings().protocol().defaultTrackers()), s.createDefaultTrackers());
        s.setDismissedUpdate("9.9.9");
        assertEquals("9.9.9", s.dismissedUpdate());
        s.setDismissedUpdate(null);
        assertEquals("", s.dismissedUpdate());
    }

    @Test
    void aSessionFileThatWillNotReadLeavesThePreferences(@TempDir Path dir) throws IOException {
        Files.writeString(
                dir.resolve(Settings.LEGACY_SESSION_FILE_NAME), "ui.window.x=\\u00zz\n", StandardCharsets.ISO_8859_1);
        Settings s = load(dir, Settings.FOLLOW_HOURS, "12");
        assertEquals(12, s.followHours());
        assertTrue(Files.list(dir).anyMatch(p -> p.getFileName().toString().endsWith(".corrupt.bak")));
    }
}
