package com.torrenta.ui;

import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javafx.application.Platform;

import com.sun.glass.ui.Application;
import org.jspecify.annotations.Nullable;

/**
 * macOS's own Quit (the application menu's, Cmd+Q there, the Dock's, a logout) run through the
 * window's one quit method (Pauta WIN-13, TRAY-04). JavaFX turns it into a close request on every
 * window ({@code GlassStage.requestClosingAllWindows}), and with close-to-tray on the main window's
 * close request hides it: Quit left Torrenta running in the tray. Glass's quit action is taken
 * over here instead, as Editora's {@code MacOpenFiles} does.
 *
 * <p>{@code setEventHandler} replaces Glass's handler whole, so {@link Handler} hands every other
 * event to the one it replaced (activate, hide, the preferences JavaFX reads the colour scheme
 * from). Needs {@code --add-exports javafx.graphics/com.sun.glass.ui=com.torrenta} (pom.xml,
 * dev-run.sh, the launchers); without it, or on a runtime without Glass's class, nothing is
 * installed and the quit stays JavaFX's.
 */
final class MacQuit {

    private static final Logger LOG = Logger.getLogger(MacQuit.class.getName());

    private MacQuit() {}

    /** The window whose quit method runs: the latest to install. */
    private static volatile @Nullable Runnable target;

    private static boolean installed;

    /**
     * FX thread, macOS only. Says what happened, for the log. Glass's handler is wrapped once per
     * JVM and quits whichever window installed last: wrapping again for each window chained the
     * handlers and kept every window ever built (the macOS test JVM ran out of heap).
     */
    static String install(Runnable quit) {
        target = quit;
        if (installed) return "installed";
        try {
            Application app = Application.GetApplication();
            if (app == null) return "none (no Glass application)";
            app.setEventHandler(new Handler(app.getEventHandler(), () -> {
                Runnable now = target;
                if (now != null) now.run();
            }));
            installed = true;
            return "installed";
        } catch (Throwable t) {
            LOG.log(Level.FINE, "macOS quit handler unavailable", t);
            return "none (" + t + ")";
        }
    }

    /** Runs {@code quit} for Glass's quit action and hands every other event to {@code delegate}. */
    static final class Handler extends Application.EventHandler {
        private final Application.@Nullable EventHandler delegate;
        private final Runnable quit;

        Handler(Application.@Nullable EventHandler delegate, Runnable quit) {
            this.delegate = delegate;
            this.quit = quit;
        }

        @Override
        public void handleQuitAction(Application app, long time) {
            // Not passed on: JavaFX's own would send the close request that hides to the tray.
            // On a later pulse, outside this native callback, as File → Quit runs. Glass has
            // already told macOS not to terminate, so the quit method decides.
            Platform.runLater(() -> {
                try {
                    quit.run();
                } catch (RuntimeException e) {
                    LOG.log(Level.WARNING, "Quit from the application menu failed", e);
                }
            });
        }

        @Override
        public void handleOpenFilesAction(Application app, long time, String[] files) {
            if (delegate != null) delegate.handleOpenFilesAction(app, time, files);
        }

        @Override
        public void handleWillFinishLaunchingAction(Application app, long time) {
            if (delegate != null) delegate.handleWillFinishLaunchingAction(app, time);
        }

        @Override
        public void handleDidFinishLaunchingAction(Application app, long time) {
            if (delegate != null) delegate.handleDidFinishLaunchingAction(app, time);
        }

        @Override
        public void handleWillBecomeActiveAction(Application app, long time) {
            if (delegate != null) delegate.handleWillBecomeActiveAction(app, time);
        }

        @Override
        public void handleDidBecomeActiveAction(Application app, long time) {
            if (delegate != null) delegate.handleDidBecomeActiveAction(app, time);
        }

        @Override
        public void handleWillResignActiveAction(Application app, long time) {
            if (delegate != null) delegate.handleWillResignActiveAction(app, time);
        }

        @Override
        public void handleDidResignActiveAction(Application app, long time) {
            if (delegate != null) delegate.handleDidResignActiveAction(app, time);
        }

        @Override
        public void handleDidReceiveMemoryWarning(Application app, long time) {
            if (delegate != null) delegate.handleDidReceiveMemoryWarning(app, time);
        }

        @Override
        public void handleWillHideAction(Application app, long time) {
            if (delegate != null) delegate.handleWillHideAction(app, time);
        }

        @Override
        public void handleDidHideAction(Application app, long time) {
            if (delegate != null) delegate.handleDidHideAction(app, time);
        }

        @Override
        public void handleWillUnhideAction(Application app, long time) {
            if (delegate != null) delegate.handleWillUnhideAction(app, time);
        }

        @Override
        public void handleDidUnhideAction(Application app, long time) {
            if (delegate != null) delegate.handleDidUnhideAction(app, time);
        }

        @Override
        public void handlePreferencesChanged(Map<String, Object> preferences) {
            if (delegate != null) delegate.handlePreferencesChanged(preferences);
        }
    }
}
