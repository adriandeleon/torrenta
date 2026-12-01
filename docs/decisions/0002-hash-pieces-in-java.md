# 2. Hash pieces in Java when creating a torrent

## Context

libtorrent's `set_piece_hashes` reads the files through its memory-mapped disk I/O. Once a file of
more than `mmap_file_size_cutoff` pieces is mapped, libtorrent installs a SIGSEGV/SIGBUS handler of
its own in place of the JVM's, without chaining; the JVM's next safepoint poll then kills the process
(exit 139, no `hs_err` file). The session's settings move the cutoff out of the way for downloads,
but `set_piece_hashes` does not read them.

## Decision

`Engine.create` hashes in Java (`PieceHasher`: v1 pieces and v2 piece layers, bit for bit
libtorrent's) and uses `create_torrent` only to list the files, lay them out and write the
`.torrent`. `theJavaHasherMatchesLibtorrentsOwnBitForBit` compares the two on files under the cutoff.

## Consequences

- Creating a torrent cannot take the JVM down, and can be cancelled at the next piece.
- Torrenta owns a hasher: a change in how libtorrent lays out v2 or hybrid torrents has to be
  followed here, and the comparison test is what notices.
- libtorrent4j's `TorrentBuilder` stays, for tests on small files only.
