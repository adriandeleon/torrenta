package com.torrenta.secrets;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The vault's rules over a keychain made of a map (SET-13, Pauta 6.2.0). */
class SecretsTest {

    /** A keychain in memory that can be told to fail, and counts the calls made on each thread. */
    static final class MapStore implements SecretStore {
        final Map<String, String> items = new ConcurrentHashMap<>();
        volatile boolean failWrites;
        volatile boolean answers = true;
        final List<String> threads = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public String name() {
            return "map";
        }

        @Override
        public boolean available() {
            return answers;
        }

        @Override
        public Optional<String> read(String account) {
            return Optional.ofNullable(items.get(account));
        }

        @Override
        public void write(String account, String secret) throws SecretStoreException {
            threads.add(Thread.currentThread().getName());
            if (failWrites) throw new SecretStoreException("refused");
            items.put(account, secret);
        }

        @Override
        public void delete(String account) {
            threads.add(Thread.currentThread().getName());
            items.remove(account);
        }
    }

    @Test
    void openReadsTheAccountsItIsGiven(@TempDir Path dir) {
        MapStore store = new MapStore();
        store.items.put(Secrets.PROXY, "pw");
        store.items.put(Secrets.profile("a"), "pa");
        store.items.put(Secrets.profile("b"), "pb");
        Secrets vault = Secrets.open(dir, store, List.of(Secrets.PROXY, Secrets.profile("a")));
        assertFalse(vault.sessionOnly());
        assertEquals("pw", vault.get(Secrets.PROXY));
        assertEquals("pa", vault.get(Secrets.profile("a")));
        assertEquals("", vault.get(Secrets.profile("b")), "only the accounts asked for");
        assertEquals("", vault.problem());
        assertEquals("map", vault.storeName());
        assertTrue(Secrets.of(dir) == vault, "the folder's vault");
        Secrets.forget(dir);
    }

    @Test
    void aPutIsHeldAtOnceAndWrittenOnTheVaultsOwnThread(@TempDir Path dir) {
        MapStore store = new MapStore();
        Secrets vault = Secrets.open(dir, store, List.of());
        vault.put(Secrets.PROXY, "pw");
        assertEquals("pw", vault.get(Secrets.PROXY), "in memory at once");
        Secrets.flush();
        assertEquals("pw", store.items.get(Secrets.PROXY));
        assertEquals(List.of("secret-store"), store.threads, "never the caller's thread");
        vault.put(Secrets.PROXY, "");
        Secrets.flush();
        assertFalse(store.items.containsKey(Secrets.PROXY), "empty removes it");
        Secrets.forget(dir);
    }

    @Test
    void adoptingWritesAtOnceOnTheCallersThread(@TempDir Path dir) {
        MapStore store = new MapStore();
        Secrets vault = Secrets.open(dir, store, List.of());
        vault.adopting(() -> vault.put(Secrets.profile("a"), "pa"));
        assertEquals("pa", store.items.get(Secrets.profile("a")), "written before adopting returns");
        assertEquals(List.of(Thread.currentThread().getName()), store.threads);
        Secrets.forget(dir);
    }

    @Test
    void aKeychainThatRefusesAWriteLeavesTheSecretsForTheSession(@TempDir Path dir) {
        MapStore store = new MapStore();
        store.failWrites = true;
        Secrets vault = Secrets.open(dir, store, List.of());
        vault.put(Secrets.PROXY, "pw");
        Secrets.flush();
        assertTrue(vault.sessionOnly());
        assertEquals("refused", vault.problem());
        assertEquals("pw", vault.get(Secrets.PROXY), "still held");
        Secrets.forget(dir);
    }

    @Test
    void noKeychainKeepsEverythingInMemoryAndSaysSoOnStandardError(@TempDir Path dir) {
        MapStore store = new MapStore();
        store.answers = false;
        Secrets vault = Secrets.open(dir, store, List.of(Secrets.PROXY));
        assertTrue(vault.sessionOnly());
        assertEquals("map does not answer", vault.problem());
        PrintStream was = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try {
            vault.sayOnStandardError();
            assertEquals("", err.toString(StandardCharsets.UTF_8), "nothing held, nothing to say");
            vault.put(Secrets.PROXY, "pw");
            vault.put(Secrets.profile("a"), "pa");
        } finally {
            System.setErr(was);
        }
        String said = err.toString(StandardCharsets.UTF_8);
        assertTrue(said.contains("kept for this session only"), said);
        assertEquals(1, said.lines().count(), "said once: " + said);
        assertFalse(said.contains("pw"), said);
        Secrets.flush();
        assertTrue(store.items.isEmpty(), "nothing written anywhere");
        assertTrue(store.threads.isEmpty());
        Secrets.forget(dir);
    }

    @Test
    void openingKeepsWhatAnUnopenedVaultWasGiven(@TempDir Path dir) {
        Secrets early = Secrets.of(dir);
        assertTrue(early.sessionOnly(), "not opened: no keychain asked");
        early.put(Secrets.PROXY, "pw");
        Secrets vault = Secrets.open(dir, SecretStore.NONE, List.of());
        assertEquals("pw", vault.get(Secrets.PROXY));
        assertEquals("no keychain", vault.problem());
        Secrets.forget(dir);
    }

    @Test
    void theAccountsAreNamedByWhatTheyBelongTo() {
        assertEquals("profile.k7x", Secrets.profile("k7x"));
        assertEquals("torznab.http://nas:9696/1/api", Secrets.torznab("http://nas:9696/1/api"));
    }

    @Test
    void thePropertyTurnsTheKeychainOff() {
        assertEquals("none", System.getProperty(SecretStores.PROPERTY), "surefire's");
        assertTrue(SecretStores.forThisMachine() == SecretStore.NONE);
    }

    @Test
    void eachConfigFolderHasAServiceOfItsOwn() {
        Path home = Path.of("/home/u/.torrenta");
        assertEquals("Torrenta", SecretStores.service(Path.of("/home/u/.torrenta/"), home));
        Path other = Path.of("/tmp/x/../cfg");
        assertEquals("Torrenta (" + other.toAbsolutePath().normalize() + ")", SecretStores.service(other, home));
    }
}
