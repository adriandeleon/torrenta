package com.torrenta;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javafx.util.Duration;

import com.torrenta.ui.MainWindow;

/**
 * Development-only screen capture, driven entirely by system properties so it costs nothing when
 * unused.
 *
 * <p>A window's failure modes are visual and none of them throw. This renders the real window,
 * writes what came out to a PNG, prints a few facts about the scene, and exits — which is what the
 * CI smoke test and a headless review need, and what a unit test cannot do.
 *
 * <p>Run it through {@code scripts/dev-run.sh}, which can pass arbitrary {@code -D} options:
 * {@code scripts/dev-run.sh -Dtorrenta.capture=/tmp/shot.png}, or through the plugin with the
 * environment variable: {@code TORRENTA_CAPTURE=/tmp/shot.png ./mvnw javafx:run}.
 */
final class DevCapture {

    static final String CAPTURE_PROPERTY = "torrenta.capture";
    /** The same as the property, for launchers that cannot pass one ({@code mvn javafx:run}). */
    static final String CAPTURE_ENV = "TORRENTA_CAPTURE";

    static final String DELAY_PROPERTY = "torrenta.captureAfterMs";
    /** Comma-separated window actions run halfway through the delay; see MainWindow.runForCapture. */
    static final String ACTION_PROPERTY = "torrenta.captureAction";
    /**
     * {@code -Dtorrenta.captureLogProbe=true} pushes a warning and an uncaught exception through
     * the real logging path before the shot, to check the debug log is capturing rather than
     * merely present.
     */
    static final String LOG_PROBE_PROPERTY = "torrenta.captureLogProbe";

    private DevCapture() {}

    static boolean requested() {
        return target() != null;
    }

    private static String target() {
        return System.getProperty(CAPTURE_PROPERTY, System.getenv(CAPTURE_ENV));
    }

    /**
     * Waits for the first frames to paint and the engine to come up, then snapshots the scene and
     * exits.
     *
     * <p>The delay is the point: the renderer paints on the next animation frame rather than
     * synchronously, so capturing straight after {@code show()} photographs an empty window, and
     * the engine starts on a worker after the window is shown.
     */
    static void schedule(Stage stage, MainWindow window) {
        long delay = Long.getLong(DELAY_PROPERTY, 3000);
        String actions = System.getProperty(ACTION_PROPERTY);
        if (actions != null) {
            // Halfway: late enough for the engine and the first poll, early enough for the result
            // to be painted and polled again before the shot.
            PauseTransition act = new PauseTransition(Duration.millis(delay / 2));
            act.setOnFinished(e -> run(window, List.of(actions.split(","))));
            act.play();
        }
        PauseTransition settle = new PauseTransition(Duration.millis(delay));
        settle.setOnFinished(e -> {
            try {
                capture(stage, window, new File(target()));
            } catch (IOException | RuntimeException ex) {
                System.err.println("capture failed: " + ex);
            }
            // A modal dialog runs a nested event loop; exiting from inside it is "Key not
            // associated with a running event loop" and then a hard JVM abort on the way out.
            // Close it first, and leave on the next pulse once the loop has unwound.
            window.closeDialogsForCapture();
            Platform.runLater(Platform::exit);
        });
        settle.play();
    }

    /**
     * The actions in order; {@code wait:<ms>} puts the rest off by that long, so a window can be
     * hidden, left a while and brought back within one capture.
     */
    private static void run(MainWindow window, List<String> actions) {
        for (int i = 0; i < actions.size(); i++) {
            String action = actions.get(i).trim();
            if (action.startsWith("wait:")) {
                List<String> rest = actions.subList(i + 1, actions.size());
                PauseTransition later = new PauseTransition(Duration.millis(Long.parseLong(action.substring(5))));
                later.setOnFinished(e -> run(window, rest));
                later.play();
                return;
            }
            if (!action.isBlank()) window.runForCapture(action);
        }
    }

