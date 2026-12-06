package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.torrenta.search.TorznabEndpoint;
import com.torrenta.secrets.Secrets;
import org.jspecify.annotations.Nullable;

/**
 * The search providers: {@code search-providers.json} in the config folder, one entry per
 * Torznab endpoint.
 *
 * <p>Written whole and atomically on every change, as the watch-folder store is. Not in the
 * settings file. An API key is not in it either: it is in the keychain under {@link
 * Secrets#torznab} (SET-13, Pauta 6.2.0), and one an older build wrote here moves there on the
 * next load. Settings sync carries the entries but never their keys ({@code SyncSearch}): an API
 * key is a secret and this machine's. Each entry carries
 * a {@code type}, {@code torznab} today, so the declarative providers can share the file later;
 * an entry of a type this build does not know is skipped on read and lost on the next write.
 * Synchronized: the Settings window writes on the FX thread while a search reads from its own.
 */
public final class SearchProviderStore {

    private static final Logger LOG = Logger.getLogger(SearchProviderStore.class.getName());

    /** The files' schema (SET-09): 1 added the version, around the same list as before. */
    public static final int SCHEMA_VERSION = 1;

    static final java.util.List<java.util.function.UnaryOperator<String>> MIGRATIONS =
            java.util.List.of(ConfigSchema.ADDED_A_FIELD);
    public static final String FILE = "search-providers.json";
    static final String TYPE_TORZNAB = "torznab";

    private final Path dir;
    private final List<TorznabEndpoint> entries = new ArrayList<>();
    /** The URLs as last loaded or set: one that leaves the list takes its key out of the keychain. */
    private final java.util.Set<String> known = new java.util.HashSet<>();

    public SearchProviderStore(Path dir) {
        this.dir = dir;
    }

    /** Reads the file; missing is empty, unreadable is empty and a log line. */
    public synchronized void load() {
        entries.clear();
        Path file = dir.resolve(FILE);
        if (!Files.isRegularFile(file)) return;
        List<TorznabEndpoint> read;
        try {
            read = parse(ConfigSchema.readList(file, MIGRATIONS));
        } catch (IOException | RuntimeException e) {
            ConfigBackup.keepCorrupt(file, e);
            LOG.log(Level.WARNING, "Could not read " + file + "; no search providers", e);
            return;
        }
        Secrets secrets = Secrets.of(dir);
        boolean found = false;
        for (TorznabEndpoint e : read) {
            String account = Secrets.torznab(e.url());
            known.add(e.url());
            if (!e.apiKey().isEmpty()) {
                secrets.put(account, e.apiKey());
                found = true;
                entries.add(e);
            } else {
                entries.add(e.withKey(secrets.get(account)));
            }
        }
        if (found) {
            try {
                write(file, ConfigSchema.wrapList(SCHEMA_VERSION, format(entries)));
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Could not write " + file + " without its keys", e);
            }
        }
    }

    /** The URLs in the file, for the keychain's accounts at start; empty when there is none or it does not read. */
    public static List<String> urls(Path dir) {
        try {
            Path file = dir.resolve(FILE);
            if (!Files.isRegularFile(file)) return List.of();
            return parse(ConfigSchema.readList(file, MIGRATIONS)).stream()
                    .map(TorznabEndpoint::url)
                    .toList();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Every entry, in the file's order. */
    public synchronized List<TorznabEndpoint> entries() {
        return List.copyOf(entries);
    }

    /** The enabled entries, in the file's order: the ones a search asks. */
    public synchronized List<TorznabEndpoint> enabled() {
        return entries.stream().filter(TorznabEndpoint::enabled).toList();
    }

    /** Replaces the list and writes it at once. */
    public synchronized void set(List<TorznabEndpoint> list) throws IOException {
        entries.clear();
        entries.addAll(list);
        List<TorznabEndpoint> copy = List.copyOf(entries);
        StoreWrites.later(dir.resolve(FILE), () -> ConfigSchema.wrapList(SCHEMA_VERSION, format(copy)));
        Secrets secrets = Secrets.of(dir);
        java.util.Set<String> kept = new java.util.HashSet<>();
        for (TorznabEndpoint e : entries) {
            kept.add(e.url());
            // An entry waiting for its key keeps whatever this machine had under its URL.
            if (!e.keyNeeded()) secrets.put(Secrets.torznab(e.url()), e.apiKey());
        }
        for (String gone : known) if (!kept.contains(gone)) secrets.put(Secrets.torznab(gone), "");
        known.clear();
        known.addAll(kept);
    }

    /** Written beside the file and moved into place, so a crash mid-write never truncates it. */
    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".part");
        try {
            Files.writeString(tmp, text);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ---- the format, pure -----------------------------------------------------------------------

    /**
     * One Torznab server as the file holds it. {@code apiKey} is read only: an older build wrote it,
     * and {@link #load} moves it to the keychain. {@code keyNeeded} is written only when true.
     */
    record Entry(
            @Nullable String type,
            @Nullable String name,
            @Nullable String url,
            @Nullable String apiKey,
            @Nullable Boolean enabled,
            @Nullable Integer categories,
            @Nullable Boolean keyNeeded) {

        static Entry of(TorznabEndpoint e) {
            return new Entry(
                    TYPE_TORZNAB, e.name(), e.url(), null, e.enabled(), e.categories(), e.takesKey() ? true : null);
        }
    }

    /**
     * {@code [{"type":"torznab","name":"…","url":"…","enabled":true,"categories":-1}, …]};
     * {@code "keyNeeded":true} on an entry that takes a key, which the keychain holds and the file
     * never does: one that is not there at the next start (kept for a session only) reads as still to
     * be typed in here.
     */
    public static String format(Collection<TorznabEndpoint> entries) {
        return ConfigJson.list(entries.stream().map(Entry::of).toList());
    }

    /**
     * The inverse; an entry without a URL, or of another type, is skipped; anything unreadable
     * throws. An {@code apiKey} an older build wrote is read, for {@link #load} to move to the
     * keychain.
     */
    public static List<TorznabEndpoint> parse(String text) throws IOException {
        List<TorznabEndpoint> out = new ArrayList<>();
        for (Entry e : ConfigJson.items(text == null ? "" : text, Entry.class, "search providers")) {
            String type = e.type() == null ? TYPE_TORZNAB : e.type();
            String url = e.url() == null ? "" : e.url();
            if (!type.equals(TYPE_TORZNAB) || url.isBlank()) continue;
            out.add(new TorznabEndpoint(
                    e.name() == null ? "" : e.name(),
                    url,
                    e.apiKey() == null ? "" : e.apiKey(),
                    !Boolean.FALSE.equals(e.enabled()),
                    e.categories() == null ? -1 : e.categories(),
                    Boolean.TRUE.equals(e.keyNeeded())));
        }
        return out;
    }
}
