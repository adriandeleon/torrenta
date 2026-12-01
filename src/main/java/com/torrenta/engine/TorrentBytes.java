package com.torrenta.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.torrenta.i18n.Messages.tr;

/**
 * A {@code .torrent} file the person picked, named or dropped into a watch folder, read with its
 * size looked at first and the read capped (PERF-12, Pauta 6.2.0): a {@code .torrent} is kilobytes,
 * so one past {@link #MAX_BYTES} is refused before any of it is read, never loaded whole. The URL
 * fetch and the web API hold the same cap.
 */
public final class TorrentBytes {

    /** A .torrent is kilobytes; anything bigger is not one. */
    public static final int MAX_BYTES = 10 << 20;

    private TorrentBytes() {}

    /** The file's bytes, or an {@link IOException} saying it is too large to be a torrent. */
    public static byte[] read(Path file) throws IOException {
        return read(file, MAX_BYTES);
    }

    static byte[] read(Path file, int limit) throws IOException {
        if (Files.size(file) > limit) throw new IOException(tr("net.torrentTooLarge"));
        try (InputStream in = Files.newInputStream(file)) {
            // The size can grow between the look and the read: the read stops one byte past the cap.
            byte[] bytes = in.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException(tr("net.torrentTooLarge"));
            return bytes;
        }
    }
}
