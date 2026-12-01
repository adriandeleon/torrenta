package com.torrenta.secrets;

import java.nio.file.Path;
import java.util.Locale;

/** Picks the keychain of the machine Torrenta runs on. */
public final class SecretStores {

    /** The service name Torrenta's secrets are filed under. */
    public static final String SERVICE = "Torrenta";

    /** {@code -Dtorrenta.secretStore=none} uses no keychain: the secrets are kept for the session only (the tests). */
    public static final String PROPERTY = "torrenta.secretStore";

    private SecretStores() {}

    /**
     * This machine's keychain under {@link #SERVICE}: the macOS Keychain, the Windows Credential
     * Manager, or the Secret Service elsewhere. {@link SecretStore#NONE} when the property says so
     * or nothing loads. Loading a store only loads its library; whether it answers is {@link
     * SecretStore#available}.
     */
    public static SecretStore forThisMachine() {
        return forThisMachine(SERVICE);
    }

    /**
     * The service a config folder's secrets are filed under: {@link #SERVICE} for the usual folder,
     * else the name with the folder in it, so a second profile ({@code --config-dir}, a capture's
     * scratch folder) never reads or overwrites the first one's passwords. Pure.
     */
    public static String service(Path configDir, Path usualDir) {
        Path dir = configDir.toAbsolutePath().normalize();
        if (dir.equals(usualDir.toAbsolutePath().normalize())) return SERVICE;
        return SERVICE + " (" + dir + ")";
    }

    /** The same under another service name: the keychain test files its items apart from the app's. */
    public static SecretStore forThisMachine(String service) {
        if ("none".equalsIgnoreCase(System.getProperty(PROPERTY, ""))) return SecretStore.NONE;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.startsWith("mac")) return new MacKeychainStore(service);
            if (os.startsWith("windows")) return new WindowsCredentialStore(service);
            return new LibSecretStore(service);
        } catch (LinkageError | RuntimeException e) {
            return SecretStore.NONE; // native access refused, or the linker has no such platform
        }
    }
}
