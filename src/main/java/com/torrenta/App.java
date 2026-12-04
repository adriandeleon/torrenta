package com.torrenta;

import java.io.IOException;
import java.nio.file.Path;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import com.torrenta.cli.CommandLine;
import com.torrenta.os.AwtUse;
import com.torrenta.os.SingleInstance;
import com.torrenta.store.ConfigDir;
import com.torrenta.store.Settings;
import com.torrenta.ui.MainWindow;
import com.torrenta.ui.Theme;
import com.torrenta.ui.WindowColorScheme;
import org.jspecify.annotations.Nullable;

/** Torrenta — a keyboard-first BitTorrent client on JavaFX. */
public final class App extends Application {

    /** How the launcher is invoked, for the usage text. */
    private static final String LAUNCH_NAME = "torrenta";

    /** The lock on the config folder, held for the life of the process; null when none could be taken. */
    private static @Nullable SingleInstance instance;
    /**
     * The config read {@link #run} started before the launch, on a thread of its own while the toolkit
     * starts (PERF-01, PERF-16); null for a start() that did not come through {@link Launcher} (a test's).
     */
    private static @Nullable ConfigRead read;

    private @Nullable MainWindow window;

    /** Flushed in {@link #stop()}: the settings write off the FX thread, and a quit must not lose it. */
    private @Nullable Settings settings;

    /** {@link Launcher}'s: the command line, the instance lock, the config read started, the launch. */
    static void run(String[] args) {
        // First of all (DIAG-04): whatever is logged or thrown from here on is kept for the Debug Log
        // window and the session file, the command line's own failures included.
        com.torrenta.ui.DebugLog.install();
        // Parsed before anything else starts. --version is what somebody pastes into a bug report,
        // so it must not depend on a display, a config file, or the toolkit coming up at all.
        CommandLine cli = CommandLine.parse(args);
        if (cli.error() != null) {
            System.err.println(AppInfo.NAME + ": " + cli.error());
            System.err.println("Try '" + LAUNCH_NAME + " --help' for the options.");
            System.exit(2);
        }
        if (cli.help()) {
            System.out.println(CommandLine.usage(LAUNCH_NAME));
            System.exit(0);
        }
        if (cli.version()) {
            System.out.println(AppInfo.NAME + " " + AppInfo.VERSION);
            System.exit(0);
        }

        Path configDir = ConfigDir.resolve(cli.configDir(), cli.dev());
        // A problem report from the session logs without starting Torrenta, which may be the
        // problem; before the lock, so it works beside a running one too.
        if (cli.report()) {
            Settings settings = new Settings(configDir.resolve(Settings.FILE_NAME));
            settings.load();
            String engine = com.torrenta.engine.EngineProfile.LOCAL_ID.equals(settings.engineProfile())
                    ? "libtorrent (local)"
                    : "Transmission (remote)";
            System.exit(com.torrenta.report.ReportCommand.run(
                    com.torrenta.ui.DebugLog.fileIn(configDir),
                    com.torrenta.ui.DebugLog.previousIn(configDir),
                    engine,
                    settings.entries(),
                    Path.of(""),
                    true,
                    System.out));
        }

        // One Torrenta per config folder: a second one hands its command line to the first and is
        // gone before the toolkit would have come up, with nothing printed. A file manager's
        // double-click and a browser's magnet link both arrive this way.
        // Before the claim, which would hand a running one an empty batch (and bring its window
        // up): that one saves its own settings over the file, so it is the one to be told.
        if (cli.setRemotePassword()) {
            if (SingleInstance.inUse(configDir)) {
                System.err.println(AppInfo.NAME + ": another Torrenta is running on " + configDir
                        + "; stop it first, or set the password in its Settings → Remote access");
                System.exit(1);
            }
            System.exit(RemotePassword.run(configDir, System.console(), System.in, System.out, System.err));
        }
        // CLI-03: --new-instance runs beside the one already up, its own process, the hand-off
        // skipped; it takes no lock, so a later launch on the folder hands off to the other one.
        if (cli.newInstance()) {
            System.err.println(AppInfo.NAME + ": a new instance on " + configDir + ", beside any running one");
        } else {
            try {
                SingleInstance.Outcome outcome = SingleInstance.claim(
                        configDir, cli.inputs(), Path.of("").toAbsolutePath());
                if (outcome instanceof SingleInstance.Outcome.HandedOff) System.exit(0);
                instance = ((SingleInstance.Outcome.Primary) outcome).instance();
            } catch (IOException e) {
                // A config folder that cannot be written is a bigger problem the window will say;
                // this one runs unlocked rather than not at all.
                System.err.println(AppInfo.NAME + ": no instance lock on " + configDir + ": " + e.getMessage());
            }
        }

        // An import staged by the last run (File → Import Configuration…) is put in place now, once
        // this process holds the folder and before anything reads it (SET-12).
        try {
            int imported = com.torrenta.store.ConfigArchive.applyPending(configDir);
            if (imported > 0) System.err.println(AppInfo.NAME + ": imported " + imported + " configuration files");
        } catch (IOException e) {
            System.err.println(AppInfo.NAME + ": the staged import could not be applied: " + e.getMessage());
        }

        // The login shell's PATH for the tools Torrenta starts (CLI-10), read while everything else starts.
        com.torrenta.os.ShellPath.warm();

        // A server's run: the session without a window, and without the toolkit ever loading.
        if (cli.headless(System.getProperty("jpackage.app-path"))) {
            System.setProperty("java.awt.headless", "true");
            System.exit(Headless.run(cli, configDir, instance));
        }

        // The config read starts here, on a thread of its own, and runs while the toolkit starts
        // (PERF-16): the keychain (it may ask to be unlocked), the settings, the window's stores.
        // init() and start() take them; nothing on the FX thread reads a config file (PERF-01).
        read = ConfigRead.start(configDir);
        // The session log before the toolkit, as headless opens it: a file, and the last one kept.
        com.torrenta.ui.DebugLog.attachFile(configDir);
        // Linux never wants AWT (its tray and badge are D-Bus), so it is headless from the start;
        // elsewhere init() decides from the settings, still before any AWT class can load.
        if (Os.isLinux()) System.setProperty("java.awt.headless", "true");
        Application.launch(App.class, args);
    }

