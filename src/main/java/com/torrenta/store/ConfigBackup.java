package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A config file that will not decode is kept beside itself as {@code <name>.corrupt.bak} before
 * its defaults load (Pauta SET-11, Editora's name). The next save writes the file again from the
 * defaults, so without the copy a typo in a hand edit cost every setting in it.
 */
public final class ConfigBackup {

    private static final Logger LOG = Logger.getLogger(ConfigBackup.class.getName());

    public static final String SUFFIX = ".corrupt.bak";

    private ConfigBackup() {}

    /** Where {@code file}'s copy goes. */
    public static Path backupOf(Path file) {
        return file.resolveSibling(file.getFileName() + SUFFIX);
    }

    /**
     * Copies {@code file} to {@link #backupOf} (over an older one: the newest bad file is the one a
     * person wants back) and logs where; a copy that fails is logged too, never thrown, since the
     * caller is a load that must not stop the start.
     */
    public static void keepCorrupt(Path file, Exception why) {
        // Not corrupt, newer: kept under the version that wrote it (SET-10).
        if (why instanceof ConfigSchema.NewerThanThisBuild newer) {
            ConfigSchema.keepNewer(file, newer.version());
            return;
        }
        Path backup = backupOf(file);
        try {
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            LOG.log(Level.WARNING, "Could not decode " + file + "; kept as " + backup + ", defaults load", why);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Could not decode " + file + ", nor keep a copy of it; defaults load", why);
        }
    }
}
