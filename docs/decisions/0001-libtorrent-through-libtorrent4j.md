# 1. libtorrent, through libtorrent4j, behind an engine interface

## Context

A BitTorrent client lives or dies by its protocol engine: DHT, PeX, uTP, encryption, v2 and hybrid
torrents, the piece picker, resume data. Writing one in Java would be years of work and would trail
the clients people already trust. qBittorrent and Deluge are both built on libtorrent (rasterbar).

## Decision

Torrenta uses libtorrent through libtorrent4j's JNI bindings (SWIG), pinned to one release, and
nothing above `com.torrenta.engine` may import a libtorrent type: the window and the session talk to
`Engine`, `Torrent` and `TorrentDetail`. Transmission over its RPC is the second `Engine`, and
`Engine.Capability` says what each can do.

## Consequences

- Parity with qBittorrent is a matter of exposing what libtorrent already does, not of writing
  protocol code.
- The bindings are thin and unforgiving: SWIG constants must not be touched before the native is
  loaded, vector elements point into vectors the collector frees, a handle's `torrent_info` can be
  freed under a read, and the pinned libtorrent has a crash of its own on its network thread.
  [gotchas.md](../gotchas.md) records each and what the engine does about it.
- Only three targets have a native library (linux-x64, macos-arm64, windows-x64), so only they are
  released.
- A pin is moved on purpose, with the engine's soak run (`engine-soak.yml`) before and after.