    private static void capture(Stage stage, MainWindow window, File out) throws IOException {
        // The Add dialog when one is open, so the dialog itself can be photographed.
        Scene scene = window.captureScene();
        WritableImage shot = scene.snapshot(null);
        int w = (int) shot.getWidth();
        int h = (int) shot.getHeight();
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader pixels = shot.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                image.setRGB(x, y, pixels.getArgb(x, y));
            }
        }
        ImageIO.write(image, "png", out);
        // Read by the smoke test; a screenshot alone proves only that a window appeared.
        System.out.println("capture: " + out + " " + w + "x" + h);
        System.out.println("capture: title=" + stage.getTitle());
        System.out.println("capture: style=" + stage.getStyle());
        System.out.println("capture: focus=" + scene.getFocusOwner());
        System.out.println("capture: engine=" + window.engineDescription());
        // The profile the engine was built from (never its password) and what it cannot do.
        System.out.println("capture: profile=" + window.profileDescription());
        System.out.println("capture: capabilities-missing=" + window.capabilitiesLine());
        System.out.println("capture: javafx=" + System.getProperty("javafx.runtime.version", "?"));
        System.out.println("capture: status=" + window.statusText());
        System.out.println("capture: statusbar=" + window.networkStatusText());
        System.out.println("capture: alt-speed=" + window.altSpeedText());
        for (String line : window.eventLines()) System.out.println("capture: event=" + line);
        if (!window.availableUpdateVersion().isEmpty())
            System.out.println("capture: update=" + window.availableUpdateVersion());
        if (!window.aboutBoundsForCapture().isEmpty())
            System.out.println("capture: about=" + window.aboutBoundsForCapture());
        if (scene != stage.getScene()) System.out.println("capture: scene=dialog");
        for (String line : window.menuLines()) System.out.println("capture: menu=" + line);
        // The backend that came up ("sni", "awt") or the reason none did, and the icon's line.
        System.out.println("capture: tray=" + window.trayDescription());
        System.out.println("capture: trayLine=" + window.trayLine());
        // False after a close-request with a tray to close to: the window is hidden, not gone.
        System.out.println("capture: showing=" + stage.isShowing());
        // The poll's drawing: ticks drawn and skipped off screen, catch-ups on the way back.
        System.out.println("capture: poll=" + window.pollDescription());
        // The desktop: the single-instance lock, the badge backend (or why none), what the handler
        // registration said, which open handlers are installed (macOS).
        System.out.println("capture: instance=" + window.instanceDescription());
        System.out.println("capture: badge=" + window.badgeDescription());
        System.out.println("capture: handler=" + window.handlerDescription());
        System.out.println("capture: openHandlers=" + window.openHandlersDescription());
        System.out.println("capture: autostart=" + window.autostartDescription());
        // What a dialog opened on a later pulse than the action shows now, for the hook to read.
        for (String line : window.lateLinesForCapture()) System.out.println("capture: " + line);
        if (Boolean.getBoolean(LOG_PROBE_PROPERTY)) probeDebugLog(window);
    }

    private static void probeDebugLog(MainWindow window) {
        java.util.logging.Logger.getLogger("com.torrenta.probe.Fake")
                .log(java.util.logging.Level.WARNING, "probe warning", new IllegalStateException("probe cause"));
        Thread thread = new Thread(
                () -> {
                    throw new IllegalArgumentException("probe uncaught");
                },
                "probe-thread");
        thread.start();
        try {
            thread.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        String captured = com.torrenta.ui.DebugLog.text();
        System.out.println("capture: debug-log chars=" + captured.length()
                + " warning=" + captured.contains("probe warning")
                + " cause=" + captured.contains("probe cause")
                + " uncaught=" + captured.contains("probe uncaught")
                + " file=" + com.torrenta.ui.DebugLog.file());
        // The echo hops to the FX thread (DIAG-04); this runs behind it.
        javafx.application.Platform.runLater(() -> System.out.println("capture: uncaught-echo=" + window.statusText()));
    }
}
