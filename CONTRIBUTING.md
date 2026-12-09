# Contributing to Torrenta

Thank you for looking. Torrenta is a keyboard-first BitTorrent client on JDK 25, JavaFX 27 and
libtorrent; the developer guides are in [docs/](docs/README.md).

## Build and run

You need a **JDK 25 or newer** and nothing else: Maven comes as `./mvnw`. Format on a 25
(`./mvnw spotless:apply`): on newer JDKs the formatter does not run and the check is skipped.

```bash
./mvnw javafx:run
```

`scripts/dev-run.sh -Dfoo=bar -- <args>` runs it with options of your own, and
`scripts/dev-run.sh -- --headless` without a window. More in
[docs/building-and-packaging.md](docs/building-and-packaging.md).

## Test and format

```bash
./mvnw verify
```

That runs the formatter's check (Spotless with Palantir Java Format), NullAway, every test and the
coverage floor. Fix the formatting with:

```bash
./mvnw spotless:apply
```

The test harness, and the capture hook that drives the real window for a UI change, are in
[docs/testing.md](docs/testing.md). Before changing the engine, read
[docs/gotchas.md](docs/gotchas.md): libtorrent through JNI has sharp edges, and each one is there.

## Open a pull request

1. Branch from `master` (a git worktree per task if you work on several at once).
2. Keep `./mvnw verify` green, and drive a UI change with the capture hook rather than reasoning about it.
3. Add a line under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md) for anything a user would
   notice, opening with a bold one-line summary.
4. Put every string a user reads in all six catalogues under `src/main/resources/com/torrenta/i18n/`.
5. Open the pull request against `master`, saying what changed and how you checked it. CI builds and
   tests it on Linux, macOS and Windows.

The conventions the code follows are in [docs/conventions.md](docs/conventions.md); the rules the
app works toward are [Pauta](https://pauta-project.dev/6.2.0/), the adl desktop apps guidelines.
