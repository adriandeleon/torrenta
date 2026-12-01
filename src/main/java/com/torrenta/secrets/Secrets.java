package com.torrenta.secrets;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.jspecify.annotations.Nullable;

/**
 * The secrets a person gives Torrenta (the proxy's password, a remote engine's password, a Torznab
 * server's API key), kept in the keychain and never in a file (SET-13, Pauta 6.2.0). Editora's
 * {@code ApiKeyVault}, without its encrypted file: where no keychain answers, a secret is kept in
 * memory for the session only, and the row that takes it says so.
 *
 * <p>One per config folder ({@link #of}). {@link #open} runs once at start, on the main thread
 * before the toolkit (or the headless run's), since a keychain may ask to be unlocked: it reads the
 * accounts the stores name and takes over what an older build left in their files ({@link
 * #adopting}), writing each to the keychain and reading it back before the file lets go of it. From
 * then on a read is from memory, on any thread, and a {@link #put} is kept in memory at once and
 * written by the {@code secret-store} thread, never the caller's (the FX thread, from Settings). A
 * keychain that refuses a write leaves every secret in memory for the rest of the session.
 */
public final class Secrets {

    private static final Logger LOG = Logger.getLogger(Secrets.class.getName());

    /** The proxy's password, {@code proxy.password} in the settings before 0.9. */
    public static final String PROXY = "proxy.password";

    /** One daemon thread for every vault, so writes reach the keychain in the order they were made. */
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("secret-store").factory());

    private static final Map<Path, Secrets> BY_DIR = new ConcurrentHashMap<>();

    private final Map<String, String> memory = new ConcurrentHashMap<>();
    /** Where writes go: the keychain, or null for the session only. */
    private volatile @Nullable SecretStore active;

    private final String storeName;
    private volatile String problem;
    private volatile boolean adopting;
    private volatile boolean sayOnStderr;
    private volatile boolean said;

    private Secrets(@Nullable SecretStore active, String storeName, String problem) {
        this.active = active;
        this.storeName = storeName;
        this.problem = problem;
    }

    /** A remote engine profile's password. */
    public static String profile(String id) {
        return "profile." + id;
    }

    /** A Torznab server's API key, by its URL (the server's identity, as sync has it). */
    public static String torznab(String url) {
        return "torznab." + url;
    }

    private static Path key(Path configDir) {
        return configDir.toAbsolutePath().normalize();
    }

    /**
     * The vault of that config folder: the one {@link #open} made, else one that has not asked any
     * keychain and keeps what it is given for the session (a test's folder, a store read before the
     * start opened the vault).
     */
    public static Secrets of(Path configDir) {
        return BY_DIR.computeIfAbsent(key(configDir), d -> new Secrets(null, SecretStore.NONE.name(), "not opened"));
    }

    /**
     * Opens the vault of {@code configDir} on {@code store}: whether it answers, then each of {@code
     * accounts} read into memory. Blocking, and never on the FX thread. Replaces a vault made
     * earlier by {@link #of}, keeping what that one holds.
     */
    public static Secrets open(Path configDir, SecretStore store, Collection<String> accounts) {
        boolean answers;
        String why = "";
        try {
            answers = store.available();
            if (!answers) why = store == SecretStore.NONE ? "no keychain" : store.name() + " does not answer";
        } catch (RuntimeException | LinkageError e) {
            answers = false;
            why = String.valueOf(e.getMessage());
        }
        Secrets vault = new Secrets(answers ? store : null, store.name(), why);
        Secrets earlier = BY_DIR.put(key(configDir), vault);
        if (earlier != null) vault.memory.putAll(earlier.memory);
        if (answers) {
            for (String account : accounts) {
                try {
                    store.read(account).filter(s -> !s.isEmpty()).ifPresent(s -> vault.memory.put(account, s));
                } catch (SecretStoreException | RuntimeException e) {
                    vault.toSessionOnly(e);
                    break;
                }
            }
        }
        LOG.info(() -> vault.sessionOnly()
                ? "Secrets: kept for this session only (" + vault.problem + ")"
                : "Secrets: in the " + store.name() + ", " + vault.memory.size() + " held");
        return vault;
    }

    /** Forgets every vault: a test's folders would otherwise pile up for the JVM's life. */
    public static void forget(Path configDir) {
        BY_DIR.remove(key(configDir));
    }

    /**
     * Runs {@code work} with every {@link #put} written at once on the caller's thread and read
     * back: how {@link #open}'s caller takes over the secrets an older build kept in its files, so
     * a file lets go of a secret only once the keychain has it (or the session holds it).
     */
    public void adopting(Runnable work) {
        adopting = true;
        try {
            work.run();
        } finally {
            adopting = false;
        }
    }

    /** The secret filed under {@code account}, or empty. From memory: any thread. */
    public String get(String account) {
        return memory.getOrDefault(account, "");
    }

    /**
     * Keeps {@code secret} under {@code account} (empty removes it), in memory at once and in the
     * keychain on the {@code secret-store} thread. Any thread.
     */
    public void put(String account, String secret) {
        String now = secret == null ? "" : secret;
        String was = now.isEmpty() ? memory.remove(account) : memory.put(account, now);
        if (now.equals(was == null ? "" : was) && !adopting) return;
        if (active == null) {
            if (!now.isEmpty()) tellSessionOnly();
            return;
        }
        if (adopting) store(account, now);
        else WRITER.execute(() -> store(account, now));
    }

    private void store(String account, String secret) {
        SecretStore store = active;
        if (store == null) return;
        try {
            if (secret.isEmpty()) {
                store.delete(account);
            } else {
                store.write(account, secret);
                if (!store.read(account).map(secret::equals).orElse(false))
                    throw new SecretStoreException(store.name() + " did not give the secret back");
            }
        } catch (SecretStoreException | RuntimeException e) {
            toSessionOnly(e);
        }
    }

    private void toSessionOnly(Exception e) {
        active = null;
        problem = String.valueOf(e.getMessage());
        LOG.log(Level.WARNING, "The keychain failed; secrets are kept for this session only", e);
        if (!memory.isEmpty()) tellSessionOnly();
    }

    /** A run with no window says it on standard error, once: there is no row to read it on. */
    public void sayOnStandardError() {
        sayOnStderr = true;
        if (sessionOnly() && !memory.isEmpty()) tellSessionOnly();
    }

    private void tellSessionOnly() {
        if (!sayOnStderr || said) return;
        said = true;
        System.err.println("Torrenta: no keychain to keep passwords and keys in (" + problem
                + "); they are kept for this session only");
    }

    /** True when nothing is written: no keychain answered, or one failed. What the rows say. */
    public boolean sessionOnly() {
        return active == null;
    }

    /** The keychain's name: "Secret Service", "macOS Keychain", "Windows Credential Manager", or "none". */
    public String storeName() {
        return storeName;
    }

    /** Why the secrets are kept for the session only; empty while the keychain has them. */
    public String problem() {
        return sessionOnly() ? problem : "";
    }

    /** Waits, at most five seconds, for the writes queued so far: the quit's, and a test's. */
    public static void flush() {
        try {
            WRITER.submit(() -> {}).get(5, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            LOG.log(Level.WARNING, "The last keychain write did not finish", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
