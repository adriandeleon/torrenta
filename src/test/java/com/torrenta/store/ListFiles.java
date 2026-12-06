package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests: a list file's entries, once it is seen to carry the current schema (SET-09). */
public final class ListFiles {

    private ListFiles() {}

    /** The list inside {@code file}, as the store's own {@code format} writes it, with its newline. */
    public static String items(Path file) throws IOException {
        ConfigSchema.Listed listed = ConfigSchema.unwrapList(Files.readString(file));
        assertEquals(1, listed.version(), file + " carries its schema");
        return listed.items() + "\n";
    }

    /** {@code expected} and {@code actual} are the same JSON, whatever their layout. */
    public static void assertSameJson(String expected, String actual) throws IOException {
        assertSameJson(expected, actual, "the same JSON");
    }

    /** {@code expected} and {@code actual} are the same JSON, whatever their layout. */
    public static void assertSameJson(String expected, String actual, String message) throws IOException {
        assertEquals(ConfigJson.MAPPER.readTree(expected), ConfigJson.MAPPER.readTree(actual), message + ": " + actual);
    }
}
