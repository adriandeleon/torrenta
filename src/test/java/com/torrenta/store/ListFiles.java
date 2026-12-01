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
}
