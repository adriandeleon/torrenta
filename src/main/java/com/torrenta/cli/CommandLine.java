package com.torrenta.cli;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * The command line: {@code --help}, {@code --version}, {@code --report}, {@code --config-dir},
 * {@code --dev} ({@code ~/.torrenta-dev}), {@code --headless}, {@code --set-remote-password} (a
 * headless server has no Settings window to set it in), {@code --simple} (Simple mode for this
 * session, the saved switch untouched), {@code --new-instance} (CLI-03: a second process rather than
 * the hand-off to the one running), and anything else is a torrent to add — a {@code .torrent}
 * path or a {@code magnet:} link.
 *
 * <p>An option it does not know, with one dash or two, is an error (CLI-12, Pauta 6.2.0): a
 * mistyped {@code --config-dir} must not start on the real settings. A lone {@code -} and every
 * argument after {@code --} are inputs, whatever they start with. The JVM options a launcher can
 * leave among the arguments ({@link #LAUNCHER_OPTIONS}) are skipped with their values, in either
 * form.
 *
 * <p>Pure parsing with no side effects, so it is fully testable and can run before the toolkit.
 */
public record CommandLine(
        boolean help,
        boolean version,
        boolean report,
        boolean headless,
        boolean setRemotePassword,
        boolean simple,
        boolean minimized,
        boolean newInstance,
        boolean dev,
        @Nullable String configDir,
        List<String> inputs,
        @Nullable String error) {

    /** The JVM options a launcher can leave among the program's arguments, each with a value. */
    public static final List<String> LAUNCHER_OPTIONS = List.of("--add-exports", "--add-opens", "-p");

    public static CommandLine parse(String... args) {
        boolean help = false;
        boolean version = false;
        boolean report = false;
        boolean headless = false;
        boolean setRemotePassword = false;
        boolean simple = false;
        boolean minimized = false;
        boolean newInstance = false;
        boolean dev = false;
        String configDir = null;
        List<String> inputs = new ArrayList<>();
        boolean onlyInputs = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (onlyInputs) {
                inputs.add(arg);
                continue;
            }
            if (LAUNCHER_OPTIONS.contains(arg)) {
                i++; // its value, never an input
                continue;
            }
            if (LAUNCHER_OPTIONS.stream().anyMatch(o -> arg.startsWith(o + "="))) continue;
            switch (arg) {
                case "--" -> onlyInputs = true;
                case "-" -> inputs.add(arg);
                case "--dev" -> dev = true;
                case "-h", "--help" -> help = true;
                case "-v", "-V", "--version" -> version = true;
                case "--report" -> report = true;
                case "--headless" -> headless = true;
                case "--set-remote-password" -> setRemotePassword = true;
                case "--simple" -> simple = true;
                case "--minimized" -> minimized = true;
                case "--new-instance" -> newInstance = true;
                case "--config-dir" -> {
                    if (i + 1 >= args.length) return error("--config-dir needs a directory");
                    configDir = args[++i];
                }
                default -> {
                    if (arg.startsWith("--config-dir=")) {
                        configDir = arg.substring("--config-dir=".length());
                        if (configDir.isEmpty()) return error("--config-dir needs a directory");
                    } else if (arg.startsWith("-") && !isMagnet(arg)) {
                        return error("unknown option '" + arg + "'");
                    } else {
                        inputs.add(arg);
                    }
                }
            }
        }
        return new CommandLine(
                help,
                version,
                report,
                headless,
                setRemotePassword,
                simple,
                minimized,
                newInstance,
                dev,
                configDir,
                List.copyOf(inputs),
                null);
    }

    private static CommandLine error(String message) {
        return new CommandLine(false, false, false, false, false, false, false, false, false, null, List.of(), message);
    }

    /** True when the application should come up; false when an option answered and stopped. */
    public boolean shouldRun() {
        return !help && !version && !report && error == null;
    }

    /** The packaged image's headless launcher, beside the window's: {@code bin/torrenta-nox}. */
    public static final String HEADLESS_LAUNCHER = "torrenta-nox";

    /**
     * Whether the run is headless: asked for, or started by the headless launcher. jpackage hands a
     * launcher's own {@code arguments} only when the person gives none, so {@code torrenta-nox
     * --config-dir …} arrives without {@code --headless}; the launcher's path ({@code
     * jpackage.app-path}, set by every jpackage launcher) says which one it was. Pure.
     */
    public boolean headless(String launcherPath) {
        if (headless) return true;
        if (launcherPath == null || launcherPath.isBlank()) return false;
        // Either separator, so the rule reads the same whatever the OS it is tested on.
        int slash = Math.max(launcherPath.lastIndexOf('/'), launcherPath.lastIndexOf('\\'));
        String name = launcherPath.substring(slash + 1).toLowerCase(java.util.Locale.ROOT);
        return name.equals(HEADLESS_LAUNCHER) || name.equals(HEADLESS_LAUNCHER + ".exe");
    }

    public static boolean isMagnet(String input) {
        return input.regionMatches(true, 0, "magnet:", 0, "magnet:".length());
    }

    public static String usage(String launchName) {
        return """
                Usage: %s [options] [--] [torrent-file | magnet-link]...

                Options:
                  -h, --help             Show this help and exit
                  -v, --version          Print the version and exit
                      --report           Write a problem report (system details and the last two
                                         session logs, redacted) to the current folder and open
                                         a GitHub issue for it, without starting Torrenta
                      --config-dir DIR   Keep settings and resume data in DIR (default ~/.torrenta,
                                         or $TORRENTA_CONFIG_DIR when it is set)
                      --dev              Keep them in ~/.torrenta-dev, apart from the real ones
                      --headless         Run without a window: add what arrives without asking, log
                                         to stdout, stop on SIGTERM
                      --simple           Start in Simple mode, the essentials only, for this
                                         session; the saved setting is left as it is
                      --minimized        Start behind the tray icon (minimised where there is no
                                         tray), as a start at login does
                      --new-instance     Start another Torrenta rather than handing what is on the
                                         command line to the one running; give it its own
                                         --config-dir, or the two write over each other
                      --set-remote-password
                                         Read a password for Remote access from the terminal (or
                                         a line of stdin), keep its hash in the settings and exit
                  --                     Everything after it is a torrent file, even one whose
                                         name starts with a dash
                """.formatted(launchName).stripTrailing();
    }
}
