<p align="center">
  <img src="branding/torrenta.png" alt="" width="128" height="128">
</p>

<h1 align="center">Torrenta</h1>

<p align="center">
  <a href="https://github.com/adriandeleon/torrenta/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/adriandeleon/torrenta/actions/workflows/ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/adriandeleon/torrenta"></a>
  <img alt="Java" src="https://img.shields.io/badge/Java-25-orange">
  <img alt="JavaFX" src="https://img.shields.io/badge/JavaFX-27-blue">
  <img alt="Platforms" src="https://img.shields.io/badge/platforms-macOS%20%C2%B7%20Windows%20%C2%B7%20Linux-lightgrey">
</p>

<p align="center">

[![Pauta](https://img.shields.io/badge/Pauta-6.2.0%20%C2%B7%20Partial-d29922)](https://torrenta-project.dev/docs/pauta/)

</p>

A keyboard-first BitTorrent client for macOS, Windows and Linux. Every action has a key and a
place in the command palette; a typed filter finds, selects and acts on torrents; and when one is
not moving, the detail pane says why and offers the fix. Underneath is libtorrent, the engine
qBittorrent and Deluge use, so it speaks DHT, PeX, uTP, encryption and v2 torrents as they do.

Working toward [Pauta (the adl desktop apps guidelines)](https://pauta-project.dev/), edition [6.2.0](https://pauta-project.dev/6.2.0/), [Pauta conformance: Partial](https://torrenta-project.dev/docs/pauta/).

**Website: [torrenta-project.dev](https://torrenta-project.dev/)**:
features, documentation, keybindings and release news.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/screenshot-dark.png">
    <img src="docs/images/screenshot-light.png" alt="Torrenta's main window: the sidebar, the torrent list with five downloads and seeds, and the detail pane's Overview of the selected torrent with its pieces and speed graph" width="860">
  </picture>
</p>

## Highlights

- **Keyboard first.** `Ctrl+K` filters the list in a small language (`seeds<5 cat:films state:downloading`),
  `Ctrl+Shift+P` (or `Alt+X`) opens the command palette, and a command typed with its argument (`>set-category Films`)
  acts on what is selected or matched. Every chord can be rebound.
- **Says why.** The detail pane's Overview names what holds a torrent back (an error, no peers, pieces
  nobody has, a password-protected archive) with the remedy one key away.
- **A careful Add dialog.** A magnet's file list while you look, how healthy the swarm is, the
  space the files leave, and a warning when a torrent hides a program among its videos.
- **Search and RSS.** Torznab servers (Prowlarr, Jackett) or definition files for a site, and feeds
  with qBittorrent-style download rules.
- **Plays while it downloads.** Stream a file to mpv or VLC, the pieces it needs fetched first.
- **Remote and headless.** qBittorrent's WebUI API for Sonarr, Radarr and remote apps, a
  Transmission daemon as the engine, and `torrenta-nox` for a server.
- **Moves in from another client.** Imports torrents from qBittorrent, Transmission and Deluge
  without rechecking their files.
- **Your settings, everywhere.** Settings sync through a git repository; passwords stay in the
  system's keychain.

Every feature in full is on the [website](https://torrenta-project.dev/).

## Install

Download the latest release from
[GitHub Releases](https://github.com/adriandeleon/torrenta/releases/latest):

- **macOS (Apple Silicon):** the `.dmg`, signed and notarized.
- **Windows (x64):** the `.msi`.
- **Linux (x86_64):** the `.deb` or `.rpm`, signed.

Each release says how to verify the files.

## Build

You need a JDK 25; Maven comes with the project.

```bash
./mvnw javafx:run
```

`./mvnw verify` runs the tests and the formatter's check, and
`./mvnw clean -Pdist -DskipTests package` makes the native app image. Contributing is
[CONTRIBUTING.md](CONTRIBUTING.md); the developer guides are in [docs/](docs/README.md).

## Command line

```
Usage: torrenta [options] [--] [torrent-file | magnet-link]...

Options:
  -h, --help             Show this help and exit
  -v, --version          Print the version and exit
      --report           Write a problem report (system details and the last two
                         session logs, redacted) to the current folder and open
                         a GitHub issue for it, without starting Torrenta
      --config-dir DIR   Keep settings and resume data in DIR (default ~/.torrenta,
                         or $TORRENTA_CONFIG_DIR when it is set)
      --dev              Keep them in ~/.torrenta-dev, apart from the real ones
      --headless         Run without a window: add what arrives without asking, log
                         to stdout, stop on SIGTERM
      --simple           Start in Simple mode, the essentials only, for this
                         session; the saved setting is left as it is
      --minimized        Start behind the tray icon (minimised where there is no
                         tray), as a start at login does
      --new-instance     Start another Torrenta rather than handing what is on the
                         command line to the one running; give it its own
                         --config-dir, or the two write over each other
      --set-remote-password
                         Read a password for Remote access from the terminal (or
                         a line of stdin), keep its hash in the settings and exit
  --                     Everything after it is a torrent file, even one whose
                         name starts with a dash
```

A second Torrenta started on the same config folder hands its torrents to the running one.

## Config folder

Everything lives in `~/.torrenta`, the same place on every system: the settings
(`settings.properties`, and the window's size and layout in `session.properties`), each torrent's resume data (`torrents/`), the categories, tags, feeds and
search providers. `--config-dir DIR` moves it, `--dev` uses `~/.torrenta-dev`, and so does
`TORRENTA_CONFIG_DIR`, in that order. Passwords and API keys are never in it: they go to the
system's keychain.

## License

MIT, © 2026 Adrián Arturo De León Saldivar. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
