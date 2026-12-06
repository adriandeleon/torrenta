package com.torrenta;

import java.nio.file.Files;
import java.nio.file.Path;

import com.torrenta.secrets.Secrets;
import com.torrenta.store.ProfileStore;
import com.torrenta.store.SearchProviderStore;
import com.torrenta.store.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SET-13 (Pauta 6.2.0): the start takes every secret an older build left in a file into the vault
 * and writes the files again without it. Surefire has no keychain ({@code torrenta.secretStore=none}),
 * so the vault holds them for the session, which is what a machine without one does.
 */
class StartupSecretsTest {

    @Test
    void theStartTakesEverySecretOutOfTheFiles(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(Settings.LEGACY_FILE_NAME), "proxy.password=proxy-pw\nui.theme=nord-dark\n");
        Files.writeString(
                dir.resolve(ProfileStore.FILE),
                "[{\"id\":\"k7x\",\"name\":\"Box\",\"kind\":\"remote\",\"url\":\"http://box:9091\","
                        + "\"username\":\"alice\",\"password\":\"box-pw\"}]");
        Files.writeString(
                dir.resolve(SearchProviderStore.FILE),
                "[{\"type\":\"torznab\",\"name\":\"P\",\"url\":\"http://nas:9696/1/api\","
                        + "\"apiKey\":\"api-key\",\"enabled\":true,\"categories\":-1}]");

        Secrets vault = Startup.secrets(dir);
        try {
            assertTrue(vault.sessionOnly(), "no keychain under surefire");
            assertEquals("proxy-pw", vault.get(Secrets.PROXY));
            assertEquals("box-pw", vault.get(Secrets.profile("k7x")));
            assertEquals("api-key", vault.get(Secrets.torznab("http://nas:9696/1/api")));
            for (String name : new String[] {Settings.FILE_NAME, ProfileStore.FILE, SearchProviderStore.FILE}) {
                String text = Files.readString(dir.resolve(name));
                for (String secret : new String[] {"proxy-pw", "box-pw", "api-key"})
                    assertFalse(text.contains(secret), name + " still holds a secret: " + text);
            }
            assertTrue(
                    Files.readString(dir.resolve(Settings.FILE_NAME)).contains("\"ui.theme\" : \"nord-dark\""),
                    "the rest kept");

            Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
            settings.load();
            assertEquals("proxy-pw", settings.engineSettings().proxyPassword(), "what the session reads");
            ProfileStore profiles = new ProfileStore(dir);
            profiles.load();
            assertEquals("box-pw", profiles.entries().get(0).password());
        } finally {
            Secrets.forget(dir);
        }
    }
}
