package com.torrenta.secrets;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What each keychain does where its library is not there (every platform but its own) or its
 * service does not answer: never available, and every call a {@link SecretStoreException}, never
 * a crash. The round trip itself is {@link KeychainTest}'s, on CI.
 */
class SecretStoreGuardsTest {

    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

    private static List<SecretStore> foreign() {
        if (OS.startsWith("mac")) return List.of(new WindowsCredentialStore("Torrenta-test"));
        if (OS.startsWith("windows"))
            return List.of(new MacKeychainStore("Torrenta-test"), new LibSecretStore("Torrenta-test"));
        return List.of(new MacKeychainStore("Torrenta-test"), new WindowsCredentialStore("Torrenta-test"));
    }

    @Test
    void aKeychainOfAnotherPlatformIsNeverAvailableAndEveryCallSaysSo() {
        for (SecretStore store : foreign()) {
            assertFalse(store.available(), store.name());
            assertThrows(SecretStoreException.class, () -> store.read("a"), store.name());
            assertThrows(SecretStoreException.class, () -> store.write("a", "s"), store.name());
            assertThrows(SecretStoreException.class, () -> store.delete("a"), store.name());
            assertFalse(store.name().isBlank());
        }
    }

    @Test
    void theNamesAreThePlatforms() {
        assertEquals("macOS Keychain", new MacKeychainStore("x").name());
        assertEquals("Windows Credential Manager", new WindowsCredentialStore("x").name());
        assertEquals("Secret Service", new LibSecretStore("x").name());
    }

    @Test
    void noneRefusesToWriteAndHoldsNothing() throws SecretStoreException {
        assertFalse(SecretStore.NONE.available());
        assertTrue(SecretStore.NONE.read("a").isEmpty());
        SecretStore.NONE.delete("a");
        SecretStoreException e = assertThrows(SecretStoreException.class, () -> SecretStore.NONE.write("a", "s"));
        assertEquals("no keychain", e.getMessage());
        assertEquals("keychain error", new SecretStoreException(null).getMessage());
        assertEquals("none", SecretStore.NONE.name());
    }

    /**
     * Linux: libsecret answers either way; where the Secret Service is not on the bus (CI) the
     * lookup's error comes back as an exception, and available() says false, asked once.
     */
    @Test
    void theSecretServiceAnswersOrSaysWhyNot() {
        if (!OS.startsWith("linux")) return;
        LibSecretStore store = new LibSecretStore("Torrenta-test");
        boolean first = store.available();
        assertEquals(first, store.available(), "kept");
        if (!first) assertThrows(SecretStoreException.class, () -> store.read("a"));
    }
}
