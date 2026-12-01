package com.torrenta.secrets;

import java.util.Optional;

/**
 * The operating system's keychain, for the secrets a person gives Torrenta (SET-13, Pauta 6.2.0):
 * each filed under a service name and an account name. Every call may block (D-Bus, an unlock
 * prompt), so none is made on the FX thread: {@link Secrets} makes them at start, on the main
 * thread, and afterwards on a thread of its own. Editora's design, through FFM rather than JNA.
 */
public interface SecretStore {

    /** A short name for messages: "Secret Service", "macOS Keychain", "Windows Credential Manager". */
    String name();

    /** Whether the store can be used now: its library loaded and, where that can be asked, its service answers. */
    boolean available();

    /** The secret filed under {@code account}, or empty when there is none. */
    Optional<String> read(String account) throws SecretStoreException;

    /** Files {@code secret} under {@code account}, replacing what was there. */
    void write(String account, String secret) throws SecretStoreException;

    /** Removes what is filed under {@code account}; nothing there is not an error. */
    void delete(String account) throws SecretStoreException;

    /** A store that never answers: a machine without a keychain, or {@code -Dtorrenta.secretStore=none}. */
    SecretStore NONE = new SecretStore() {
        @Override
        public String name() {
            return "none";
        }

        @Override
        public boolean available() {
            return false;
        }

        @Override
        public Optional<String> read(String account) {
            return Optional.empty();
        }

        @Override
        public void write(String account, String secret) throws SecretStoreException {
            throw new SecretStoreException("no keychain");
        }

        @Override
        public void delete(String account) {}
    };
}
