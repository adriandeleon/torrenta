package com.torrenta.secrets;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * This machine's real keychain, through FFM: a round trip under a service name of its own, cleaned
 * up after. On CI only (or {@code -Dtorrenta.keychainTest=true}): a developer's run of the build
 * should not file items in their keychain, nor wait on an unlock prompt. Linux CI has no Secret
 * Service, so there the store is unavailable and the test says so by skipping.
 */
@EnabledIf("asked")
class KeychainTest {

    static boolean asked() {
        return System.getenv("CI") != null || Boolean.getBoolean("torrenta.keychainTest");
    }

    private static SecretStore store() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("mac")) return new MacKeychainStore("Torrenta-test");
        if (os.startsWith("windows")) return new WindowsCredentialStore("Torrenta-test");
        return new LibSecretStore("Torrenta-test");
    }

    @Test
    void aSecretGoesInComesBackAndGoes() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            SecretStore store = store();
            assumeTrue(store.available(), store.name() + " does not answer here");
            String account = "keychain-test-" + ProcessHandle.current().pid();
            String secret = "s3cret ünïcödé " + System.nanoTime();
            try {
                assertEquals(Optional.empty(), store.read(account), "nothing there yet");
                store.write(account, secret);
                assertEquals(Optional.of(secret), store.read(account));
                store.write(account, secret + "2");
                assertEquals(Optional.of(secret + "2"), store.read(account), "replaced, not added");
            } finally {
                store.delete(account);
            }
            assertEquals(Optional.empty(), store.read(account), "gone");
            store.delete(account); // nothing there is not an error
            assertTrue(store.available());
        });
    }
}
