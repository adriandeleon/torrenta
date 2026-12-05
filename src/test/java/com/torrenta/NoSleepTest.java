package com.torrenta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** QUAL-07 (Pauta 6.2.0): no test sleeps; it waits through {@link Await} or on a latch. */
class NoSleepTest {

    @Test
    void noTestSleeps() throws IOException {
        String sleep = "Thread." + "sleep(";
        try (Stream<Path> files = Files.walk(Path.of("src/test"))) {
            List<String> sleeping = files.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        try {
                            return Files.readString(p).contains(sleep);
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    })
                    .map(Path::toString)
                    .sorted()
                    .toList();
            assertEquals(List.of(), sleeping, "wait on a condition (Await) or a latch, never a sleep");
        }
    }
}
