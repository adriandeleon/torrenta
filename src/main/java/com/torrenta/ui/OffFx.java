package com.torrenta.ui;

import javafx.application.Platform;

/**
 * Work that must leave the FX thread (PERF-01): a file read or written, a disk looked at, a folder
 * listed. {@link #run} starts it on a virtual thread; {@link #back} hands its answer to the FX thread.
 * The window tests set {@link #inline}, as they set {@link Debounce#immediate}: both then run where
 * they are called, so a test that presses a button reads its outcome without waiting.
 */
final class OffFx {

    /** Runs the work inline, the window tests' setting; the application never sets it. */
    static volatile boolean inline;

    private OffFx() {}

    /** {@code work} on a virtual thread named {@code name}. */
    static void run(String name, Runnable work) {
        if (inline) work.run();
        else Thread.ofVirtual().name(name).start(work);
    }

    /** {@code then} on the FX thread, from the work {@link #run} started. */
    static void back(Runnable then) {
        if (inline && Platform.isFxApplicationThread()) then.run();
        else Platform.runLater(then);
    }
}