    /**
     * On the launcher's thread, after the toolkit is up and before {@link #start}: the settings the
     * config read got, and from them whether AWT stays headless. AWT contends with JavaFX for the
     * AppKit run loop on macOS once initialised, so it is headful only where something AWT is wanted:
     * the tray icon on Windows and macOS, the dock badge and the open-file handlers on macOS. No AWT
     * class has loaded yet, so the property still decides; which is why those apply on restart.
     */
    @Override
    public void init() {
        ConfigRead pending = read;
        if (pending == null) return;
        Settings early = pending.settings();
        StartupMarks.mark("prepared");
        if (System.getProperty("java.awt.headless") == null) {
            boolean headful = AwtUse.headful(early.tray(), early.osBadge(), early.osHandler(), Os.name());
            System.setProperty("java.awt.headless", String.valueOf(!headful));
        }
    }

    @Override
    public void start(Stage stage) {
        CommandLine cli = CommandLine.parse(getParameters().getRaw().toArray(String[]::new));

        // Before any stylesheet: CSS naming a font that is not yet registered does not wait for it,
        // it silently resolves to the system face.
        com.torrenta.ui.Fonts.load();

        Path configDir = ConfigDir.resolve(cli.configDir(), cli.dev());
        // Read before the toolkit (PERF-16); a start() with none (a test's) reads here.
        ConfigRead pending = read;
        Settings settings;
        if (pending != null) settings = pending.settings();
        else {
            settings = new Settings(configDir.resolve(Settings.FILE_NAME));
            settings.load();
        }
        this.settings = settings;
        // The catalogue before any text is built: the window, the dialogs and the palette read it.
        Startup.language(settings);

        // Applied before any window is built, so the first frame is already themed, the window
        // chrome JavaFX draws included (every window is told the theme's light or dark as it opens).
        // The interface zoom first: the theme's sheet is put on at its size (WIN-12).
        com.torrenta.ui.UiZoom.apply(settings.uiZoom());
        Theme theme = Theme.forSetting(settings.theme());
        WindowColorScheme.install(theme.isDark());
        theme.apply();

        // The one wait at start-up (PERF-01): the stores the config read began before the toolkit.
        MainWindow window = pending == null
                ? new MainWindow(
                        stage, settings, configDir, uri -> getHostServices().showDocument(uri))
                : new MainWindow(
                        stage, settings, configDir, uri -> getHostServices().showDocument(uri), pending.stores());
        this.window = window;
        if (cli.simple()) window.useSimpleForSession();
        if (cli.minimized()) window.startMinimized();
        window.show();
        StartupMarks.mark("window");
        window.afterFirstFrame(App::firstPaint);
        cli.inputs().forEach(window::addInput);
        // What a second instance sends from here on, and what arrived while the window was being
        // built, goes through the same add path as a dropped file; the window hops to its thread.
        SingleInstance instance = App.instance;
        if (instance != null) {
            window.setInstanceDescription("primary, port " + instance.port());
            instance.deliverTo(inputs -> Platform.runLater(() -> window.openFromOutside(
                    inputs, com.torrenta.i18n.Messages.tr("app.origin.anotherInstance", AppInfo.NAME))));
        }

        Startup.nativeDir(configDir);

        // The engine loads a native library, opens sockets and re-adds every stored torrent, or
        // reaches a daemon over the network: hundreds of milliseconds that the first frame should
        // not wait for. The window is up with "Starting the engine…" meanwhile. Which engine is the
        // profile's (Settings → Engine); a profile that is gone from the file falls back to the
        // local one, said in the status bar.
        window.setEngineFactory(p -> Startup.createEngine(p, settings, configDir));
        // After the first frame (PERF-15): re-adding every torrent and rebuilding the content index
        // is work the window's first paint should not wait behind.
        window.afterFirstFrame(() -> window.startEngine(window.chosenProfile()));

        // A stall of the FX thread logged with its stack, when asked for (PERF-20).
        com.torrenta.ui.FxSampler.startIfAsked(
                Platform::runLater,
                stall -> java.util.logging.Logger.getLogger(App.class.getName()).warning(stall));

        if (DevCapture.requested()) DevCapture.schedule(stage, window);
    }

