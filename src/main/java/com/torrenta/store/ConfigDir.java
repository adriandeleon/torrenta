package com.torrenta.store;

import java.nio.file.Path;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Where Torrenta keeps its files: settings, resume data, the unpacked engine.
 *
 * <p>{@code ~/.torrenta}, as Termina uses {@code ~/.termina}: one folder, the same on every
 * platform, easy to find and easy to delete. Overridden by {@code --config-dir} first, {@code
 * --dev} ({@code ~/.torrenta-dev}) second and the {@value #ENV} environment variable third, so a
 * dev run, a capture or a test never touches the real one (SET-07, CLI-02, Pauta 6.2.0). No branch
 * on the OS: the same folder on Windows, macOS and Linux.
 */
public final class ConfigDir {

    public static final String ENV = "TORRENTA_CONFIG_DIR";
    public static final String FOLDER = ".torrenta";
    public static final String DEV_FOLDER = ".torrenta-dev";

    private ConfigDir() {}

    public static Path resolve(@Nullable String commandLineOverride, boolean dev) {
        return resolve(commandLineOverride, dev, System.getenv(), System.getProperty("user.home"));
    }

    /** Pure, so the precedence is testable. */
    static Path resolve(@Nullable String commandLineOverride, boolean dev, Map<String, String> env, String userHome) {
        if (commandLineOverride != null && !commandLineOverride.isBlank()) {
            return Path.of(commandLineOverride).toAbsolutePath();
        }
        if (dev) return Path.of(userHome, DEV_FOLDER);
        String fromEnv = env.get(ENV);
        if (fromEnv != null && !fromEnv.isBlank()) return Path.of(fromEnv).toAbsolutePath();
        return Path.of(userHome, FOLDER);
    }
}
