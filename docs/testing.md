# Testing

- **`./mvnw verify`** runs Spotless (Palantir), NullAway, every test and the coverage floor (0.90 of
  lines and of methods for the bundle, PLAT-12). `./mvnw spotless:apply` fixes the formatting.
- **One test:** `./mvnw test -Dtest=CommandLineTest -Djacoco.skip=true`.
- **The pure suite alone**, without the tests that start the toolkit: `./mvnw test -DexcludedGroups=fx
  -Djacoco.skip=true`.
- **Window tests** run on JavaFX's own headless platform through `@FxTest` (`@ExtendWith(FxToolkit.class)` and the `fx` tag, QUAL-06; `FxTestTagTest` fails on a toolkit test without it):
  `Fx.call`/`Fx.run` hand the FX thread work and wait, `Fx.pulse()` waits a frame, `Fx.waitUntil`
  looks once a pulse and never sleeps, and `WindowFixture.open(dir, engine)` is the real `MainWindow`
  on a `FakeEngine`, whose `action(...)` runs any capture action below. How that harness came to be
  set up as it is (the properties surefire sets first, the loopback ports, macOS's `_exit`) is in
  [gotchas.md](gotchas.md).
- **Accessible names** (ACC-01): `AccessibleNamesTest` opens the main window's views and tabs, the side
  windows and the dialogs through capture actions and fails on any reachable control with no name, or
  any row that reads as nothing. A new window or dialog belongs in its list of states.
- **Threads** (PERF-04, `ThreadsTest`): read off the sources, every thread is named and every
  platform thread a daemon, every executor built with a factory.
- **An FX-thread stall** is found with `-Dtorrenta.fxSampler=<ms>` (or `TORRENTA_FX_SAMPLER=<ms>`,
  for a packaged launcher): the FX thread's stack goes to the Debug Log once per stall longer than
  that (PERF-20).
- **The README's screenshots** (DOCS-18): `scripts/screenshots.sh` runs `ScreenshotsFxTest`, which
  renders the real window on a `FakeEngine` of well-known free torrents at 2x in Editora Light and
  Dark into `docs/images/screenshot-{light,dark}.png`. It runs only when asked
  (`-Dtorrenta.shots=<folder>`); retake them after a change the window shows.
- **Javadoc sits on its member** (DOCS-15, `StackedJavadocTest`): no doc comment above another.
- **Every process Torrenta starts goes through `os.ShellPath.prepare`** (CLI-10, `ShellPathTest`):
  the login shell's `PATH` off Windows, and a bare command resolved through it.
- **No test sleeps** (QUAL-07, `NoSleepTest`): what a test owns it waits on with a latch; what it
  cannot hook it waits for through `com.torrenta.Await`: `until` (a condition, bounded, failing with
  what it waited for), `holds` (a condition looked at all through a window: the shape of "nothing
  happens") and `look` (the pause between two looks of a loop that acts between them, such as
  dialling a peer again). A stand-in that is slow on purpose waits on a latch nobody opens.
- **Every command runs** (QUAL-11, `CommandSweepFxTest`): the whole registry, Settings rows
  included, run in a real headless window from Transfers with a torrent chosen; a command that
  reaches outside the test (a native file chooser, the file manager, a player, quitting) is left out
  by id, and the list is held to the registry.
- **Every setting survives a restart** (QUAL-13, `SettingsRoundTripFxTest`): every switch, choice and
  number on every Settings page changed, the settings written, and a Settings window on
  `Fx.loadedSettings` (the file as a start reads it; `quietSettings` writes its quiet values first)
  shows each as it was left.
- **The engine's own tests** (`LibtorrentEngineTest`) start real libtorrent sessions on loopback;
  `engine-soak.yml` runs them in eight shards to find or rule out a flake.
- **A UI change is checked by driving it**, with the capture hook, not by reasoning about it.

## The capture hook

`scripts/dev-run.sh -Dtorrenta.capture=/tmp/shot.png -- "magnet:?…"` (or
`TORRENTA_CAPTURE=/tmp/shot.png ./mvnw javafx:run`) renders the real window, writes a PNG, prints
`capture:` lines (title, focus, engine, status bar) and exits. Use a scratch `--config-dir` with
`os.handler=false` in its settings, so the run does not register itself as the desktop's handler.

`-Dtorrenta.captureAction=` runs
window actions first: `select-all`, `palette`, `palette:<query>`, or a command id such as
`torrent.pauseResume` (the ids of before KBD-02, `pause-resume`, still read: `store.CommandRenames`), `menu:<File|Torrent|View|Help>` or `context-menu` or `peer-menu` (the Peers tab's; `peer-ban` presses Ban Peer on the first peer) (opens that menu; the PNG is
then of the popup and `menu=` lines list its items, `[icon]` after those with a glyph, `{chord}` after those with a chord, a
submenu's items indented under it; `menu:Torrent>Queue` opens the submenu itself, from the
keyboard), `toggle-simple` (Simple mode; every capture prints a `simple=` line: in force, `saved=`,
`session=` for `--simple`, sidebar, strip, the detail tabs, the toolbar's buttons, the palette's
count), `set-location[:<folder>]` (the Set Location dialog, the folder typed in; a
`location-hint=` line has its free-space sentence),
`view:<transfers|search|rss>` (shows that view; a `view=` line names it and where the focus
landed, `view-strip=` reads the strip with the showing one starred), `focus-key:<MOD+…+KEY>`
(a key pressed where the focus is, through the scene's filters: `focus-key:CTRL+TAB`),
`add-tags:<text>` to type into its tags field (`~` a space, `;` a comma; an `add-tags=` line has the
text, lit chips and suggestions), `dialog-add` to press Add on an open Add dialog (`dialog-press:now|wait|paused`
for the others, `dialog-key:<KeyCode>` for a key in its file tree, `content-skip` for its content
card's Skip these files; after any action a `content-check=` line has the card's severity and lines), `choose-files` for the
selected torrent, `select-first`, `select-rows:<i>+<j>…`, `sort:<column id>[:desc]` (a `table=` line
after every shot has the sort, the shown rows in order with `*` on the selected ones, and the focused
one), `message-log` / `message-log:<query>` (the status bar's history card; its visible
lines are printed), `report-problem` (Help → Report a Problem; the PNG is of it, and after the shot a
`report=` line has what was replaced, whether it fits the link, and `report-line=`s its first 60 lines), `debug-log-find:<query>` (the Debug Log's find bar opened and the query typed, `~` a space; the
search lands after the typing pause, so add `wait:600,debug-log-find-state` for a `debug-log-find=`
line with the count and the selected match), `config-export:<zip>` and `config-import:<zip>` (File → Export and Import Configuration past their choosers; the import applies at the next start, so a second run of the same `--config-dir` prints `imported N configuration files` on stderr), `debug-log-menu` (the Debug Log's right-click menu, `menu=` lines), `log-filter:<words>` (the Event Log window's filter; the
`log-window=` line has `shown=`), `detail-log-filter:<words>` (the Log tab's; the shot shows it),
`debug-log` (the Debug Log window; `-Dtorrenta.captureLogProbe=true` pushes a warning and an
uncaught exception through the real path before the shot and prints what the log caught, then
`uncaught-echo=`, the status bar's echo of it),
`detail:<tab>` to show the detail pane on a tab (`detail:overview` prints `overview-header=`,
`overview-diagnosis=`, `overview-pieces=`, `overview-graph=`, `overview-facts=`, `overview-command=` after the shot;
every capture prints `status-bar=`), `remedy` / `remedy:<NAME>` to press the diagnosis card's first remedy or a named one (`SKIP_FILE`
…), waiting for a card that offers it (prints `remedy-pressed=`),
`create-publish:<name>` (the Create dialog's Publish as updatable ticked, the key's name typed;
then `create-run:<path>`, and a `create-publish=` line has the name, the link and what publishing
said), `remove-data-confirmed` (Remove with files on the selection, answered yes; run with
`XDG_DATA_HOME` pointed at a scratch folder, or the files land in your own trash),
`export-to:<folder>` for Export .torrent past its native chooser, `save-view:<name>` (Save Filter as View on the omnibox's query, `~` for a space), `pick-view:<n>` (the n-th saved view), `remove-confirmed` (Remove on the selection, its question answered yes) and `undo-after:<ms>` (Shortcut+Z that much later; an `undo=` line first), `rename:<name>` (`~` for a
space) to fill and confirm the Rename dialog, `files-rename:<row>:<name>` for a Files-tab row, `files-priority:<row>:<IGNORE|LOW|NORMAL|HIGH>` to
set one as its cell does,
`web-seeds-add:<urls>` (`~` between URLs) and `web-seed-remove:<row>` for the Trackers tab's web
seeds (a `web-seeds=` line, with `editable=`, while that tab shows),
`files-stream:<row>` for Stream in Player on that visible row (back to the tab that showed
before, so `detail:overview,files-stream:2` shows the strip's `N in the read-ahead`; a stand-in
player in `stream.player` is a script that curls its one argument),
`files-menu[:<row>]` for the Files tab's context menu on that visible row (it waits for the
rows, which arrive with the first detail poll; on the Files tab a `file=` line per row shown
names its `FileKind`, the glyph's rule by extension), `welcome-clipboard:<text>` (the welcome's
clipboard card as it would read with that text, the real clipboard untouched; a `welcome=` line
is printed), `search` / `search:<query>` / `search-keys:<KEY+KEY>` / `search-clear` (Clear Search Results, once the search has ended) /
`search-filter:<terms>` (`~` for a space; typed into the results filter once the search has ended,
then the `search-filter=` and `search-row=` lines are printed again)
for the Search tab (the keys go where the focus is, once the search has ended, `SLASH` typed too; a stand-in server is
`java scripts/torznab-stub.java 9696 <search.xml> [caps.xml]`), `stats` for the Statistics window
(the PNG is of it; `stats=` and `stats-graph=` lines after the shot), `detail:speed` for the Speed
tab (a `speed-tab=` line), `window:<w>x<h>+<x>+<y>` / `window:maximize` to move the main window
(a `window=` line after every shot has its bounds, what is saved and whether the list's
horizontal scrollbar shows; an `about=` line has the About panel's bounds beside the window's while
it is open; a `statusbar-fit=` line has each status-bar entry as width/needed),
or `settings` / `settings:<query>` /
`settings-page:<category>` to open the Settings window (the PNG is then of it) and print the
visible rows and a `settings-search=` line (query, page), `settings-key:<KeyCode>` for a key in it,
`import-from:<folder>` (the Import dialog on that folder, `~` for a space; `import=` and
`import-note=` lines) and `import-confirm` (Import, once the rows are in),
`settings-close`, `settings-keymap:<cua|emacs|intellij|vscode|sublime>` (the Keyboard page's keymap, picked), `settings-sync-switch:<on|off>`, `settings-sync-url:<url>` (typed, then Enter) and
`settings-sync-create:<name>` (Create on GitHub, OK pressed) for the Sync page (a `sync=` line: switch,
connected, what is enabled, URL, status), `settings-layout:<left|right|hidden>/<bottom|right|hidden>` to choose the sidebar's
and the detail pane's places on the General page (a `layout=` line after every action); the palette's ranking, the
open dialog's title and the log window's state are printed, and when a dialog is open the PNG is
of the dialog.
