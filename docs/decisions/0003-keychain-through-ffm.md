# 3. The system keychain through FFM, with no keychain library

## Context

Pauta's SET-13 wants the secrets a person gives the app (here the proxy's password, a remote engine
profile's password and a Torznab server's API key) kept in the system's keychain, never in a file.
Editora does it with JNA. Torrenta already depends on the JDK's Foreign Function & Memory API (it
reads libtorrent's piece buffers with it), and JNA would add a native library of its own to every
image.

## Decision

`com.torrenta.secrets` calls libsecret on Linux, the Security framework on macOS and `CredReadW` /
`CredWriteW` on Windows through FFM. The vault is opened once on the main thread before the toolkit,
since a keychain may ask to be unlocked; reads are from memory and writes run on one background
thread, each read back. With no keychain, or one that fails, a secret is kept for the session only
and the row that takes it says so: never a file, never an encrypted file beside the settings.

## Consequences

- No new dependency, and the same code path on all three systems.
- The downcalls are hand-written against C headers (struct layouts, variadic calls), so a mistake
  shows up as a crash, not a compile error; `KeychainTest` asks the real keychain on each CI system.
- A headless server with no Secret Service loses the proxy's password at every restart.
