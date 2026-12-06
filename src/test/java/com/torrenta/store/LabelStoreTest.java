package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.torrenta.engine.Category;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LabelStoreTest {

    @Test
    void categoriesRoundTripThroughTheFile(@TempDir Path dir) throws IOException {
        LabelStore store = new LabelStore(dir.resolve("cfg"));
        store.load();
        assertTrue(store.categories().isEmpty(), "no folder yet is simply empty");

        store.putCategory(new Category("Movies", "/data/movies"));
        StoreWrites.flush(); // the file is written on the store-write thread
        store.putCategory(new Category("linux"));
        StoreWrites.flush(); // the file is written on the store-write thread
        store.putCategory(new Category("Movies", "/elsewhere"));
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(
                List.of(new Category("linux"), new Category("Movies", "/elsewhere")),
                store.categories(),
                "sorted ignoring case, a second put replaces the path");
        assertEquals("/elsewhere", store.category(" Movies ").orElseThrow().savePath());
        assertTrue(store.category("none").isEmpty());

        LabelStore again = new LabelStore(dir.resolve("cfg"));
        again.load();
        assertEquals(store.categories(), again.categories());

        again.removeCategory("linux");
        StoreWrites.flush(); // the file is written on the store-write thread
        again.removeCategory("never there");
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(List.of(new Category("Movies", "/elsewhere")), again.categories());
        ListFiles.assertSameJson(
                "[\n  {\"name\":\"Movies\",\"savePath\":\"/elsewhere\"}\n]\n",
                ListFiles.items(dir.resolve("cfg").resolve(LabelStore.CATEGORIES_FILE)));
        try (var files = Files.list(dir.resolve("cfg"))) {
            assertTrue(files.noneMatch(p -> p.toString().endsWith(".part")), "written atomically");
        }
    }

    @Test
    void everyWriteIsHeardAndANoOpIsNot(@TempDir Path dir) throws IOException {
        LabelStore store = new LabelStore(dir);
        store.load();
        int[] heard = {0};
        store.setOnChanged(() -> heard[0]++);
        store.putCategory(new Category("Movies"));
        StoreWrites.flush(); // the file is written on the store-write thread
        store.addTags(List.of("hd"));
        StoreWrites.flush(); // the file is written on the store-write thread
        store.addTags(List.of("HD"));
        StoreWrites.flush(); // the file is written on the store-write thread
        store.removeTag("never there");
        StoreWrites.flush(); // the file is written on the store-write thread
        store.removeCategory("never there");
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(2, heard[0], "only the two writes");
        store.removeTag("hd");
        StoreWrites.flush(); // the file is written on the store-write thread
        store.removeCategory("movies");
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(4, heard[0]);
    }

    @Test
    void tagsRoundTripNormalised(@TempDir Path dir) throws IOException {
        LabelStore store = new LabelStore(dir);
        store.load();
        store.addTags(List.of("hd, 4k", " HD "));
        StoreWrites.flush(); // the file is written on the store-write thread
        assertEquals(List.of("4k", "hd"), store.tags(), "split, trimmed, one spelling");
        store.addTags(List.of("hd"));
        StoreWrites.flush(); // the file is written on the store-write thread
        store.removeTag("4k");
        StoreWrites.flush(); // the file is written on the store-write thread
        LabelStore again = new LabelStore(dir);
        again.load();
        assertEquals(List.of("hd"), again.tags());
        assertEquals("[ \"hd\" ]\n", ListFiles.items(dir.resolve(LabelStore.TAGS_FILE)));
    }

    @Test
    void anUnreadableFileIsEmptyNotFatal(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(LabelStore.CATEGORIES_FILE), "{ not a list");
        Files.writeString(dir.resolve(LabelStore.TAGS_FILE), "[\"ok\"");
        LabelStore store = new LabelStore(dir);
        store.load();
        assertTrue(store.categories().isEmpty());
        assertTrue(store.tags().isEmpty());
    }

    @Test
    void theFormatsArePure() throws IOException {
        assertEquals("[ ]\n", LabelStore.formatCategories(List.of()));
        assertEquals(List.of(), LabelStore.parseCategories("[]"));
        assertEquals(
                List.of(new Category("a", "/p")),
                LabelStore.parseCategories(
                        "[{\"savePath\":\"/p\",\"name\":\"a\",\"x\":[1,2]},{\"name\":\"\"},{\"nope\":1}]"),
                "order of fields free, unknown fields skipped, nameless entries dropped");
        assertThrows(IOException.class, () -> LabelStore.parseCategories("{}"));
        assertThrows(IOException.class, () -> LabelStore.parseCategories("[1"));
        assertEquals(List.of("a", "b"), LabelStore.parseTags("[\"b\", \"a\", 7, [\"x\"]]"));
        assertThrows(IOException.class, () -> LabelStore.parseTags("\"a\""));
        assertEquals("[ \"a\", \"b\" ]\n", LabelStore.formatTags(List.of("a", "b")));
    }
}
