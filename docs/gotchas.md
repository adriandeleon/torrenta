# Things that will bite you

What the engine, the toolkit and the platforms did that nobody would guess, each with what the
code does about it. Read the entries for the part you are about to change before changing it.

- **libtorrent4j does not unpack its native library.** Its JNI class's static initialiser
  `System.load`s `-Dlibtorrent4j.jni.path`, else `System.loadLibrary("torrent4j")`. The per-OS jar
  is resources only: `lib/<arch>/libtorrent4j.{so,dylib,dll}`. `NativeLibrary.ensureAvailable()`
  copies it out and sets the property, and **must run before any `org.libtorrent4j` class that
  touches native code is loaded** — `LibtorrentEngine.start()` is the only entry point for that
  reason. The failure otherwise is a `LinkageError` whose message is a link to the project page;
  the cause has the real reason.
- **No static field in the engine package may touch a libtorrent4j constant.** `TorrentHandle.QUERY_*`
  and friends are SWIG objects; a `static final` built from one runs at class load, before the
  native is unpacked, and the JNI class then fails to initialise for the life of the JVM
  (`NoClassDefFoundError: Could not initialize class ... libtorrent_jni` in every later test). Use a
  nested holder class (`StatusQuery`) or compute inside the method.
- **`System.load` needs an absolute path.** A relative `-Dtorrenta.nativeDir` produced "Expecting
  an absolute path of the library"; `NativeLibrary` absolutises.
- **The per-OS jar cannot be `requires`d.** Its automatic module name depends on the OS
  (`libtorrent4j.linux` …), so `module-info` names only the core. It has to reach the path by other
  means: `ALL-MODULE-PATH` in `dev-run.sh`, the classpath under the javafx plugin, `addModules`
  in a future jlink. The resource is found through `ClassLoader.getResourceAsStream`, which works
  for both because automatic modules open every package.
- **`TorrentHandle.status()` leaves the name out.** Ask with `status(TorrentHandle.QUERY_NAME)`,
  or every magnet shows as its hash.
- **The poll's snapshot is one session round trip, not one per torrent.** `status()` is a
  `sync_call` to the network thread (measured ~10 µs each, so ~50 ms of engine lock a second at
  5,000 torrents); `torrents()` keeps a `torrent_status_vector` with each handle's status, rebuilt
  when the handles change, and `refresh_torrent_status` fills it in one call. Its elements point
  into the vector, which is a field and fenced. The flags are read once as bits
  (`torrent_flags_t.to_int()`, the `Flags.*_BIT` holders): every `has(flags, X)` made a SWIG
  object with a finalizer. A torrent's sorted tracker hosts are `hostLists`, dropped where
  `trackerHosts` is written. Each file's content keys (`fileKeys`: the v2 root and the v1 key,
  which hashes every piece through JNI) are computed once per torrent, and the file-completed
  alerts, which libtorrent posts for every whole file as it loads a torrent, index the torrent
  once after they settle (`indexContentLater`, 500 ms, on the flusher under the monitor), not
  once per file. `detach` waits for its resume data outside the monitor, as the DHT calls do.
- **The table sorts with the rows' own comparators, never the table's.** JavaFX's
  `TableColumnComparator` compares two rows by calling each sort column's cell value factory,
  and the tick's one re-sort runs it O(n log n) times: measured 10–17 ms a tick sorted by Name
  at 5,000 rows, 2–4 ms otherwise. The `SortedList`'s comparator is a mapping of the table's
  (`rowComparator` over `rowComparators`, one per column, reading the snapshot straight), so the
  default sort policy, which wants the two bound as equals and reverts a header click otherwise,
  is replaced by one that says yes. A new column registers its comparator where it is built.
- **The UI saves settings with `Settings.saveLater()`, on its own thread** (`settings-write`, one
  save for a burst, Pauta PERF-01); `saveQuietly()` and `save()` stay synchronous for the session,
  the web API and headless. Whatever reads the file, or deletes its folder, after a `saveLater` calls
  `flush()` first (`App.stop`, the headless hook, `WindowFixture.close`, `Fx.closeAll` for every
  `quietSettings`, `SettingsFixture.saved`): a late write into a test's `@TempDir` failed its
  cleanup on CI. A file that will not decode, settings or a JSON store, is copied to
  `<name>.corrupt.bak` (`store.ConfigBackup`) and the defaults load: a malformed `\u` escape used to
  stop the start.
