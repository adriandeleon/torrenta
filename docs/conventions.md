# Conventions

How code is written here, carried from Termina and Editora.

## Code

- **Extract the decision, then test it.** Anything with a rule in it becomes a static method or a
  pure class with its own tests. UI classes stay thin.
- **Verify by driving it.** UI bugs are visual and none of them throw. Use the capture hook, not
  reasoning about dispatch order.
- **Chords are `Shortcut+key`** (Ctrl off macOS, Cmd on it), declared once on the menu item so the
  menu and the accelerator cannot disagree.
- **A settings change applies live**, with no OK button: every control in `SettingsWindow` writes
  through and saves with `savedHere()` (which records what the window shows, so the save does not
  reload it, SET-05); `reload()` sets `loading` so listeners stay quiet while the controls are
  populated. The engine reads the download folder through a `Supplier` for the same reason.
- **A setting's on/off row is a `SettingSwitch`** (KBD-18): a `CheckBox` drawn as a switch, the
  `TOGGLE_BUTTON` role, Space flips it. An option of a dialog that its button submits (the Add
  dialog's Sequential, Create's Private) stays a check box, as does a list of choices (a schedule's days).
- **A status message's key names its severity** (MLOG-05): the window posts a catalogue message with
  `say(key, args…)`, and `StatusSeverity.ofKey` makes a `status.*` key whose last segment says `fail`
  or `error` red and `cannot` or `invalid` amber. Name a new key to fit; `StatusSeverityTest` keeps
  every `status.*` message going through `say`.
- **A command's condition says why it is off** (KBD-04): wrap it in `because(condition, "unavailable.…")`
  where it is made; `MainWindow.unavailableReason` reads it for the palette's line and the menu bar's
  grayed rows. No catalogue text writes a chord (KBD-13, `CatalogueChordsTest`): name the menu row.
- **An option that switches off a protection has no control that writes its weaker value**
  (SET-16): `ui.SecurityOptions` lists them (Add flagged content anyway, a `*` in remote access's
  domains); the row shows the value when the file holds it and never offers it. Such a value is a
  line in `settings.properties`, nothing else. A feature (remote access, a proxy) is not one.
- **A removal that cannot be taken back asks, through `RemoveConfirm`** (a `Kind` with its
  `confirm.remove.*` header and question, or the free form the torrent list uses), and its button
  says Remove; one Undo can take back asks nothing and offers Undo (CONF-07: `Actions.removeAsks`).
  Every question, destructive or not, goes through `RemoveConfirm.ask`/`askPlain`, whose words come
  from the catalogue and whose `answerForCapture` answers it unseen (CONF-12); a test answers with
  `Answer.next(yes, action)`, never by pressing a dialog's button. **Every editable
  `Spinner` gets `Spinners.commitOnBlur`**, or a number typed before Tab is dropped.
- **A new setting is a key, two accessors, a row with keywords, a line in `reload()` and in
  `OWNED_KEYS`** (for Reset), **and an entry in `SettingsRows`** with `command.<title key>` and its
  `.desc` in all six catalogues (SET-06: the row is a palette command; `SettingsCommandsTest` fails on
  a row missing from the list). Keywords are what the search box finds; the title leads them.
- **Version comes from the pom** through `build-info.properties`; nothing else states it.
- **A command is titled and described by its id** (KBD-03): `new Command("area.name", …)` reads
  `command.area.name` and `command.area.name.desc` from the catalogue (a `{0}` is the app's name),
  so a new command adds both keys to all six; `CommandCatalogueTest` fails on one missing, and on a
  `command.*` key that names no command. A text with no placeholder is shown as written, so it never
  doubles an apostrophe (`MessagesTest`).
- **A count chooses its word, a port is never grouped, a key keeps its name** (INTL-10/12/13,
  `IntlRulesTest`): `{0,choice,0#{0,number,integer} torrents|1#1 torrent|1<{0,number,integer} torrents}`
  for a count (the caller passes the number); `{0,number,#}` for a port; a key or chord is written as
  the toolkit names it (Shift+Delete, Enter, Ctrl), in every language, and a list's own key in a hint
  comes from `KeyCodeCombination.getDisplayText()`, never the catalogue.
- **Every string a user reads goes through `tr()`**, including enum display names (`label()` /
  `toString()` read the catalogue at call time, never in a static field: the language is chosen
  after classes load). `UiStringSweepTest` fails on a literal in a text position, on a `tr` key the
  English catalogue lacks, and on a dead key; `MessagesTest` keeps the six catalogues to one key
  set with matching placeholders. In a choice limb that carries a `{0}` an apostrophe needs four
  quotes (`''''`), in one without a brace two; a new key goes into all six files.

## Stylesheets

- **A state colour is a token** (ICON-07): `-state-error`, `-state-warning`, `-state-success` and their
  `-line`, `-muted`, `-subtle` grounds are declared once in app.css's `.root`, from the theme's role;
  a rule (or a `setStyle`) colours an error, a warning or a success with the token, never with
  `-color-danger-*`, `-color-warning-*` or `-color-success-*`, and a `ladder()` lives only in a
  token. `StyleContrastTest` holds it. **Red, amber and green never decorate** (ICON-18): they say broken,
  not yet durable or a warning, and verified, and a rule that uses one names that state in its
  selector (`StateColorsTest`); a glyph that only wants colour takes the accent. The theme pair is
  Caret & Ink, Editora's two files unchanged (ICON-05).

- **A menu's font is its own** (MENU-16): `.context-menu`, its rows' labels and their
  `.accelerator-text` are set in `ui-font.css` (Inter 14px, the chords 11px), never inherited from
  the node a menu opened from; `MenuFontTest` reads them off a real right-click menu.

- **A stylesheet is loaded through `UiZoom.sheet("app.css")`** (WIN-12), never `getResource(…)`
  directly, so a zoom can swap it; a size set in code that should grow with the text is bound with
  `UiZoom.bind(property, px)`, not set as plain pixels.

- **The FX thread never waits for a disk, a network or another thread** (PERF-01): file work in a
  handler goes through `OffFx.run(name, work)` and its answer through `OffFx.back(then)` (the window
  tests set `OffFx.inline`, so their presses read their outcome at once); a store's file is written
  by `store.StoreWrites.later` on the `store-write` thread (`flush()` before reading it back: the
  quit, the headless hook, an export, a store test); a folder picker opens through `FolderChooser.pick`,
  a dialog's free space through a `DiskProbe`. The settings and the window's stores are read by
  `ConfigRead` on its own thread while the toolkit starts (PERF-16), and `start()` waits for them once.
- **Every thread is named, and a platform thread is a daemon** (PERF-04): `Thread.ofPlatform().daemon().name(…)`,
  `Thread.ofVirtual().name(…)`, an executor with a factory; `ThreadsTest` reads the sources. The `quit`
  thread is the one platform thread that is not, since it must outlive the toolkit to its `System.exit`.
- **A paint or a keystroke reuses what it made last time** (PERF-09): the Speed graph's point arrays
  grow only when a window holds more samples, the palette's rows relabel their runs (`MatchText.relabel`).

## Null annotations (JSpecify, checked by NullAway; Editora's)

- **Every package is `@NullMarked`** in its `package-info.java`, and NullAway (an Error Prone plugin,
  NullAway only, main compile only, not the tests) fails `mvn compile` on a null it cannot prove
  safe. `NullMarkedPackagesTest` fails for a new package without the file. JSpecify is `provided`
  and `requires static org.jspecify`, so nothing ships; `.mvn/jvm.config` opens javac to Error Prone.
- **Non-null unless it says `@Nullable`** (`org.jspecify.annotations`, type-use: `Outer.@Nullable
  Inner`, `byte @Nullable []`, `java.nio.file.@Nullable Path`). Mark what really may be null; prefer a
  shape that is not null (a parameter instead of re-reading a nullable field, a local copy of a
  volatile field, an accessor that fails clearly: `Reads.Found.torrent()`, `Sidebar.section`).
- **NullAway does not follow a boolean that holds a null check**, nor a record whose compact
  constructor replaces a null: pass the normalised value at the call (`TorrentLabels`, `Detached`),
  or add a constructor without it (`Command` without a hint).
- **`@Initializer`** (`ui.Initializer`) marks a method the constructor always runs that assigns
  fields (`MainWindow.buildCenter`/`buildToolbar`/`buildMenuBar`, `SettingsWindow`'s page builders,
  `DetailPane.buildPeers`); a field set later stays `@Nullable`. An exception class whose message is
  shown overrides `getMessage()` to never be null (`EngineException`, `SearchException`, …).
