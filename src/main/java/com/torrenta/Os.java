package com.torrenta;

import java.io.File;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * The one class that answers which OS Torrenta runs on (OS-02, Pauta 6.2.0), and the only one that
 * reads {@code os.name}. Every other class asks it: {@link #isWindows}, {@link #isMac}, {@link
 * #isLinux} for a decision, {@link #parse} for a helper that is handed a name to stay testable,
 * {@link #description} for About and a problem report.
 *
 * <p>A test can run as any OS through {@link #overrideForTest} (OS-03): every answer, the name
 * {@link #name} hands to those helpers included, is then the overridden one's.
 */
public final class Os {

    /** The three Torrenta is built for; anything that is neither Windows nor macOS runs as Linux. */
    public enum Kind {
        WINDOWS("Windows 11"),
        MAC("Mac OS X"),
        LINUX("Linux");

        /** What {@code os.name} says on that OS, for the helpers that take a name. */
        private final String osName;

        Kind(String osName) {
            this.osName = osName;
        }
    }

    private static volatile @Nullable Kind override;

    private Os() {}

    /** Pure: the OS a value of {@code os.name} names. macOS before Windows: "Darwin" contains "win". */
    public static Kind parse(@Nullable String osName) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.startsWith("mac") || os.contains("darwin") || os.contains("os x")) return Kind.MAC;
        if (os.contains("win")) return Kind.WINDOWS;
        return Kind.LINUX;
    }

    /**
     * Pure: whether {@code osName} is Linux itself, not another Unix that runs as Linux here: what
     * the engine's native library is built for.
     */
    public static boolean isLinuxItself(@Nullable String osName) {
        return osName != null && osName.toLowerCase(Locale.ROOT).contains("linux");
    }

    /** The OS this run is on, or the one a test asked for. */
    public static Kind kind() {
        Kind forced = override;
        return forced != null ? forced : parse(System.getProperty("os.name"));
    }

    public static boolean isWindows() {
        return kind() == Kind.WINDOWS;
    }

    public static boolean isMac() {
        return kind() == Kind.MAC;
    }

    public static boolean isLinux() {
        return kind() == Kind.LINUX;
    }

    /**
     * {@code os.name}, for a helper that takes the name so its tests can hand it another; under an
     * override, that OS's own name.
     */
    public static String name() {
        Kind forced = override;
        return forced != null ? forced.osName : System.getProperty("os.name", "");
    }

    /** What About and a problem report say: the name, its version and the processor. */
    public static String description() {
        return name() + " " + System.getProperty("os.version", "?") + " (" + System.getProperty("os.arch", "?") + ")";
    }

    /** The null device, for a child's standard input: {@code NUL} on Windows, {@code /dev/null} elsewhere. */
    public static File nullDevice() {
        return new File(isWindows() ? "NUL" : "/dev/null");
    }

    /** Tests only: answer as {@code kind} until {@link #clearOverride}. */
    public static void overrideForTest(Kind kind) {
        override = kind;
    }

    public static void clearOverride() {
        override = null;
    }
}
