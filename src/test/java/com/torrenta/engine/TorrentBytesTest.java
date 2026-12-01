package com.torrenta.engine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A picked .torrent is read only when it is small enough to be one. */
class TorrentBytesTest {

    @Test
    void aFileUpToTheCapIsReadWhole(@TempDir Path dir) throws IOException {
        Path file = Files.write(dir.resolve("a.torrent"), new byte[] {1, 2, 3, 4});
        assertArrayEquals(new byte[] {1, 2, 3, 4}, TorrentBytes.read(file, 4));
    }

    @Test
    void aFilePastTheCapIsRefusedBeforeItIsRead(@TempDir Path dir) throws IOException {
        Path file = Files.write(dir.resolve("big.torrent"), new byte[5]);
        assertThrows(IOException.class, () -> TorrentBytes.read(file, 4));
    }

    @Test
    void theCapIsTenMebibytes(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("huge.torrent");
        try (var channel = java.nio.channels.FileChannel.open(
                file, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
            channel.write(java.nio.ByteBuffer.wrap(new byte[1]), TorrentBytes.MAX_BYTES); // sparse
        }
        assertThrows(IOException.class, () -> TorrentBytes.read(file));
    }
}
