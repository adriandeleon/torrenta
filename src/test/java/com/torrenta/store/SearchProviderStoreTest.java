package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.torrenta.search.TorznabEndpoint;
import com.torrenta.secrets.Secrets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchProviderStoreTest {

    @Test
    void entriesRoundTripThroughTheFile(@TempDir Path dir) throws IOException {
        SearchProviderStore store = new SearchProviderStore(dir.resolve("cfg"));
        store.load();
        assertTrue(store.entries().isEmpty(), "no file yet is simply empty");

        List<TorznabEndpoint> list = List.of(
                new TorznabEndpoint("Prowlarr", "http://localhost:9696/1/api", "s3cret", true, 22),
                new TorznabEndpoint("", "http://nas:9117/api/v2.0/indexers/all/results/torznab/api", "", false, -1));
        store.set(list);
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(list, store.entries());
        assertEquals(List.of(list.get(0)), store.enabled());

        SearchProviderStore again = new SearchProviderStore(dir.resolve("cfg"));
        again.load();
        assertEquals(list, again.entries(), "in the file's order, every field back, the key from the vault");
        com.torrenta.store.ListFiles.assertSameJson(
                "[\n"
                        + "  {\"type\":\"torznab\",\"name\":\"Prowlarr\",\"url\":\"http://localhost:9696/1/api\","
                        + "\"enabled\":true,\"categories\":22,\"keyNeeded\" : true},\n"
                        + "  {\"type\":\"torznab\",\"name\":\"nas\","
                        + "\"url\":\"http://nas:9117/api/v2.0/indexers/all/results/torznab/api\","
                        + "\"enabled\":false,\"categories\":-1}\n"
                        + "]\n",
                ListFiles.items(dir.resolve("cfg").resolve(SearchProviderStore.FILE)));
        try (var files = Files.list(dir.resolve("cfg"))) {
            assertTrue(files.noneMatch(p -> p.toString().endsWith(".part")), "written atomically");
        }

        again.set(List.of());
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals("[ ]\n", ListFiles.items(dir.resolve("cfg").resolve(SearchProviderStore.FILE)));
        assertEquals(
                "",
                Secrets.of(dir.resolve("cfg")).get(Secrets.torznab("http://localhost:9696/1/api")),
                "key let go of");
    }

    /** SET-13 (Pauta 6.2.0): a key an older build wrote moves to the keychain and out of the file. */
    @Test
    void aKeyInTheFileMovesToTheVaultAndOutOfTheFile(@TempDir Path dir) throws IOException {
        Files.writeString(
                dir.resolve(SearchProviderStore.FILE),
                "[{\"type\":\"torznab\",\"name\":\"P\",\"url\":\"http://nas:9696/1/api\","
                        + "\"apiKey\":\"s3cret\",\"enabled\":true,\"categories\":-1}]");
        SearchProviderStore store = new SearchProviderStore(dir);
        store.load();
        assertEquals("s3cret", store.entries().get(0).apiKey());
        assertEquals("s3cret", Secrets.of(dir).get(Secrets.torznab("http://nas:9696/1/api")));
        String file = Files.readString(dir.resolve(SearchProviderStore.FILE));
        assertFalse(file.contains("s3cret"), file);
        assertTrue(file.contains("\"keyNeeded\" : true"), "the entry still says it takes a key: " + file);
        assertEquals(List.of("http://nas:9696/1/api"), SearchProviderStore.urls(dir));
    }

    /** A key kept for one session only reads as still to be typed in at the next. */
    @Test
    void aKeyTheVaultLostReadsAsNeededHere(@TempDir Path dir) throws IOException {
        new SearchProviderStore(dir).set(List.of(new TorznabEndpoint("P", "http://nas:9696/1/api", "s3cret")));
        StoreWrites.flush(); // the file is written on the store-write thread
        Secrets.forget(dir);
        SearchProviderStore again = new SearchProviderStore(dir);
        again.load();
        assertTrue(again.entries().get(0).keyNeeded());
        assertEquals("", again.entries().get(0).apiKey());
    }

    @Test
    void anEntryWaitingForItsKeySaysSoInTheFile(@TempDir Path dir) throws IOException {
        SearchProviderStore store = new SearchProviderStore(dir);
        TorznabEndpoint waiting = new TorznabEndpoint("P", "http://nas:9696/1/api", "", true, -1, true);
        store.set(List.of(waiting));
        StoreWrites.flush(); // the file is written on the store-write thread
        assertTrue(Files.readString(dir.resolve(SearchProviderStore.FILE)).contains("\"keyNeeded\" : true"));
        SearchProviderStore again = new SearchProviderStore(dir);
        again.load();
        assertEquals(List.of(waiting), again.entries());
    }

    @Test
    void anUnreadableFileIsEmptyNotFatal(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(SearchProviderStore.FILE), "{ not a list");
        SearchProviderStore store = new SearchProviderStore(dir);
        store.load();
        assertTrue(store.entries().isEmpty());
    }

    @Test
    void theFormatIsPureAndForgiving() throws IOException {
        assertEquals("[ ]\n", SearchProviderStore.format(List.of()));
        assertEquals(List.of(), SearchProviderStore.parse("[]"));
        List<TorznabEndpoint> parsed = SearchProviderStore.parse("[\n"
                + " {\"type\":\"torznab\",\"url\":\"http://h/api\",\"extra\":{\"deep\":[1,2]},\"categories\":\"many\"},\n"
                + " {\"type\":\"definition\",\"url\":\"http://other/api\"},\n"
                + " {\"type\":\"torznab\",\"name\":\"no url\"},\n"
                + " 42\n"
                + "]");
        assertEquals(
                List.of(new TorznabEndpoint("h", "http://h/api", "", true, -1)),
                parsed,
                "unknown fields skipped, another type skipped, no URL skipped, a stray value skipped");
        assertThrows(IOException.class, () -> SearchProviderStore.parse("{}"));
        assertThrows(IOException.class, () -> SearchProviderStore.parse("[{\"url\":\"x\""));
        assertThrows(IOException.class, () -> SearchProviderStore.parse(""));
    }
}
