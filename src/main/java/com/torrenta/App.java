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
    /** The settings main() read before the toolkit, for start() (PERF-01). */
    private static @Nullable Settings early;
    /** The window's stores, read on a thread of their own from main() while the toolkit starts. */
    private static java.util.concurrent.@Nullable CompletableFuture<com.torrenta.ui.Stores> STORES;

    private @Nullable MainWindow window;

    /** Flushed in {@link #stop()}: the settings write off the FX thread, and a quit must not lose it. */
    private @Nullable Settings settings;

    public static void main(String[] args) {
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
            // Not a bare return: launching an Application subclass in module mode starts the FX
            // toolkit, whose non-daemon thread would keep the process alive after main returns.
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
        try {
            SingleInstance.Outcome outcome =
                    SingleInstance.claim(configDir, cli.inputs(), Path.of("").toAbsolutePath());
            if (outcome instanceof SingleInstance.Outcome.HandedOff) System.exit(0);
            instance = ((SingleInstance.Outcome.Primary) outcome).instance();
        } catch (IOException e) {
            // A config folder that cannot be written is a bigger problem the window will say;
            // this one runs unlocked rather than not at all.
            System.err.println(AppInfo.NAME + ": no instance lock on " + configDir + ": " + e.getMessage());
        }

        // An import staged by the last run (File → Import Configuration…) is put in place now, once
        // this process holds the folder and before anything reads it (SET-12).
        try {
            int imported = com.torrenta.store.ConfigArchive.applyPending(configDir);
            if (imported > 0) System.err.println(AppInfo.NAME + ": imported " + imported + " configuration files");
        } catch (IOException e) {
            System.err.println(AppInfo.NAME + ": the staged import could not be applied: " + e.getMessage());
        }

        // A server's run: the session without a window, and without the toolkit ever loading.
        if (cli.headless(System.getProperty("jpackage.app-path"))) {
            System.setProperty("java.awt.headless", "true");
            System.exit(Headless.run(cli, configDir, instance));
        }

        // Before any AWT class can load: java.desktop is required for Java2D, and on macOS an
        // initialised AWT contends with JavaFX for the AppKit run loop, so AWT stays headless
        // except where something AWT is wanted: the tray icon on Windows and macOS, the dock
        // badge and the open-file handlers on macOS. Linux's tray and badge are D-Bus and need
        // no AWT. The settings are read here, once, which is why those apply on restart.
        // The keychain before the settings are read, and before the toolkit: it may ask to be unlocked.
        Startup.secrets(configDir);
        Settings early = new Settings(configDir.resolve(Settings.FILE_NAME));
        early.load();
        // The window's config, read here and while the toolkit starts, never on the FX thread
        // (PERF-01): start() takes these settings and waits once for the stores.
        App.early = early;
        STORES = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> com.torrenta.ui.Stores.load(configDir),
                r -> Thread.ofPlatform().name("config-read").start(r));
        // The session log before the toolkit, as headless opens it: a file, and the last one kept.
        com.torrenta.ui.DebugLog.attachFile(configDir);
        boolean headful = AwtUse.headful(early.tray(), early.osBadge(), early.osHandler(), Os.name());
        System.setProperty("java.awt.headless", String.valueOf(!headful));
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        CommandLine cli = CommandLine.parse(getParameters().getRaw().toArray(String[]::new));

        // Before any stylesheet: CSS naming a font that is not yet registered does not wait for it,
        // it silently resolves to the system face.
        com.torrenta.ui.Fonts.load();

        Path configDir = ConfigDir.resolve(cli.configDir(), cli.dev());
        // Read in main() before the toolkit (PERF-01); a start() with none (a test's) reads here.
        Settings settings = early != null ? early : new Settings(configDir.resolve(Settings.FILE_NAME));
        if (early == null) settings.load();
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

        // The one wait at start-up (PERF-01): the stores main() began reading before the toolkit.
        var preloaded = STORES;
        MainWindow window = preloaded == null
                ? new MainWindow(
                        stage, settings, configDir, uri -> getHostServices().showDocument(uri))
                : new MainWindow(
                        stage, settings, configDir, uri -> getHostServices().showDocument(uri), preloaded.join());
        this.window = window;
        if (cli.simple()) window.useSimpleForSession();
        if (cli.minimized()) window.startMinimized();
        window.show();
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

        if (DevCapture.requested()) DevCapture.schedule(stage, window);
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
