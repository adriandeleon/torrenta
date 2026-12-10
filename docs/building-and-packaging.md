# Building and packaging

## What you need

- **A JDK 25 or newer** (PLAT-01, Pauta 6.2.0); the enforcer refuses anything older. CI, the release and
  the runtime the installers carry are 25, since the native image is cut from the JDK that builds it.
  On 26 and up the profile `formatter-needs-jdk25` skips the format check with a warning: Palantir's
  formatter does not run there, so `./mvnw spotless:apply` wants a 25.
- **Maven** through the wrapper, `./mvnw`, run from the project root.
- Nothing else for a build: libtorrent comes as libtorrent4j's jars, its native library included.

## Building and running

- **`./mvnw verify`**: compile, NullAway, Spotless's check, the tests, the coverage floor
  ([testing.md](testing.md)). `./mvnw spotless:apply` fixes the formatting.
- **`./mvnw javafx:run`** runs the window. Its options are fixed in the pom, so a run that needs a
  `-D` of its own goes through **`scripts/dev-run.sh -Dfoo=bar -- <app args>`**, which builds the module
  path itself (arguments before `--` go to the JVM, after it to the app).
- **Headless:** `scripts/dev-run.sh -- --headless` (stdout is the log, SIGTERM stops it;
  the website's [Headless](https://torrenta-project.dev/docs/headless/) page).
- `dev-run.sh` compiles with `mvn compile`, which can say "Nothing to compile" after an edit and run
  stale classes; delete the `.class` (or `target/classes`) when a capture does not show your change.

## The native app image

**`./mvnw clean -Pdist -DskipTests package`** makes `target/dist/Torrenta` (`Torrenta.app` on macOS):
jlink cuts a runtime from the JDK with the app's modules, and jpackage wraps it with two launchers,
`torrenta` (the window) and `torrenta-nox` (headless). `clean` is required: jlink's input is built
from `target/classes`, and an incremental compile can leave it inconsistent.

Add **`-Dskip.installers=false`** for this platform's installers (`target/installers/`): `.dmg` on
macOS, `.msi` on Windows, `.deb`, `.rpm`, a `.tar.gz` of the image and an `.AppImage`
(`scripts/build-appimage.sh`, its `appimagetool` and runtime pinned by SHA-256; `TORRENTA_APPDIR_ONLY=1`
stops at the AppDir without fetching them) on Linux. `scripts/build-installers.sh` wraps the image
that was already built, so the image that was smoke-tested is the one that ships; jpackage cannot
cross-build, so each platform makes its own.

What the image carries, and why it is laid out so:

- **libtorrent's native library sits beside the image, not in it.** The per-OS jar is resources only
  and a resource in a named module is encapsulated, so `-Pdist` unpacks `lib/<arch>/libtorrent4j.*`
  as app content and the launcher points `-Dlibtorrent4j.jni.path` at it
  ([gotchas.md](gotchas.md)).
- **A start-up cache** (REL-10): after jpackage, `scripts/aot-train.sh` launches the image once
  (its own runtime, the launcher's options read from `Torrenta.cfg`, a fresh config folder, quitting
  after the first frame) with `-XX:AOTCacheOutput`, and the launcher loads `$APPDIR/torrenta.aot`
  with `-XX:AOTCache`; a missing or stale cache only means an uncached start. Measured on Linux: the
  first frame at 2.3 s rather than 4.4 s (`scripts/measure-startup.sh`). `-Dskip.aot=true` skips it;
  the release sets `TORRENTA_REQUIRE_AOT=1` so a release cannot ship without it. A run that leaves
  no cache is tried once more on a fresh folder, with `-Xlog:aot` in its log: the 0.5.1 release's
  Windows leg once ended with exit 127 and nothing written, after the training JVM's last lines and
  before anything from the second JVM the JDK starts at exit to assemble the cache (JEP 514).
- **Precompiled stylesheets** (PERF-17): `-Pdist` runs `ui.StyleCompiler` at `process-classes`, which
  writes a `.bss` beside each `.css` under `com/torrenta/styles/` before jlink takes the classes; the
  app loads the `.bss` at 100 % zoom and scales the `.css` at any other. A plain `./mvnw verify` makes
  none, so the tests run on the `.css`.
  `StyleCompiler` reads each `.bss` back and refuses one that lost a value's converter, deleting it:
  JavaFX 27 writes a duration (`400ms`) that its own reader cannot name, which the packaged app logged
  as "could not deserialize javafx.css.converter.DurationConverter" at every start. A duration goes in
  code (`Tooltips.DELAY`), never in a stylesheet.
- **Start-up time** (PERF-19): `scripts/measure-startup.sh [launcher] [runs]` starts the image
  several times on fresh config folders and prints the median of each phase mark (`main`,
  `prepared`, `window`, `first-paint`). A change to the start-up path quotes it in its pull request.
  Not `dev-run.sh`: it execs the JVM after its Maven compile, so the process the marks count from
  began with the build.
- **`NOTICE` and `LICENSE`** ride in the application jar's `META-INF` (REPO-04).
- **macOS:** `scripts/add-mac-types.sh` adds the document and `magnet:` types to `Info.plist`, which
  jpackage cannot declare for an app image, and `scripts/fix-mac-bundle-version.sh` the bundle
  version; both re-sign. Signing and notarization are in [release.md](release.md).
- **Linux:** the desktop entry and AppStream metadata are in `packaging/linux/`; the packages are
  signed by `scripts/sign-linux-packages.sh`.

Only three targets have a native library to ship: linux-x64, macos-arm64 and windows-x64.