    /**
     * The first frame is laid out (PERF-19): the marks go to the Debug Log, and with
     * {@code -Dtorrenta.startupMarks=<file>} to that file, after which the app quits as File → Quit
     * would, for {@code scripts/measure-startup.sh}.
     */
    private static void firstPaint() {
        StartupMarks.mark("first-paint");
        java.util.List<StartupMarks.Mark> marks = StartupMarks.marks();
        java.util.logging.Logger.getLogger(App.class.getName()).info("Start-up: " + StartupMarks.line(marks));
        String to = System.getProperty(StartupMarks.PROPERTY);
        if (to == null || to.isBlank()) return;
        String text = StartupMarks.file(marks);
        Thread.ofVirtual().name("startup-marks").start(() -> {
            try {
                java.nio.file.Files.writeString(Path.of(to), text);
            } catch (IOException e) {
                System.err.println(AppInfo.NAME + ": the start-up marks could not be written: " + e.getMessage());
            }
            Platform.exit();
        });
    }

    @Override
    public void stop() {
        MainWindow quitting = window;
        if (quitting != null) {
            quitting.rememberWindow();
            quitting.stopPolling();
            quitting.disposeTray();
            quitting.disposeBadge();
        }
        // The waits on a thread of their own, never the FX thread's (PERF-01): the engine's last
        // resume data, the settings, the stores and the keychain written, then the exit.
        Settings saved = settings;
        SingleInstance held = instance;
        Thread.ofPlatform().name("quit").start(() -> {
            if (quitting != null) quitting.stopEngine();
            if (saved != null) saved.flush();
            com.torrenta.store.StoreWrites.flush();
            com.torrenta.secrets.Secrets.flush();
            if (held != null) held.close();
            // Both tray backends leave non-daemon threads behind (the AWT event thread, D-Bus
            // workers), so a quit JVM would otherwise stay alive with no window.
            System.exit(0);
        });
    }
}
