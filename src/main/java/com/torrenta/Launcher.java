package com.torrenta;

/**
 * The entry point, and not the {@code Application} subclass (PERF-16, Pauta 6.2.0): the Java launcher
 * starts the toolkit before the {@code main} of an {@code Application} subclass runs, so from there
 * {@code --help} brought the toolkit up and the settings could not be read while it started. From here
 * {@link App#run} answers the command line, starts the config read on its own thread, and only then
 * launches {@link App}.
 */
public final class Launcher {

    private Launcher() {}

    public static void main(String[] args) {
        StartupMarks.mark("main"); // PERF-19
        App.run(args);
    }
}
