package com.torrenta.ui;

import java.io.File;
import java.util.function.Consumer;

import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import org.jspecify.annotations.Nullable;

/**
 * A folder picker opened where the typed folder is, or the nearest folder above it that exists:
 * that nearest folder is found on a virtual thread (PERF-01: a stat per level is a disk's to answer),
 * and the picker opens back on the FX thread. Every Browse… beside a folder field comes here.
 */
final class FolderChooser {

    private FolderChooser() {}

    /** Opens the picker titled {@code title} at {@code typed}'s nearest folder; {@code chosen} gets the pick. */
    static void pick(@Nullable Window owner, String title, String typed, Consumer<File> chosen) {
        String text = typed == null ? "" : typed.trim();
        OffFx.run("folder-chooser", () -> {
            File start = nearest(text);
            OffFx.back(() -> {
                DirectoryChooser chooser = new DirectoryChooser();
                chooser.setTitle(title);
                if (start != null) chooser.setInitialDirectory(start);
                File picked = chooser.showDialog(owner);
                if (picked != null) chosen.accept(picked);
            });
        });
    }

    /** {@code text}'s folder, or the nearest one above it that exists; null for none. Blocking. */
    static @Nullable File nearest(String text) {
        if (text.isEmpty()) return null;
        File current = new File(text);
        while (current != null && !current.isDirectory()) current = current.getParentFile();
        return current;
    }
}