- **macOS's own Quit is Glass's quit action, caught by `ui.MacQuit`** (Editora's `MacOpenFiles`):
  JavaFX turns it into a close request, which close-to-tray hid. It needs
  `--add-exports javafx.graphics/com.sun.glass.ui=com.torrenta` in the compile, `javafx:run`,
  `dev-run.sh` and the launcher's options; the handler forwards every other Glass event
  (`MacQuitTest` fails if JavaFX adds one). `ui.MacAppMenu` also needs
  `com.sun.glass.ui.mac` *opened*, a package only macOS's JavaFX has: the pom's `glass.mac.option`
  is that `--add-opens` in the `os-mac` profile and a harmless property elsewhere (an option naming
  a package that is not there warns at every start), and `dev-run.sh` adds it on a Mac.
- **A settings key read every second is a map of its own.** `shareOverrides`, `unsafePending`
  and `savedViews` are rebuilt by `rebuildTorrentMarks` on a write of their keys (`isMarkKey`),
  never scanned per poll or per tick; the sidebar parses the saved views once per change and
  once a minute (`sidebarViews`, for the terms that read the clock).
- **Resume data is asynchronous.** `saveResumeData(flags)` is a request; the answer is a
  `save_resume_data_alert` (or `..._failed_alert`, which is also the normal reply to an
  only-if-modified request that found nothing modified) on libtorrent4j's alert thread. That is
  where the store gets written. `stop()` counts outstanding requests and waits, bounded to 5 s, so
  the last state lands before the session goes. A request answered before the torrent's resume
  check is done comes back with no pieces at all, so a torrent added from the store (a start, an
  import, an undo) is never asked on its add: a paused one, never modified again, kept that empty
  blob, and the next start found files without resume data and wanted a full check, which a paused
  torrent never runs, so it sat in Checking (one import in thirty on Linux, more on Windows).
  Nor on the finished alert libtorrent posts for a seed once its resume data is checked, when the
  blob held every piece (`restoredWhole`, `savesOnFinish`): that rewrote every seed at every
  start. The periodic only-if-modified flush asks a twelfth of the torrents every ten seconds
  (`inFlushSlice`), not all at once; `stop()` still asks all. `alert_queue_size` is 20,000
  (libtorrent's default is 2,000, and libtorrent4j subscribes to every category but the logs): a
  full queue drops alerts silently, a dropped resume answer holds `stop()` its full 5 s, so
  `alerts_dropped_alert` is a WARNING, once a minute.
  **The alert mask is the engine's, applied after `start()`**: libtorrent4j's `start` writes its own
  (every category but the logs) over the pack's, so `alertMask()` goes in with an `applySettings`
  right after it, leaving out the four categories that post an alert per 16 KiB block
  (`block_progress`, `upload`, `incoming_request`, and the logs), which the listener never read.
  Measured on a 256 MiB loopback download: 32,768 block alerts a side against a thousand of
  everything else, 120 ms of the alert threads' CPU per 256 MiB, a tenth of the process's. A new
  alert kind the listener reads must be in a category the mask keeps.
- **The add alert's params are enough to bring a magnet back.** `add_torrent_alert.params()` written
  as resume data holds the hashes, name, trackers and save path, so a magnet survives a crash before
  its metadata arrives; the real resume data replaces the blob later.
- **The id is `getInfoHashes().getBest().toHex()`**, not `infoHash()`: a v2-only torrent has an
  all-zero v1 hash, and two of them would collide.
- **Alerts arrive on their own thread; tests `await`, bounded, never sleep-and-hope.**
- **The menu bar in the title bar is `StageStyle.EXTENDED`** (`ui.ExtendedWindow`, Editora's, with
  JavaFX 27's `HeaderBar`), never `UNDECORATED`: the platform keeps its buttons, drag, double-click
  and edge resize. `initStyle` throws once a stage has been shown, so `MainWindow`'s constructor
  reads `ui.extendedWindow` first (on by default, WIN-03; off falls back to a decorated window) and the setting applies on restart; the top of the window asks
  `stage.getStyle()`, never the setting, so the two cannot disagree. The menu bar is
  `HeaderDragType.NONE` (a header drags by default, and a menu that drags cannot open) and the title
  `DRAGGABLE_SUBTREE` (`DRAGGABLE` misses the label's text node). The buttons' style (and, on Windows
  and macOS, every decorated window's frame) follows the scene's colour scheme, which is the
  desktop's unless told: `WindowColorScheme` tells every window the theme's as it opens and
  `Theme.apply()` again on a switch; an unfocused window's glyphs are `#777` in both styles. macOS is gated out in
  `supportedOn` (the menu belongs to the system bar there) and the row is disabled, not hidden.
- **The interface font is Inter, bundled, loaded before any stylesheet** (`Fonts.load()` in
  `App.start`), and attached per scene (`Fonts.installUiFont`) and per dialog pane
  (`DialogPanes.styled`, which also puts app.css on the dialog's own scene, WIN-04, and fixes the button order: Cancel before every action on every OS,
  WIN-11; `DialogPanesTest` counts the dialogs and the calls per file), never in app.css: every
  window and dialog is its own scene, and a scene sheet survives a theme switch. A new Stage or
  Dialog without the call shows the system face.
- **A dialog's window grows to its content, never the other way.** Each dialog `Stage` opens at a
  size chosen for its usual content and calls `DialogFit.install(stage)` after `setScene`: on
  showing and after every layout pulse the window grows to the root's `minHeight` at its width
  (the screen's height at most) and its `minHeight` follows, so a longer sentence, a card that
  appears or another language cannot push the footer out (the Limits dialog's did). A new dialog
  stage needs the call. JavaFX `Dialog`s and `Alert`s size themselves. Every capture prints a
  `dialog-fit=` line per window showing besides the main one: the scene's height, how far down its
  lowest button reaches (a `ScrollPane`'s content not counted) and `fits=`.
- **Nothing in the chrome may be focus-traversable** (Termina's rule holds here). The filter box
  took initial focus on a fresh launch because the table is hidden until the first torrent, so it
  was the first traversable node. It is `setFocusTraversable(false)`; Ctrl+K (and Ctrl+F) reach it.
- **Space and Delete are handled on the table, never as scene accelerators.** An accelerator fires
  on any unconsumed key press, and a text field does not consume Space — so a space typed into the
  filter would pause the selection. `Command.hint` carries the key's name for the menus: a menu
  bar row's chord cell, a right-click row's accelerator as a `HintCombination` (drawn in the
  accelerator column, never matching a key, equal only to itself: KeyCombination's own equality
  compares modifiers alone). A `SeparatorMenuItem` is a `CustomMenuItem` too: a sweep of rows that
  looks for `CustomMenuItem`s has to leave separators out first.
- **"Paused" means paused by a person.** libtorrent's queue pauses auto-managed torrents too;
  `Torrent.paused` is `PAUSED && !AUTO_MANAGED`, and `pause()` clears `AUTO_MANAGED` first so the
  queue does not resume what the user stopped.
- **A hybrid torrent has padding files.** `TorrentBuilder` makes v1+v2 torrents whose file list
  interleaves `.pad/NNN` entries; `inspect` leaves them out but keeps the torrent's own indices, so
  a test that wants "file 1" must read the index off the preview. `totalSize()` counts padding;
  the preview sums the real files.
- **`add_torrent` checks the files at once, paused or not, and a `force_recheck` issued during that
  check is dropped.** So the content layout is never renames through the handle after the add: it
  is `renamed_files` in the add parameters (`FileRenames.layout`), which the add's own check
  already looks under. Needs the file list: a magnet added before its metadata keeps its own.
- **libtorrent 2.1.0-39 keeps file renames badly, so the engine keeps them itself.** Measured: a
  `rename_file` through the handle renames on disk and a recheck in the same session finds the
  file, but `torrent_file()` keeps showing the old name, and the resume data writes the new one
  relative to the root folder while reading it back relative to the save path, so a restart lost
  the file (33 %, re-downloading). `TorrentStorage.renamed` (the `.storage` sidecar) holds every
  renamed file's full path; `restoreNames` puts them all back before the add, `detail()` shows
  them, and the `.part` suffix goes on and off the recorded name (`onDisk`), never the original.
  A file renamed back (its suffix off, its own name given back) is still a rename to libtorrent,
  written root-relative, while the sidecar no longer lists it: `restoreNames` puts back every
  index the resume data names too, or 0.4.0 re-downloaded every finished multi-file torrent at
  restart. A record left saying suffixed over a whole plain file (`suffixCameOff`) is corrected
  and the pieces cleared so the add checks. `Engine.renamePath` does a file or a folder (`FileRenames.plan`/`problem`, tested); the
  `file_renamed_alert` handler removes the folders a rename emptied, never the save path. A
  name given back as the original is no longer a rename, and an empty record drops the sidecar.
  Transmission renames through `torrent-rename-path` (checked by the same `FileRenames.problem`
  first), so the Files tab's Rename is on both engines; the layout on add is
  `Capability.CONTENT_LAYOUT`, libtorrent's only, and the hidden choice falls back to the torrent's own.
- **Test compilation patches the module**, so a test that needs a JDK module the main code does
  not (`jdk.httpserver`, for the fetch test's local server) gets `--add-modules` and `--add-reads`
  in the compiler plugin's test execution. At run time the tests are on the classpath.
- **The detail pane is polled only for the one selected torrent**, on the poll thread, with the
  pieces bitfield (`QUERY_PIECES`): a status copy per piece, which is why it is not fetched for
  every row. `detailId`, `detailWanted` and `detailParts` are volatile hand-offs from the FX
  thread. Only the showing tab's parts are read (`TorrentDetail.Part`, `ui.DetailParts`: the
  Overview needs files, peers and trackers too, for `Diagnosis` and the map's skipped pieces); a
  list of a part not read is empty and the pane keeps what it showed (`TorrentDetail.has`). A tab
  switch refreshes at once. `LibtorrentEngine` keeps the shown torrent's file layout (paths,
  sizes, piece ranges) and reads only progress and priorities per tick; `PeerRows` and `FileRows`
  update in place, touching only what changed.
- **libtorrent 2.1 keeps trackers, comment, creator and web seeds outside `torrent_info`.** A
  `.torrent` is read with `load_torrent_parsed` (via `BDecodeNode.bdecode`), which fills them into
  the add parameters; `new TorrentInfo(bytes)` reads the info dictionary alone and the torrent is
  added **without its trackers**, silently. The Add dialog shows comment and creator from the
  preview; General cannot read them back (the handle has no accessor), and `AnnounceInfohash` has
  no scrape counts.
- **Web seeds live in the resume data once added**, so a seed removed from a `.torrent`'s
  `url-list` stays removed across a restart. `addUrlSeed`/`removeUrlSeed` are posted to the
  network thread (read them back with `await`), and the engine asks for resume data right after,
  queued behind the change. A batch with one non-web-seed is refused whole. Transmission lists
  `webseeds` but its `torrent-set` cannot change them, hence the capability.
- **Durations from libtorrent4j are milliseconds** (`activeDuration`, `seedingDuration`,
  `nextAnnounce`), **and so are its times** (`addedTime`, `completedTime` go through
  `time2millis`); the engine divides, the records promise seconds. The Added and Completed columns
  and the omnibox's `added<` read years in the tens of thousands until that was caught.
  `TorrentStatus.numPieces()` is how many pieces it *has*; the total is `TorrentInfo.numPieces()`.
- **A duration in a stylesheet does not survive the `.bss`.** JavaFX 27's `Stylesheet.convertToBinary`
  writes `javafx.css.converter.DurationConverter` for a value such as `-fx-show-delay: 400ms`, and
  `StyleConverter.getInstance`, which names every other converter, does not name that one: the packaged
  app logged "could not deserialize" at every start (the property's own metadata still converted the
  value). `StyleCompiler` refuses such a sheet; put the duration in code.
- **A CSS syntax error drops the rest of the sheet without a word to the user.** JavaFX logs one
  `CssParser` WARNING ("Expected RBRACE at [line,col]") and ignores every rule after it; a missing
  `}` in app.css hid the speed graphs', the Statistics window's and the RSS glyph's styles for a
  while. Any capture's stderr shows the warning: grep it after touching a stylesheet.
- **The detail pane is the redesign's inspector** (`ui.DetailPane`): a header (state disc, name,
  `OverviewText.subtitle`, Pause/Reannounce/Open folder/··· run the window's commands by id, so the
  chords shown are the commands' own), then Overview, Files, Peers, Trackers, Log, Speed. General
  and Pieces were folded into the Overview (a remembered `general`/`pieces` tab opens it). The
  Overview is `Diagnosis.of` (pure, first rule wins: error, queued, no peers, pieces nobody has
  with skip-that-file when they fall in one wanted file, peers choking, quiet) as an amber card,
  the bucketed `PieceStrip` (amber where a missing piece has no copy: `TorrentDetail.availability`,
  libtorrent's `piece_availability`, empty for a seed), a `Sparkline` whose window shrinks to the
  history the selection has (`Sparkline.window`), then the facts. Two columns at `WIDE` (760 px)
  and up, one below. The Log tab is the event log filtered by torrent id.
- **The status bar's right-hand group keeps its width; the message gives way.** The message (the
  echo area, WIN-01) and its Undo are at the left; the port, the leak pill and the DHT open the
  right-hand group, then the rates with a
  minute's `Sparkline` each (zero before the session's first sample: it starts idle), the
  alternative-speed pill, free space on the download folder's volume (read every ten polls on the
  poll thread, `FreeSpace.sentence(disk, -1)`), the error pill.
- **A resume-data answer can arrive after the torrent was removed.** The engine keeps the removed
  torrent's handle by id and ignores late writes about that handle; without that, the remove test
  saw the blob come back. By handle, never by id alone: libtorrent compares handles by the torrent
  they point at, so the same torrent added again writes under its own, and an id-only mark kept
  it out of the store for good (gone after a restart).
- **The image does not contain the native library; it sits beside it.** The per-OS jar is
  resources only, and a resource in a named module is encapsulated unless its package is opened,
  so `-Pdist` unpacks `lib/<arch>/libtorrent4j.*` and hands it to jpackage as app content;
  the launcher sets `-Dlibtorrent4j.jni.path=$APPDIR/../torrenta-native/...` and `NativeLibrary`
  does nothing when the property is set. `$APPDIR` is `lib/app` (Linux), `Contents/app` (macOS),
  `app` (Windows); the content directory is one level up on all three.
- **Only the core libtorrent4j jar gets a moditect descriptor** (every package exported); the
  native jars are excluded from the module path altogether.
- **Exiting while a modal dialog's nested event loop runs aborts the JVM** (`SIGSEGV` in
  `libglassgtk3` `destroy_and_delete_ctx` during `Application.terminate`). The capture hook closes
  any dialog and exits on the next pulse. `MainWindow.quit` does the same: with a nested loop
  running (the tray's Quit while the Add dialog asks) it cancels every modal window
  (`closeDialogs`, each dialog's own cancel, then any modal `Stage` hidden) and tries again every
  100 ms, up to 10 s (a native file chooser only the person can close), so `Platform.exit` runs
  outside every nested loop. `App.stop`'s `System.exit(0)` had already hidden the abort; the
  capture action `quit` (with an Add dialog open) prints `quit-nested=` and `quit=after N waits`.
- **`settings_pack` enum constants are SWIG objects**, like every other libtorrent4j constant:
  `toPack` runs only after the native has loaded. Keys are set by `swigValue()` through the pack's
  generic `setBoolean`/`setInteger`/`setString`; the typed setters cover only a few.
- **Every public engine method that reaches the session is `synchronized`, like `stop()`.**
  `SessionManager.stop()` deletes the native session; a poll, a flush or an action in flight on
  another thread then reads freed memory, which corrupted the heap and killed the JVM at quit
  (exit 139, no hs_err) every few runs. The lock makes a call in flight finish first and a later
  one find no session. The alert thread never takes it (the listener uses the alert's own handle),
  so `stop()` waiting for resume-data alerts cannot deadlock; keep it that way. The test
  `stopWaitsForACallInFlightAndRefusesTheNext` hammers the race under `MALLOC_PERTURB_`.
- **A SWIG vector element is a pointer into the vector, and the vector's finalizer frees it.**
  `torrent_handle_vector.get(i)`, `announce_entry_vector.get(i)`, `peer_info_vector.get(i)` (and
  libtorrent4j's own `SessionHandle.torrents()`, `TorrentHandle.trackers()`/`peerInfo()`, which are
  built on them) hand out proxies with `swigCMemOwn=false`; once the vector is unreachable the
  collector frees the elements under them, and the next native call on one is a use-after-free that
  killed the CI JVM inside `file_progress`. The engine therefore keeps handles only as the session's
  own copies (`find_torrent`), copies trackers and peers through their SWIG copy constructors, and
  holds every vector with `Reference.reachabilityFence` until the copies are made. Anything that
  points into a parent (`status.pieces()`, `info.files()`) is used while the parent is fenced. CI
  runs the Linux tests with `MALLOC_PERTURB_` so a slip crashes every time, not once in a hundred.
- **A handle's `torrent_info` is a raw pointer that lives as long as the torrent, and a remove
  frees it from another thread.** libtorrent4j's `torrent_file_ptr()` is `torrent_file().get()`
  (the `shared_ptr` dropped on return; `torrent_status.torrent_file_ptr()` the same), so no fence
  holds the info or any `FileStorage` read through it. The metadata's arrival is harmless
  (`get_torrent_file()` hands out nothing until the info is valid, and the valid one is never
  swapped); a `remove_torrent` is not: it is only posted, and the network thread destroys the
  torrent under whatever read is in flight. That killed macOS CI in `file_storage::file_path`
  from `indexContent` on the alert thread (PR #168's run). Every read of a handle's info therefore
  goes through `InfoReads.read` (the read side of a lock; nothing else in the engine calls
  `torrentFile()`), and every removal through `InfoReads.remove`, which marks the handle and posts
  the remove under the write side: a read in flight finishes first, none starts after. A read
  only reads; events, removals and the engine's lock come after it (a remove inside one throws).
  Where the info must outlive the read, `AddTorrentParams.setTorrentInfo` is an owning copy
  (`set_ti` is `make_shared<torrent_info>(ti)`), as `exportTorrent` and a probe's `arrived` use. An
  `add_torrent_params`' own `ti_ptr()` is safe while the params are reachable.
- **The libtorrent inside libtorrent4j 2.1.0-39 (pinned 2026-01-25) can crash on its own thread.**
  `torrent::on_piece_verified` calls `m_picker->completed_hash_job()` without checking the picker,
  and the picker can go while a piece's hash job is in flight: it is dropped when the torrent
  becomes a seed and by `handle_inconsistent_hashes`, and a `force_recheck` (which a `move_storage`
  that finds files issues by itself) leaves stale jobs behind. The completion then segfaults on
  libtorrent's network thread (`Current thread is native thread`, `libtorrent4j.so+0x41e71a`,
  `si_addr` 0) and surefire reports exit 134 with no failing test. No call of ours is on the stack,
  so no lock or fence of ours can prevent it. Upstream guarded it after the pin (ff0ebd76c5, then the
  picker generation in 63c45f16bd); no libtorrent4j release has either. It killed
  `LibtorrentEngineTest` once in about 125 CI runs (PR #65's first, 2026-10-22). When a fork dies,
  `target/surefire-reports/test-progress.log` (`TestProgress`) names the test that was running, and
  CI prints it, the crash report and the core's stacks.
- **Run-on-event is driven by `EngineEvent.Kind`, not by parsing messages.** The engine tags
  `ADDED` (never a torrent restored at start: `restoring.remove(id)` decides), `FINISHED`
  (`torrent_finished_alert`, which also fires after a check that finds every piece, but not for a
  torrent brought back complete: libtorrent posts the alert when it loads one, so `broughtBack`
  plus no payload downloaded this session keeps every seed from re-running on-finished at every
  start or import), `ERROR`
  (torrent, file and tracker errors; the tracker's is level WARNING); `SEEDING_DONE` is raised by
  the session's share-limit poll, which hands the snapshot along because a REMOVE has already taken
  the torrent out of the session. `Automation.handle` is called on the alert thread and returns at
  once; the command runs on a virtual thread with no shell (`ProcessBuilder` on the substituted
  tokens), stdin from the null device, output capped. `TorrentBuilder` makes hybrids, so the id
  (`getBest()`, the v2 hash cut to 20 bytes) is neither `%I` nor `%J`; `TorrentDetail.General`
  carries both full hashes. Notifier scripts never see the text inline: `osascript` reads
  `argv`, `toast.ps1` its parameters.
- **Watch folders are a thread of the session, not of the engine** (`engine.WatchFolders`, owned by
  `session.Session`, started in `start(engine)`, stopped with the poll, restarted by the Settings
  page through `Session.restartWatching`): one
  `WatchService` thread plus a poll every minute as the safety net, every engine call on the
  watcher's own scheduler thread. A file is read once its size has held for two looks
  (`WatchFolder.Growth`), a second apart after an event; a file that is not a torrent is renamed
  `.invalid` and said once; a file that failed to be handled is remembered and left alone until it
  changes. Tests drive `configure` + `poll()` directly, never the service's timing. The list is
  `watch-folders.json` (`store.WatchFolderStore`), this machine's, never synced.
- **Settings sync never asks git to merge** (`sync/SyncEngine`, Editora's design): the clone under
  `<configDir>/sync/repo` is reset to the remote, the live settings are three-way merged per key
  against `refs/torrenta/base` (`SyncMerge`, this machine wins), written over the tree, committed
  and pushed; the base moves only after the push, so an interrupted round is simply repeated.
  Before a round changes anything here, `SyncBackup` copies the settings, the labels and the
  search providers to `backups/sync-<time>/` (the last ten kept, never exported), with the
  settings and stores flushed first; a backup that fails applies nothing (SET-20). Rounds run at
  start, after a change and on File → Sync Settings Now (`app.syncNow`, SET-19). What
  travels is decided by `SyncKeys` (everything but `sync.*`, folders, the interface, clocks and the
  proxy password). Automatic rounds run git with no prompt of any kind (`QuietGit`); a `gh` account
  that can read an https repository is pinned in the clone's config (`SyncAccount`, adl has two).
  `Settings.setOnSaved` is how a change reaches the service; its own saves set `applying` first.
  The Sync page waits on its switch (`ui.SyncPage`): ticking it unlocks the page, and connecting is
  Enter in the URL field, leaving it, or a successful Create on GitHub (offered only while the URL
  is empty); `sync.enabled` is set only once a connect worked, so the box can be ticked and not
  connected.
  Category names and tags travel too, in `labels.properties` beside the settings (`SyncLabels`:
  `category.<lower case>=<name>`, so two spellings are one key, never two deletions), merged the same
  way against a base of their own, `refs/torrenta/labels-base`: a machine whose last sync was by a
  build without labels has a base holding a labels file it never applied, and its own lists would
  read as removals against it; no labels base is a first merge, which only adds. Names only: a
  category that arrives has no save path, one already here keeps its own, and a name removed
  elsewhere is let go of here as a deletion in Settings would (`Host.labelsApplied`, the torrents
  carrying it cleared). `LabelStore.setOnChanged` is the store's `setOnSaved`. An older build keeps
  the file (its checkout has it, and it writes only `settings.properties`), so the format stays 1.
  Each such file is a `SyncEngine.Part` (base ref, target, reader of a `RepoTree`, writer), and the
  search providers are the second: `SyncSearch`, base `refs/torrenta/search-base`. A Torznab server
  is `torznab.<url>` (name, URL, enabled, `keyNeeded` when it takes a key) in the repository's
  `search-providers.json`, **never the key** and never the Test's count; a machine that receives
  one keeps its own key for that URL, else the entry is `TorznabEndpoint.keyNeeded` (the Settings
  row says "needed here", `TorznabProvider` refuses without a request, the round's status line
  counts them) until a key is typed, and its `takesKey()` makes it send what the keyed machine
  sends meanwhile. A definition file is `definition.<id>`, its text, in `search-providers/`; one
  equal to the shipped example is left out like a default (two unchanged copies would otherwise
  out-vote an edit on the first merge), so a removal of an example writes the shipped text back
  (`DefinitionStore.remove`). An endpoints file that does not parse fails the round: read as empty
  it would remove every server everywhere. The URL is the identity, so a URL edited on one machine
  is a removal and an addition elsewhere, and the key is typed again there.
- **The session decides the speed pair; the engines only apply it.** `Session.refreshLimits()`
  runs every minute, after any settings change and when a condition changes
  (`Conditions.Source.onChange`), under a lock of its own (`start`/`stop` hold the session's, and
  `stop` waits for the poll thread). `session.SpeedMode` is the rule: `auto` (the battery's, then
  the network's, then the schedule's alternative pair, and a condition's pause apart), `next` (the
  one switch `speed.altOn`, flipped to the decision only when the decision differs from
  `speed.autoWas`, so a person's flip holds until the next change, as qBittorrent's does, and a
  boundary passed while closed is caught up at start; nothing recorded is "none", so an upgrade
  mid-schedule keeps the old behaviour), `shown` (the pill's reason). `Engine.refreshLimits(boolean)`
  puts the pair in force (libtorrent keeps it for `toPack`; `WithDownloads` shares its download
  limit among the links); the Transmission daemon keeps its own schedule and answers with its own.
  `ConditionPause` pauses what runs when a condition starts and resumes exactly those when it ends,
  held ids in `speed.conditionHeld`; unlike the leak check's pause, nothing is paused again while it
  holds. `os.SystemConditions`: UPower `OnBattery` and NetworkManager `Metered` (1 or 3) on the
  system bus with `PropertiesChanged`, `pmset -g batt` on macOS (no metered there:
  `Conditions.seesMetered`), `GetSystemPowerStatus` through FFM and Windows PowerShell 5.1's
  `NetworkCostType` every five minutes on Windows; created on a virtual thread. `Capability.SPEED_CONDITIONS`
  is libtorrent's. `-Dtorrenta.conditions=battery,metered` fixes them for a capture; the pill is
  in `status-bar=`. `speed.altOn`, `speed.autoWas` and the pause's keys are this machine's
  (`SyncKeys.LOCAL_KEYS`). Limits are KiB/s in settings and bytes/s in the pack; 0 is "none" on
  both sides.
- **libtorrent's share limits pause nothing.** `share_ratio_limit` and `seed_time_limit` only rank
  seeds for the queue (`seed_rank`); the pausing or removing is `ShareLimit.decide` in the session's
  poll (`Session.enforceShareLimits`), once a second, against `Torrent.seedingTime` (`finished_duration`, so a torrent with files
  left out counts). Active counts are `-1` for "no limit" in the pack; `0` would park every torrent.
  `active_checking` is never -1 and never 0: libtorrent starts a waiting check only at its
  once-a-second auto-manage pass, so at its default of 1 an import of torrents whose files are
  there finishes one torrent a second whatever their size (measured: 30 of 500 4 KiB torrents in
  30 s, 240 at 8); `Queue.activeChecking` is 4 by default, 1 to `MAX_CHECKING`, `queue.activeChecking`,
  `Capability.CHECKING_LIMIT` (Transmission has no such knob), and qBittorrent's
  `max_active_checking_torrents` both ways in `Preferences`.
  A torrent's own share limit is `torrent.<hash>.share` in the settings file (the `torrent.` prefix
  never syncs); its rate caps and counts are the handle's and travel in the resume data.
- **The IP filter is replaced whole, never merged**: `set_ip_filter` takes a complete
  `ip_filter`, so the controller rebuilds it from cache + local file + bans every time. A filter
  set before `start()` is applied at start, so no peer slips in while the first download runs.
  The engine keeps no copy once a session has it (40 MiB for a common list), and builds the native
  filter outside its lock (half a second for 300k ranges), setting it under the lock; a turn
  counter stops a late build from replacing a newer one. The controller parses a list file once
  per change (`Stamp`: path, size, mtime, file key; `fresh` is the rule) and keeps it packed
  (`engine.PackedRanges`, a `long` per IPv4 range), so a ban rebuilds without parsing. Dotted
  quads are read by hand (`IpRange.v4`): `InetAddress` sent `1.2.3.256` to the resolver.
- **PEX has no session switch in libtorrent**, only the per-torrent `disable_pex` flag, and there
  is no session-wide default tracker list: `applySettings` walks the handles for both, and `add`
  sets the flag and appends the trackers on their own tier. `EngineSettings.Protocol` is nested so
  the connection tests did not have to grow seven arguments.
- **A proxy with a username is a different libtorrent type** (`socks5_pw`, `http_pw`); the record
  decides with `proxyAuthenticated()`. `proxy_hostnames` is on, so lookups go through the proxy.
- **Binding needs `outgoing_interfaces` as well as `listen_interfaces`.** The listen string binds
  only the listening sockets; with `outgoing_interfaces` empty, every peer the session dials leaves
  by the system's route, so a session "bound" to a VPN interface dialled from the LAN address,
  and one bound to an interface that had gone dialled through the default route (measured:
  `aPeerIsDialledFromTheBoundAddressNotTheRoutesChoice`, `aBindingToAMissingInterfaceDialsNobody`).
  `EngineSettings.outgoingInterfaces()` is the same binding without port or brackets. Windows
  refuses a loopback-bound connection to the machine's own LAN address where Linux and macOS
  route it, so the first test asserts "never from the other address" everywhere and "from
  loopback" only off Windows. Tracker
  hostnames still resolve through the system's resolver unless a proxy is set.
- **A binding that reaches no one is said, and the same binding coming back binds again.**
  `net.InterfaceWatch` (pure: `of(bound, nics)` finds an address by comparing parsed literals,
  never resolving, and a name exactly then ignoring case; `change` is the log line; `system()`
  reads `NetworkInterface`, IPv6 compacted, zone ids dropped) runs every five seconds in the
  window's poll (`watchInterface`, where the engine has `LISTEN_DETAILS`, so never for a daemon).
  A binding down or missing turns the port entry red with the interface's name ("tun0 missing ·
  reaching no one"), said without a port: libtorrent opens nothing on an interface that is not
  there and sends no listen alert either way, so the port stays 0. The same binding going up or
  down or changing its addresses calls `Engine.rebind()`: the settings again and
  `reopen_network_sockets`, since an unchanged `listen_interfaces` is not looked at twice.
  `Connectivity.externalAddress` is libtorrent's `external_ip_alert` (its vote of what peers,
  trackers and the DHT report), said in the log when it moves and in the port's tooltip as "Peers
  see this machine as …"; libtorrent changes its mind only after many votes or about fifteen
  minutes, so a short capture never shows it. The capture's `statusbar=` line ends in `portTip=`.
- **"Exposed" needs proof, and a full-tunnel VPN is never a leak.** `LeakCheck.verdict` calls it
  Exposed only when the swarm sees the default route's address and the bound path, checked, leaves
  by another; with the bound exit unknown, a full tunnel (both exits the VPN's) would look the same,
  so it is Unknown, never a guess. The exit check (`connection.exitCheck`, off: it tells a third
  party this machine's addresses) asks `connection.exitCheckUrl` (empty means `ExitCheck.DEFAULT_URL`,
  https://api.ipify.org) twice on a virtual thread from the poll (`checkLeaks`): once with
  `HttpClient.Builder.localAddress` set to the binding (an address as written, else the
  interface's first non-link-local IPv4, else its first address), once without, no proxy, no
  redirects; only a 200 whose body is a bare address literal counts. Asked every ten minutes, and
  at once when the binding or the swarm's view moved or Check now was pressed. The verdict is
  decided every poll from the last answers; `pauseWhenExposed` pauses what runs (never a person's
  pause, never a link's curl) and resumes exactly those on Protected, Unbound or the switch off,
  holding through Halted and Unknown. `ExitCheckTest` proves the bound request's source address
  against a loopback echo server from 127.0.0.2 (Linux only: macOS has 127.0.0.1 alone). The
  capture action `leak-card` opens the card, `leak-check` presses Check now, and `statusbar=` ends
  in `leak=` and `leakCard=`; a stand-in exit server is a few lines of Python's `http.server`
  answering `client_address[0]`.
- **libtorrent 2 trusts resume data over the disk.** It keeps no file sizes in resume data, so
  another client's "complete" over a truncated file is believed, and the torrent would seed bad
  data (`aTruncatedFileComesUpShortNeverWrong` saw it hold at 100 %). The import looks first:
  `ImportPlan` compares sizes for every file whose pieces the resume data claims (an incomplete
  torrent's untouched files may be absent, its sparse ones short), and a torrent that does not
  match is adopted with `have_pieces`, `verified_pieces` and the unfinished pieces cleared and seed
  mode off, so the add checks the files as any add over existing data does: not `force_recheck`.
  The fixtures in `src/test/resources/com/torrenta/migrate/qbittorrent-5.1/` were written by a
  real qBittorrent 5.1.0 (off-screen, a profile of its own, shut down through its API so it saved
  resume data); only the save paths were rewritten, by a re-encoder that first reproduced the
  files byte for byte.
- **Engine events arrive on libtorrent4j's alert thread.** `MainWindow` hops to the FX thread
  before touching the log or the status bar; `EventLog.add` is FX-only. The j.u.l bridge takes
  the hop as a parameter so tests run it inline.
- **libtorrent's `add_torrent_params` has no category or tags** (libtorrent4j 2.1.0-39 exposes
  none), so a torrent's filing is a `<hash>.labels` sidecar beside its `.fastresume`, written on
  the caller's thread the moment it changes (never through the resume-data alert), read back in
  `restore()`, deleted by `TorrentStore.delete`. The engine holds them in a map by id for the
  snapshots. The sidebar is not focus-traversable for the same reason as the filter box.
- **The Add dialog's swarm probe is a real torrent, hidden.** `Engine.probe(source, privateToo)`
  (an `Engine.SwarmProbe`; inside the engine still a `Fetch`, kept in `fetches`) adds a magnet,
  or a `.torrent` whose file list is in from the start (`listed`), in upload mode, out of the
  queue: `handles()` skips it (so no snapshot,
  flush or settings walk sees it), its alerts are dropped (`ofAFetch`: all but its metadata, its
  add and its peers, so its check never runs the suffix and move handlers), and its add alert is
  swallowed by id (`fetchAddAlerts`) so no blob is written even if it was cancelled before the
  alert came. Its save path is an empty `torrenta-probe-*` temp folder of its own, deleted when it
  ends, so the check at the metadata never hashes a copy in the download folder. On metadata it
  writes the `.torrent` (`write_torrent_file` with the link's trackers,
  `allow_missing_piece_layer` for v2) and completes `torrent()`, but stays in the swarm to look,
  downloading nothing, until it is added or cancelled (`ended` is its own flag: the future being
  done no longer means the fetch is over). A private torrent is looked at only with `privateToo`
  (`add.probePrivate`, off: a private tracker counts the probe's announce): a magnet's leaves at
  its metadata, a `.torrent`'s never joins and hands back its own bytes. `Capability.SWARM_PREVIEW`
  gates the `.torrent` probe and the Settings row. `swarm(wanted)` is `SwarmPreview`: seeds as the
  most anyone knows (`num_complete`, which libtorrent keeps as the highest of the trackers'
  scrapes; `list_seeds`; the seeds met, by address), and with none the pieces peers were seen to
  hold, a `BitSet` gathered
  over the fetch's life from each peer's bitfield; `ui.SwarmVerdict` (pure, first rule wins) is
  the Add dialog's Swarm line, polled with the ticked files' indices. The real add goes through
  `Engine.add(request, fetch)`, which ends the fetch first (libtorrent hands back the existing
  handle for a duplicate, silently) and gives the new torrent the peers the fetch dialled, in
  `add_torrent_params.peers`. Those are recorded from `peer_connect_alert` (direction out) as they
  connect, not read at the end: once the metadata is in, the fetch is upload-only and a seed
  drops it at once. A loopback test of this has to look at progress, not at peers: the new
  torrent downloads the test payload in a moment and the two seeds part. A v1 magnet of a hybrid torrent gets a new best hash (the v2 one) when its metadata
  arrives, so the fetch is matched by either hash (`fetchOf`), never by `id()`. **A seed and an
  upload-only probe drop each other at the handshake** ("upload to upload connection"), before
  libtorrent's peer list marks the seed: a magnet's probe meets its seeds before the metadata, a
  `.torrent`'s never does, and saw no one until that disconnect was counted as a seed met
  (`onPeerDisconnected`, matched on libtorrent's own message, `UPLOAD_TO_UPLOAD`, since
  libtorrent4j exposes no error enum or category). libtorrent never serves a private torrent's
  metadata to a magnet, so the private rule is tested with a `.torrent`
  (`aPrivateTorrentIsLookedAtOnlyWhenLetIn`). A capture of the Swarm line needs a seed: a second `dev-run.sh` on its own config
  folder (fixed `connection.port`, DHT and LSD off, `add.withoutAsking=true`, the data already in
  its `download.dir`) given the `.torrent`, and the captured one given the magnet with
  `x.pe=127.0.0.1:<port>`; the `add-dialog=` line then ends in `swarm=`. A `.torrent` has no
  `x.pe`, and LSD between two instances found nothing in 40 s: give it a stand-in HTTP tracker
  that answers every announce with the seed's compact address (and `complete` for the scrape).
- **"Add now, pick files when ready"** adds with stop-after-metadata and marks
  `torrent.<hash>.pickFiles` in the settings; `MainWindow.chooseFiles(id)` opens the dialog's
  tree for a torrent in the list and clears the mark. Torrent → Choose Files… (`torrent.chooseFiles`) is
  live for one marked torrent (`Actions.canChooseFiles`); the settings are not observable, so
  setting or clearing a mark bumps `pickFilesMarks`, which also refreshes the table. The row says
  it (`StatusLine.of(…, filesToChoose)`: "Files to choose · its file list is in, waiting for
  you", or "then you choose its files" while the metadata comes) and the Overview has a card
  (`Diagnosis.Title.CHOOSE`, `Remedy.CHOOSE_FILES` runs `torrent.chooseFiles`). The stop itself is
  libtorrent's engine's: an in-memory set, so it is also `TorrentStorage.stopOnMetadata` in the
  `.storage` sidecar, read back by `restoreStorage` — a restart before the metadata came used to
  download every file.
- **libtorrent's mmap disk I/O takes the JVM's SIGSEGV handler.** Once a file of
  `mmap_file_size_cutoff` pieces (40 by default) is mapped, libtorrent installs a SIGSEGV/SIGBUS
  guard of its own in place of the JVM's (`sigaction`, no chaining); a fault that is not its own,
  such as the JVM's next safepoint poll, is reset to the default action and the process dies: exit
  139, no `hs_err` file, "Segmentation fault" from the shell, any time after a big file was
  touched, typically at a GC. `toPack` sets the cutoff to `Integer.MAX_VALUE`, so the same disk
  I/O reads with `pread` and never installs it; `aFileBigEnoughToMapIsSeededWithout…` is the
  shape that died (a 2 MiB file in 16 KiB pieces polled while a thread drives GC). The same guard
  sits under `set_piece_hashes`, which the session settings do not reach, which is why
  `Engine.create` hashes in Java (`PieceHasher`) and only lists, lays out and writes through
  `create_torrent`; libtorrent4j's `TorrentBuilder` is for tests on files under the cutoff only
  (`theJavaHasherMatchesLibtorrentsOwnBitForBit` compares the two). A cancel stops at the next
  piece. `create_torrent`'s and `file_storage`'s constants are SWIG objects (`CreateFlags`
  holder). There is no setter for the info dictionary's `source` key: it is put into the `entry`
  by hand before bencoding, which is why the hashes are read off the final bytes with `load`. A
  duplicate seed add hands back the torrent already in the list, silently.
- **An archive's password is read off its first piece, which libtorrent hands over by address.**
  On add (and on a magnet's metadata) the first volume of each wanted archive, at most eight, gets
  `set_piece_deadline(…, ALERT_WHEN_AVAILABLE)`: the piece comes first, and a `read_piece_alert`
  follows when it is in (at once, from disk, if it already is). libtorrent4j gives that alert's
  buffer only as `bufferPtr()`, so `NativeBytes` copies it with FFM inside the callback; that is a
  restricted method, which is why `com.torrenta` is in every `--enable-native-access` (javafx:run,
  the packaged launcher, dev-run.sh; the tests run as ALL-UNNAMED). A finished torrent is skipped
  only when restored at start (no reading every seed's pieces); a new one is read finished or not,
  because a small torrent can be complete before its metadata alert is even handled (measured: a
  one-piece magnet was SEEDING when the alert thread got to it). The verdicts are not stored;
  a restart of an unfinished torrent reads them again. The RAR fixtures in the test resources
  were built to the format by hand and checked with unrar (`unrar lt` calls them encrypted, `t`
  passes the plain ones); there is no RAR creator here.
- **Undo takes back Remove (its files kept), Set Location, a category and tags, limits, a file's
  priority, a queue move, a pause or a resume** (`ui.UndoStack`: the last ten, the status bar's Undo
  for ten seconds, Shortcut+Z for ten minutes, Torrent → Undo). Each is an `onTorrentsUndoable` (or,
  for the Files tab's priority, `onTorrentUndoable`) action that hands back its inverse, null when
  it changed nothing: a pause takes back only what it paused, a priority reads the old one first. A
  queue move's inverse is the whole order from before (`QueueOrder.order`, then `restore`: one
  `Engine.setQueuePosition` per place that differs, from the top down, since each shifts the ones
  in between and moving the moved ones back alone lands them wrong); a torrent force-started before
  a pause comes back queued, as a snapshot does not say it was forced. A removal goes through
  `Engine.detach`/`reattach` (`Capability.UNDO_REMOVE`, libtorrent's): detach asks for resume data
  with the disk cache flushed and waits for that torrent's own answer (`saveWaits`, bounded as
  `stop()` is), since the periodic blob can be two minutes old; reattach writes blob and sidecars
  back and adds through `addFromStore`, the path `restore()` uses, so it reads "Restored", run-on-
  added does not fire, and there is no recheck (`aDetachedTorrentComesBackAsItWasWithoutARecheck`
  changes a byte while it is out, and it stays complete). The detached torrent is held in memory
  only: the blob leaves the store at once, so a quit ends the undo rather than a crash bringing the
  torrent back. Rename is not undoable: the window cannot tell a given name from the torrent's own.
  Shortcut+Z is a scene filter that stands aside in a text field, which has an undo of its own.
- **A command typed with its argument is a palette row of its own** (`ui.OmniCommand`: `>set-category
  Films`, `>add-tag keep`, `>limit-down 500k`, `>queue top`, `>pause` …). `parse` is empty unless
  the first word is a verb, so the palette's own search is untouched; otherwise it is `Ready` or a
  `Problem` whose row says what does not read. `CommandPalette.setResolver` puts that row first.
  The targets are `Actions.targets`: every match while the omnibox holds chips, else the selection,
  counted when the row is built and acted on as counted. Nothing that Undo takes back asks
  (CONF-07): only a removal the engine cannot put back does (`OmniCommand.asks`); category, tags,
  location, limits and an undoable removal go through `onTorrentsUndoable`, so one Enter is one
  undo entry, however many torrents it touched. The capture drives it as `omnibox:>add-tag~keep,focus-key:ENTER`;
  the `sidebar=` line printed right after is a poll older than the change.
- **A remote engine is a second `Engine`, and the window hides what it lacks.** `Engine.capabilities()`
  is valid after `start()` (a daemon's depends on its RPC version); `MainWindow.applyCapabilities`
  runs in `engineReady` and sets one `BooleanProperty` per capability that the gated commands'
  `enabled` is and-ed with (`gate(id, enabled)`), so a hidden command's chord and palette entry are
  dead too, not only its menu item; every menu item is made through `menuItem(id)` and every toolbar
  button through `toolButton` so they can be found. `CapabilityRules` is the one map (command id →
  capability, page → capabilities); Settings rows carry theirs in `row(…, capability)`, dialogs get
  `applyCapabilities(caps)` before showing. Add a capability by adding the enum value, its
  `capability.*` key in six catalogues, and the places that need it; never grey out, never imitate,
  in the menus (decision 0005: a row that cannot run *now* is grayed with its reason, an engine's
  missing capability and Simple mode hide it). The palette is the exception Pauta asks for (PAL-02): it lists the whole registry,
  and a command the engine or Simple mode leaves out is a grayed row whose line says it is not
  available now.
- **The Transmission engine owns no store and pushes no settings at start.** The daemon keeps its
  torrents, resume data and labels; `applySettings` sends `sessionDiff(lastApplied, next)`, the keys
  that differ from the record it was built with (this machine's file), so a page edit sets one key
  and the daemon's port and limits are never overwritten by local defaults. Speeds are KB (1000) on
  the daemon and KiB on the pages; `kibToKb`/`kbps` convert. The poll is one `torrent-get` with
  `LIST_FIELDS` (plus `sequential_download` from RPC 18, which is the field's name; `sequentialDownload`
  is silently ignored by 4.1.0-beta.2), `format: "table"` from RPC 16 (`rows`); most polls are
  `ids: "recently-active"` with `ACTIVE_FIELDS` (no `trackers`), folded into the last list by
  `merge` (trackers kept, a quiet torrent's rates zeroed), `removed` read by numeric `id` and
  confirmed gone by hash, a torrent new to the list read whole; a full poll replaces the list at
  start, every 30 s, after any action of ours and always below RPC 5 (`fullPollDue`). Measured on
  4.1: a label set by another client does not make a torrent recently active, a stop does.
  `detail()` alone asks for `fileStats`, peers, `trackerStats` and the base64 `pieces` bitfield
  (first piece in the high bit); `files` is read once per id and kept (`FileList`, re-read on our
  rename or when the `fileStats` count or the name changes). Events are `diff(before, after,
  announced, removedByUs)`: the engine's own add and remove are announced by the action, the poll
  announces what another client did. A save path equal to this machine's default download folder
  means "the daemon's own" and is not sent (`addArguments`); the Add dialog defaults to
  `engine.downloadDir()` when `LOCAL_FILES` is missing. `sizeWhenDone` counts pieces the daemon
  already has even when unwanted, so a complete torrent with a file skipped is a seed to it.
  `TransmissionDaemonTest` starts the real daemon on free ports with `--auth` and destroys it in
  `@AfterAll`; it is `@EnabledIf` the daemon and `transmission-create` are on the PATH.
- **Profiles are machine-local secrets.** `profiles.json` is written owner-only where POSIX modes
  exist, `EngineProfile.toString()` never prints the password, `engine.*` is in `SyncKeys`'s local
  prefixes. `App.createEngine` is the one place an engine is built (the session's `EngineFactory`);
  `MainWindow.switchProfile` empties the list and asks `Session.switchTo`, which stops the poll, the
  watcher and the old engine (on a worker) and starts the next, ending in `engineReady` again; the
  session's `engineUp` stays counted down, so a rule's add during the gap sees no engine and fails
  plainly. The capture action `switch-profile:<id>` switches; a remote profile at an address
  nothing listens on fails at once with Retry.
- **"Open" means a peer from outside reached the port, and nothing less.** `engine.Connectivity`
  is kept on the alert thread from `listen_succeeded`/`listen_failed` (TCP only), `portmap`/
  `portmap_error` (either transport mapping is enough), `incoming_connection` (an address on this
  network, CGNAT included, proves nothing) and `dht_bootstrap`; a new port forgets the rest.
  Without a running torrent no peer comes, so the port reads "checking" until
  `NetworkStatus.Clock` has counted five minutes of running torrents with none, then "blocked".
  The capture prints `statusbar=` (port, dot, DHT, free space); a loopback peer cannot show "open". `Engine.connectivity()` defaults to `NONE` (the
  Transmission engine), which hides the port and the DHT; free space needs `LOCAL_FILES`.
- **A removed torrent's alert carries only the hash.** `remove()` reads the name first and raises
  the event itself; the `TORRENT_REMOVED` alert is not listened to.
- **A rebind moves every chord live, and no menu row fires one.** `applyKeybindings` rebuilds
  `commands` from `baseCommands` (`Command.rebound`: a chord the scene's own handler fires stays a
  hint, any other becomes the command's accelerator), writes each menu bar row's chord cell
  (`MenuRow.setChord`) and each right-click row's `HintCombination`, re-puts every scene accelerator
  (`sceneActions`, then every command's chord: the menu bar carries no accelerators since MENU-02,
  and a `Control`'s context menu would put its items' accelerators into the scene and fight the
  window's own), and the key filters
  (undo, saved views, Ctrl+Tab) read `matches(id, e)` live. Anything that shows a chord in words
  reads `chordText(id)`; a command left with none shows nothing (the clipboard offer is not made).
  `ui.paletteKey` from the first releases is read as `keys.palette` until the first edit drops
  it. The capture hook's `settings-keys:<id>:<chord>|<chord>;<id>:BS` presses into the rows and
  prints `keys-pressed=` with what was stored.
- **Ctrl+Tab is a scene event filter, not an accelerator**: focus traversal owns Tab, and a
  control would take it first. It is `Ctrl` on every platform (`Cmd+Tab` never reaches the window
  on macOS). `Shortcut+1/2/3` are scene accelerators beside the view commands' own chords (a
  command has one accelerator, and the menus keep showing Ctrl+Shift+F and Ctrl+R), so the detail
  pane's tabs cannot have the digits; `docs/reference/ui-redesign.md` says they need other keys. The view
  commands are `view.transfers`, `view.search` and `view.rss`, and the capture hook's `view:` names
  are `View.id()`'s short ones; the strip is built with the centre and gets its badges afterwards
  (`showChords`).
- **The omnibox is a value, `ui.Omnibox`, and the field is drawn from it.** Every keystroke goes
  `omnibox.typed(text, now)` → `setOmnibox`, which rewrites the field under a `settingFilter`
  guard, redraws the chips and re-applies the filter; the rules (a term chips on the space after
  it, Backspace on empty hands it back, `>` means a command, a magnet means an add, Enter selects
  the matches) are tested there, not in the window. Escape on the list is `Actions.escape`: the
  filter first, then the selection. The capture hook takes `omnibox:<text>` (`~` for a space, since
  the action list is trimmed), `omnibox-key:<KeyCode>` and `table-key:<KeyCode>`, and prints an
  `omnibox=` line. Ctrl+K is the omnibox's; the Search tab moved to Ctrl+Shift+F.
- **A row's state is computed, not stored**: `RowState.of(torrent, quietSeconds)` and
  `StatusLine.of(…)` are pure; `TorrentRow` keeps only the stall clock, set *before* its torrent
  property fires so every cell of a tick reads the same number. The row's `st-*` pseudo-class
  (`MainWindow.StateRow`) listens by **invalidation**: two equal snapshots fire no change event,
  and a stalled torrent's snapshots are often equal while its clock moves. State colours are
  scoped under `.state-colors` on the scene root so the setting can turn them off. The redesign
  these come from is `docs/reference/ui-redesign.md`.
- **The chrome's look is app.css over the theme, and a scene sheet always wins.** A scene
  stylesheet outranks the user-agent stylesheet whatever the selector's specificity, which is why
  app.css can restyle AtlantaFX's tables (no vertical lines, 28 px small-cap headers, faint row
  rules) with short selectors. The base size is 13 px, set in `ui-font.css` per scene like the
  family, not in the theme files. JavaFX CSS has no `text-transform` or `letter-spacing`:
  `Headers.uppercase(table)` rewrites the column titles after the columns are in place. The
  state colours have chip tints (`-torrenta-*-chip`), the selection, the sidebar's chosen row
  and the toolbar glyph colour are `ladder()` tokens on `.root`, so every theme gets them.
- **Row density swaps column layouts and must renew the cells.** Comfortable rows (two lines, the
  default) and compact rows each keep their own layout (`table.columns.comfortable`,
  `table.columns`); `applyDensity` saves the one being left and applies the other. `refresh()`
  reuses cells, and a progress cell built at the other row height kept its bar at the top of the
  row: re-setting each column's cell factory makes new ones. The Name column's value is a
  `RowView` (name, sentence, progress), not the name, so the comfortable cell redraws when its
  second line changes.
- **Every glyph is `Icons.Glyph`, a Group that knows its box**: made at the toolbar's 17 px,
  `at(Icons.MENU_SIZE)` for a menu item or a tab. `Icons.forCommand(id)` is the rule for which
  command shows which glyph; `MainWindow.menuItem(id)` applies it, so a command added to a menu
  through `command(id).menuItem()` directly would be the one item without an icon (`IconsTest`
  lists the menus' ids). macOS's system menu bar takes only `ImageView` graphics, so it shows none.
- **Rows are `TorrentRow` objects, never `Torrent` snapshots, and a tick is one update change.**
  `TorrentRows.apply` sets each row's torrent property (the cells observe it themselves), then fires
  a single update over every row it kept, which is what makes the `FilteredList` re-test and the
  `SortedList` re-sort, once each. Never an extractor on that list: it fired one change per row and
  the sorted list re-sorted everything for each (N² compares, 442 ms a tick at 5,000 rows).
- **Surefire runs on the classpath** and points `torrenta.nativeDir` into `target/`, so tests never
  write under `~/.torrenta`. `LibtorrentEngineTest` starts a real session on purpose: it is the one
  test that proves the native loads on each CI platform.
- **Window tests run on JavaFX's own headless platform, not Xvfb.** `@FxTest` (`@ExtendWith(FxToolkit.class)` and the `fx` tag, QUAL-06; `FxTestTagTest` fails on a toolkit test without it)
  starts the toolkit once per test JVM with `glass.platform=Headless` and `prism.order=sw` (in
  javafx-graphics since 25), the English catalogue, Inter and the default theme, and hides every
  window after each test. The two properties are surefire's `systemPropertyVariables`, set before
  any test class loads: making any `Node` loads `QuantumToolkit` and `PrismSettings`, which read
  them once, so a test like `IconsTest` running earlier in the fork had already chosen ES2, and on
  an NVIDIA GLX desktop the toolkit's start then crashed the fork in `libGLX_nvidia` (exit 134;
  CI's runners have no GPU). `Fx.call`/`run` hand the FX thread work and wait, bounded, rethrowing what
  it threw; `Fx.pulse()` waits a frame; `Fx.waitUntil` looks once a pulse, never sleeps.
  `Fx.quietSettings(dir)` turns off everything that reaches outside a test (the update check, the
  tray and badge on the session bus, the desktop's file-type handler). `WindowFixture.open(dir,
  engine)` is the real `MainWindow` on a test `FakeEngine` (records in a map, every action in
  `calls()`), returned once the first poll has drawn; `action(...)` runs a capture action, so the
  capture hook's whole vocabulary is a test's too. Close it with try-with-resources: it stops the
  poll and the engine as `App.stop` does.
- **A loopback test binds port 0 and waits for its seeder to listen.** The Windows flakes (a
  loopback download with no peer for two minutes, a different test each time) were a seeder
  listening on nothing: tests picked a port with a `ServerSocket(0)`, closed it, and had libtorrent
  bind the number later, which Windows can refuse in between, and the engine added its alert
  listener after starting the session, so the `listen_failed` was lost (it is added before now).
  Sessions in `LibtorrentEngineTest` use `isolated(ANY_PORT)`, which listens on `127.0.0.1` only,
  and read `listenPortForTest()`; seeders pass `awaitListening`. Never `0.0.0.0` with port 0:
  libtorrent on Windows then gives each local address its own socket and port, `listen_port()`
  names one that is not loopback's, and every dial of 127.0.0.1 is refused (measured, every run). Two more things the harness knows: libtorrent stops dialling an
  address after three failed attempts and no `connect_peer` revives it (measured; `max_failcount`
  through the session does not change it), so `awaitDownload`/`awaitFetch` clear the peer list
  (`clear_peers`) after five seconds without a peer; and a timeout prints both sides' peer logs
  (`recordPeersForTest`). To find or rule out a flake, `engine-soak.yml` runs the class in eight
  parallel shards: Actions → Engine soak from master, or push any commit to a `soak/…` branch.
- **On macOS the test JVM ends with `_exit`, because libtorrent4j's OpenSSL can abort at `exit()`.**
  libtorrent4j 2.1.0-39 links OpenSSL 3.5.5 statically, and OpenSSL registers its cleanup with
  `atexit`. About one macOS CI run in twenty, that cleanup freed a pointer that was not allocated
  and libmalloc aborted the fork *after every test had reported*: `Abort trap: 6`, no hs_err, nothing
  on stderr, and surefire's "Error occurred in starting fork" (the store tests' expected exceptions
  were only the last lines printed). macOS's crash report named it: the VM thread in `exit()` →
  `__cxa_finalize_ranges` → libtorrent4j's OpenSSL code → `___BUG_IN_CLIENT_OF_LIBMALLOC_POINTER_BEING_FREED_WAS_NOT_ALLOCATED`,
  with no libtorrent thread alive. `com.torrenta.NativeTeardownSkip` (a `LauncherSessionListener`
  in `META-INF/services`, macOS only) waits for the other shutdown hooks (JaCoCo's) once the test
  session closed and calls `_exit(0)` through FFM, so the C exit handlers never run; hence
  `--add-opens java.base/java.lang` in the argLine. The JDK starts the hooks one by one and
  `join` returns at once on a thread not yet started, so `awaitOthers` waits for each to start
  first: joining straight away cut `jacoco.exec` short (`EOFException` in the report) in eight
  of twelve shards of a 72-run macOS loop. The packaged app quits through the same `exit()`
  and has not been seen to crash there. A failing macOS job copies `java*.ips` from
  `~/Library/Logs/DiagnosticReports` into the uploaded reports and prints the crashed thread
  (`.github/scripts/ips-summary.py`); surefire drops a fork's stderr once it has said goodbye, so the
  crash report is the only witness to an exit-time crash.
- **Palantir 2.92 does not run on JDK 27** (it reads javac's `JCCompilationUnit.endPositions`, which 27
  removed). The build accepts any JDK from 25 up (PLAT-01), so on 26 and up the profile
  `formatter-needs-jdk25` skips the format check and warns at `validate`; format on a 25. CI tests and
  packages on 25 only: a `javafx:run` on 27 is a mix CI never runs (one crashed at quit, before 0.5.0).
- **A Torznab answer is parsed as a stream with entities and DTDs off** (`TorznabProvider.factory`):
  it comes from the network. `torznab:attr` is matched by local name, since not every server
  declares the namespace the same way; `peers` is seeders plus leechers, so leechers is the
  difference when none is given outright. The capture hook's `settings-search-add[:<url>]`,
  `settings-search-dialog-test:<url>` (Test pressed in the dialog) and `settings-search-test`
  (the page's Test on the first row) drive the page; a stub serving the caps fixture is enough.
  `settings-definitions-export:<zip>` is the definitions' Export to zip past its chooser
  (`DefinitionStore.exportZip`), with a `definitions-status=` line after the shot.

- **The RSS rules run on the fetch thread, under their own lock, after the merge and before the
  feed's listeners hear.** `RssService.finish` hands the articles new by identity to `runRules`
  only when the switch is on; the downloader (the session's `downloadForRule`) waits on
  `engineUp` because the feeds due at start are fetched before the engine is up, and a rule's
  failure is reported, not retried: the article is no longer new. The service stamps the feed's
  id on every article a source hands over (a stub's items had none, and the log line then had
  no feed). `markDownloaded` also marks read; the Add dialog's own confirm does not mark an
  article, only Download and the rules do.
- **Session statistics come from libtorrent4j's own stats loop.** `SessionManager` posts
  `session_stats` once a second and hands the `SESSION_STATS` alert to typed listeners; the
  engine copies the counters it names (`LibtorrentEngine.Counter`, strings only, indices from
  `find_metric_idx_ex` at start, since that is native) into a volatile array, and `stats()` reads
  the array, so the Statistics window costs no session call. The all-time totals are
  `stats.json`, written as loaded + this session every five minutes and at stop, never as
  last write + delta. A canvas cannot read `-color-*`; `SpeedGraph` keeps a zero-sized `Region`
  per colour with a style class app.css paints and reads its background after CSS. A peer on the
  local network ignores the session's rate limits (so a loopback capture cannot throttle the
  seeder from Settings); a torrent's own limit holds, which is what `scripts/peer-stub.java`
  uses, and it dials once per few seconds: a second connection from the same address is dropped
  as a duplicate and the transfer never starts.
- **A definition file's `id` is its file name**, and the examples are found through
  `search/examples/index.txt`, never a directory listing (a jar and a jlink image list nothing).
  `Definition.parse` rejects unknown keys at every level on purpose; the examples are parsed and
  run against recorded fixtures in `ExampleDefinitionsTest`, so edit the fixture with the file. The
  HTML parser treats a `<link>` with no attributes as RSS's (content) and one with attributes as
  HTML's void element; `<x/>` is childless on every tag. Ancestor matching stops at the element a
  selector was asked of (jsoup's rule), so `row.select("table td")` finds nothing inside a row.
- **The tray decides `java.awt.headless` in `App.init`, from the settings `ConfigRead` got, before any AWT class loads.**
  AWT stays headless (the macOS AppKit run-loop contention Termina and Editora met) except where
  the tray is AWT's and wanted (`Trays.usesAwt`: Windows, macOS); Linux's tray is pure D-Bus plus
  Java2D and runs headless, with no XEmbed fallback on purpose. So the switch applies on restart
  on Windows and macOS, and `Trays.create` says "restart" rather than "unsupported" when it finds
  AWT headless there. `Platform.setImplicitExit(false)` is set only once an icon really exists:
  with no icon a hidden window is an unreachable process. Closing then hides (`hiddenToTray`, and
  `onHidden` tears nothing down); `quit()` is the one way out, from File, the tray menu, or a close
  with no tray; `App.stop` ends with `System.exit(0)` because both backends leave non-daemon threads
  (the AWT event thread, D-Bus workers). The tray is pushed from the poll thread, only when
  `TrayStatus` changed, since a repaint crosses the bus. Found against the live bus, in Nux:
  `Properties.Get` returns the stored `Variant`, a dbus-java `Tuple` subclass must be generic
  (`MenuPair`), and GNOME renders SNI menus but not SNI tooltips, hence the disabled status line as
  the menu's first item. The capture prints `tray=` (`sni`, `awt`, or the reason), `trayLine=` and
  `showing=`; `-Dtorrenta.captureAction=close-request` sends the window a real close request
  (`close-window` is `stage.close()`, which skips the handler), so `showing=false` with `tray=sni`
  is close-to-tray working. Off screen (hidden to the tray or minimised, `PollWork`) the poll keeps the port clock, the interface watch, the leak check, the tray and the badge, and skips the detail fetch, the free-space read and the FX hand-off; the Statistics window, its own stage, is updated while it shows (it hides with the main window but stays up when that is minimised), and the way back draws the last frame at once (`drawNow`). `iconify`, `deiconify`, `tray-show` and `wait:<ms>` (the actions after it run that much later) drive it; a `poll=` line counts ticks drawn and skipped and the catch-up's delay. `busctl --user` can read the item (`org.kde.StatusNotifierItem-<pid>-1`:
  `ToolTip`, `/MenuBar GetLayout`) and click its items (`Event isvu <id> clicked s "" 0`).

- **Nothing a window makes may hang on something static.** A listener added straight to
  `UiZoom.factor()` (each menu row once had one) or a signal handler left on dbus-java's system
  bus connection, which `DBusConnectionBuilder.forSystemBus()` shares and `close` only counts down
  (`SystemConditions.Linux` removes its handlers first), kept every window a test opened: the
  window tests' fork ran out of heap on macOS. Bind through `UiZoom.times`, whose binding the
  factor holds weakly, and keep what must listen in the node's properties.

- **Downloads from links are curl processes, and everything about them goes in on stdin.**
  `Curl.command` is `curl --disable --config -` and nothing else (no `~/.curlrc`, and a token in
  the link or the proxy's password never shows in a process list); `Curl.config` writes the rest.
  Progress is the `.part` file's size, read each second; the total is the last answer's
  `Content-Length` or a `206`'s `Content-Range`, read from the `--dump-header` file as it is
  written; the name the server gives is applied at the end, since the part is open while it runs.
  Pause and remove end the process (`Run.stopping`, so its exit is not an outcome) and wait for it
  so Windows lets go of the file; resume is a new process with `continue-at -`; a server that
  refuses the range gets the file started again once, and a `416` to a resume of a complete file
  is finished (`Curl.outcome`, tested). The window tells a download from a torrent by its id
  (`Torrent.direct()`), so `RowState` has it Done where a torrent would be Seeding, `StatusLine`
  names the server where it names peers, `Diagnosis` offers only the error card, the Name cell
  puts `Icons.link()` before it, `SidebarStatus.LINKS` ("From links") and `is:link` pick them, and
  the torrent-only commands are enabled by `Actions.anyTorrent` and act on `Actions.torrentsOnly`.
  A link goes through `ui.LinkDialog` (folder, name, paused; `problem`/`request` are the pure
  rules) unless "Add without asking", then `Engine.addLink(LinkRequest)`; a name typed there is
  `DirectDownload.named` and survives the server's. Links that arrive while it is open wait in
  `linksWaiting`. The capture hook takes `link-name:<name>` (`~` for a space) and `link-download`,
  and prints `link-dialog=`. The download
  limit in force (`Speed.effectiveDownloadBytes`, the alternative pair included, from
  `WithDownloads.refreshLimits`/`applySettings`) is shared by the downloads from links among
  themselves, apart from the torrents': each curl gets `DirectDownloads.share` of it (an equal part
  among `meantToRun`, the queue's target rather than the runs of this instant, capped by its own
  limit from the Limits dialog) as `limit-rate`, and since curl takes it only at start the tick
  restarts a run whose share moved by more than a tenth (`reshare`), carrying on with
  `continue-at`. Upload limits mean nothing to curl. `DirectDownloadsTest` runs the real curl against a loopback server and is
  `@EnabledIf` curl is on the PATH.
- **The config folder is locked by the first instance, and the port file is not the arbiter.**
  `SingleInstance.claim` runs in `App.run` before the toolkit: `tryLock` on `instance.lock`
  (an `OverlappingFileLockException` means this JVM holds it already, which is the test's second
  object), and only the loser reads `instance.port`/`instance.token` and connects, retrying for
  up to 900 ms because the winner may still be binding (two processes launched by one
  double-click). A stale pair left by a crash is taken over because the OS released the lock; a
  listener that never answers `ok` (a reused port, the wrong token) counts as nobody. The accept
  loop refuses silently on a bad token (the sender treats silence as nobody home) and queues
  batches until `deliverTo`, since the window is built after the claim. `--config-dir` scopes
  it all. The hand-off is proven headless by two `dev-run.sh` processes on one config dir, the
  first with a 15 s capture delay and `dialog-add`, the second with a magnet: the first's
  `event=` lines show "Received 1 item from another Torrenta" and the magnet added.
- **`java.awt.headless` is one rule, `AwtUse.headful`**, which replaced `Trays.usesAwt` in
  `App.init` (after the toolkit's start, which loads no AWT class; Linux sets it before the launch): Linux never (D-Bus tray and badge, desktop-entry handlers); macOS when the tray,
  the badge or the handler is wanted (`Taskbar` and `Desktop` both throw headless); Windows for
  the tray alone (the badge is skipped there: `Taskbar.setWindowIconImage` wants an AWT window,
  which the stage is not). Every AWT initialisation runs on a daemon thread (`tray-init`,
  `badge-init`, `open-handlers`), never the FX thread, for the AppKit reason. jpackage takes
  `--file-associations` for installer types only (the app-image step refuses it) and the dmg
  wraps the image as it is, so on macOS `scripts/add-mac-types.sh` patches
  `CFBundleDocumentTypes` and `CFBundleURLTypes` (`magnet`, which jpackage cannot declare at all)
  into `Info.plist` with PlistBuddy and re-signs, as the version fix does. The capture prints `instance=`, `badge=`, `handler=` and `openHandlers=`.

- **Simple mode is a rule, `ui.SimpleMode`, laid over the window, never a second window.** It is
  a whitelist (`COMMANDS`): a command not named there is and-ed with `simpleOn.not()` in
  `MainWindow.simpleGate`, so its menu item, chord and palette row are dead with it, as a missing
  capability's are; `applyCommandVisibility` shows an item when both the capability and the mode
  allow it, then `MenuSeparators.tidy` hides the separators an emptied group leaves. The detail
  header's buttons and `Diagnosis.Remedy` run commands by id, so theirs must stay in the list
  (`SimpleModeTest` checks every remedy). It never writes a preference: the sidebar is taken out of
  `transfersFrame` rather than hidden (its visibility is `ui.sidebar`, saved by a listener), its
  selection is not applied while it is away, `show(View)` refuses Search and RSS, and
  `DetailPane.setSimple` takes tabs out of the strip while `wantedTab` keeps the person's. The
  saved switch is `ui.simple`; `--simple` is `simpleForSession`, OR'd with it, and any toggle in
  the window (View, toolbar, palette, the Settings box) ends the session flag and saves the
  opposite of what showed (`SimpleMode.toggled`), so one toggle always does something. A new
  dialog that a newcomer meets gets an `applySimple` like `AddDialog`'s. The list's rows and columns are
  `MainWindow.applyRows` (called from `applySimple` and `chooseDensity`): `SimpleMode.density`
  draws comfortable rows in the mode without touching `ui.density`, and `SimpleMode.columnsKey`
  picks one of three layout keys (`table.columns`, `.comfortable`, `.simple`, whose default is
  `SimpleMode.COLUMNS`); the columns showing are saved under the key being left before the next
  one's are applied. Every capture prints `columns=` (rows, key, shown ids).
