# Torrenta

A keyboard-first, cross-platform BitTorrent client. JDK 25 + JavaFX 27 + Maven, modular (JPMS,
module `com.torrenta`). Same author, layout and conventions as Termina and Editora.

## Commands

- Run: `./mvnw javafx:run`; without a window, `scripts/dev-run.sh -- --headless` (stdout is the
  log, SIGTERM stops it; the website's [Headless](https://torrenta-project.dev/docs/headless/) page)
- Test + format check: `./mvnw verify` (Spotless/Palantir runs at `verify`; `./mvnw spotless:apply`
  fixes formatting)
- Native app image: **`./mvnw clean -Pdist -DskipTests package`** ⇒ `target/dist/Torrenta{.app}`;
  add `-Dskip.installers=false` for the installers. `clean` is **required**: jlink's input is built
  from `target/classes`, and an incremental compile can leave that inconsistent.
- Run with ad-hoc options: **`scripts/dev-run.sh -Dfoo=bar -- <app args>`**. `mvn javafx:run`
  cannot take them — the plugin's `<options>` are fixed in the pom.
- Smoke: `scripts/dev-run.sh -Dtorrenta.capture=/tmp/shot.png -- "magnet:?…"` renders the real
  window, writes a PNG, prints `capture:` lines and exits; `-Dtorrenta.captureAction=` drives it first.
  Every action and line it knows is in [docs/testing.md](docs/testing.md#the-capture-hook).

Run Maven from the project root with a JDK 25 or newer (PLAT-01). CI, the release and the packaged runtime
are 25; on 26 and up the format check is skipped with a warning, since Palantir runs only on 25, so run
`./mvnw spotless:apply` on a 25 before committing.

## Pauta

Torrenta is working toward Pauta (the adl desktop apps guidelines), edition [6.2.0](https://pauta-project.dev/6.2.0/).
Its rules for a coding agent: https://pauta-project.dev/6.2.0/llms.txt (every rule in one file:
https://pauta-project.dev/6.2.0/llms-full.txt).

- Before building a feature, read the rules on its page. Cite a rule by its ID and edition: "KBD-07 (Pauta 6.2.0)".
- Read the numbered edition, never latest/. Moving to a newer edition is its own change: `pauta.version` in
  pom.xml, `src/test/resources/pauta-rules.json`, this file and the README change together.

The edition's one source is `pauta.version` in `pom.xml`, filtered into `build-info.properties` and read
through `AppInfo.PAUTA_EDITION`; About, the Pauta window (Help → Pauta Conformance, `help.pauta`), the
README's badge and line, and this file name it (`EditionTest`). Every MUST and SHOULD the app does not meet
is an exception in `src/main/resources/com/torrenta/pauta.json`: `pending` with an issue (today they all link
one umbrella issue), `deviation` (SHOULDs only) with a decision record in `docs/decisions/`, or
`not-applicable` with a reason; the reason is one plain sentence for the user. `PautaConformance` computes
Complete, Core or Partial from it, and `PautaConformanceTest` holds the file to the edition's rules and the
README to the result. **Meeting a rule removes its entry in the same change**, and ticks it in the issue.
The last audit is `docs/pauta-audit.md` (`.json`), written by the edition's `pauta-audit` skill
(`https://pauta-project.dev/<edition>/skills/pauta-audit/SKILL.md`).

## Worktrees

One task, one worktree: other sessions edit the main checkout at the same time, so feature work happens in
a git worktree on its own branch (`git worktree add ../torrenta-<task> -b <branch>`), committed and opened
as a pull request from there. Never `git stash` in a shared checkout.

## Change checklist

- `./mvnw verify` passes (Spotless, NullAway, the tests, the coverage floor).
- A user-visible change has a line in `CHANGELOG.md` under Unreleased, and the guides it touches change with it.
- Every new string a user reads is in all six catalogues; a new setting follows the "new setting" convention below.
- A UI change is checked by driving it (the capture hook), not by reasoning.
- A Pauta rule met removes its `pauta.json` entry.
- **When documentation and code disagree, the code wins**, and the documentation is fixed in the same change.

## Read before changing code

The durable explanations live in `docs/` ([docs/README.md](docs/README.md) is the index); these four
are part of this guide and are read with it:

- [docs/architecture.md](docs/architecture.md): the layers, where each lives, and the rules between them
- [docs/gotchas.md](docs/gotchas.md): what the engine, the toolkit and the platforms did, and what the code does about it
- [docs/conventions.md](docs/conventions.md): how code is written here, null annotations included
- [docs/testing.md](docs/testing.md): the build's checks, the test harness and every capture action

@docs/architecture.md
@docs/gotchas.md
@docs/conventions.md
@docs/testing.md

Releasing is [docs/release.md](docs/release.md); building and packaging is
[docs/building-and-packaging.md](docs/building-and-packaging.md).
