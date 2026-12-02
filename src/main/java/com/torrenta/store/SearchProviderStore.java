package com.torrenta.store;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.torrenta.search.TorznabEndpoint;
import com.torrenta.secrets.Secrets;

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
    private static final JsonFactory JSON = new JsonFactory();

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
     * {@code [{"type":"torznab","name":"…","url":"…","enabled":true,"categories":-1}, …]}, one
     * entry per line; {@code "keyNeeded":true} after the categories on an entry that takes a key,
     * which the keychain holds and the file never does: one that is not there at the next start
     * (kept for a session only) reads as still to be typed in here.
     */
    public static String format(Collection<TorznabEndpoint> entries) {
        // One object per line, the comma at the line's end: each is generated on its own, since
        // Jackson puts its comma after anything written raw before the next value.
        StringBuilder sb = new StringBuilder("[");
        int i = 0;
        for (TorznabEndpoint e : entries) {
            sb.append(i++ == 0 ? "\n  " : ",\n  ").append(formatEntry(e));
        }
        if (!entries.isEmpty()) sb.append('\n');
        return sb.append("]\n").toString();
    }

    private static String formatEntry(TorznabEndpoint e) {
        StringWriter out = new StringWriter();
        try (JsonGenerator g = JSON.createGenerator(out)) {
            g.writeStartObject();
            g.writeStringField("type", TYPE_TORZNAB);
            g.writeStringField("name", e.name());
            g.writeStringField("url", e.url());
            g.writeBooleanField("enabled", e.enabled());
            g.writeNumberField("categories", e.categories());
            if (e.takesKey()) g.writeBooleanField("keyNeeded", true);
            g.writeEndObject();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return out.toString();
    }

    /**
     * The inverse; an entry without a URL, or of another type, is skipped; anything unreadable
     * throws. An {@code apiKey} an older build wrote is read, for {@link #load} to move to the
     * keychain.
     */
    public static List<TorznabEndpoint> parse(String text) throws IOException {
        List<TorznabEndpoint> out = new ArrayList<>();
        try (JsonParser p = JSON.createParser(text == null ? "" : text)) {
            if (p.nextToken() != JsonToken.START_ARRAY) throw new IOException("not a list of search providers");
            JsonToken entry;
            while ((entry = p.nextToken()) != JsonToken.END_ARRAY) {
                if (entry == null) throw new IOException("the list is cut short");
                if (entry != JsonToken.START_OBJECT) {
                    p.skipChildren();
                    continue;
                }
                String type = TYPE_TORZNAB;
                String name = "";
                String url = "";
                String apiKey = "";
                boolean enabled = true;
                int categories = -1;
                boolean keyNeeded = false;
                while (p.nextToken() == JsonToken.FIELD_NAME) {
                    String field = p.currentName();
                    JsonToken value = p.nextToken();
                    if (value == JsonToken.VALUE_STRING) {
                        switch (field) {
                            case "type" -> type = p.getText();
                            case "name" -> name = p.getText();
                            case "url" -> url = p.getText();
                            case "apiKey" -> apiKey = p.getText();
                            default -> {}
                        }
                    } else if (field.equals("enabled")
                            && (value == JsonToken.VALUE_TRUE || value == JsonToken.VALUE_FALSE)) {
                        enabled = p.getBooleanValue();
                    } else if (field.equals("keyNeeded")
                            && (value == JsonToken.VALUE_TRUE || value == JsonToken.VALUE_FALSE)) {
                        keyNeeded = p.getBooleanValue();
                    } else if (field.equals("categories") && value == JsonToken.VALUE_NUMBER_INT) {
                        categories = p.getIntValue();
                    } else {
                        p.skipChildren();
                    }
                }
                if (type.equals(TYPE_TORZNAB) && !url.isBlank())
                    out.add(new TorznabEndpoint(name, url, apiKey, enabled, categories, keyNeeded));
            }
        } catch (RuntimeException e) {
            throw new IOException("not a list of search providers: " + e.getMessage(), e);
        }
        return out;
    }
}
