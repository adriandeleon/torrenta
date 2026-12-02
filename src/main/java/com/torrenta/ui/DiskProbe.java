package com.torrenta.ui;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * A dialog's look at the disk under a folder being typed, off the FX thread (PERF-01): the folder's
 * ancestors stat'ed and its volume read on a virtual thread, the answer handed back on the FX thread
 * only while it is still the latest asked for, so typing never waits for a disk and a slow answer
 * never overwrites a newer one. FX thread.
 */
final class DiskProbe<T> {

    private final Function<Path, T> look;
    private long generation;

    /** {@code look} reads the disk for a folder, on the probe's thread (FreeSpace's, usually). */
    DiskProbe(Function<Path, T> look) {
        this.look = look;
    }

    /** Looks at {@code folder}, or answers {@code none} at once for none; {@code then} gets the answer. */
    void probe(@Nullable Path folder, T none, Consumer<T> then) {
        long mine = ++generation;
        if (folder == null) {
            then.accept(none);
            return;
        }
        OffFx.run("disk-probe", () -> {
            T found = look.apply(folder);
            OffFx.back(() -> {
                if (mine == generation) then.accept(found);
            });
        });
    }
}
