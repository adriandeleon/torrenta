package com.torrenta;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Phase marks of a start (PERF-19, Pauta 6.2.0): how long after the process began each phase ended,
 * in milliseconds: {@code main} (the launcher's entry), {@code prepared} (the settings read),
 * {@code window} (shown) and {@code first-paint} (its first frame laid out). The Debug Log gets them
 * on every start; {@code scripts/measure-startup.sh} has them written to a file
 * ({@code -Dtorrenta.startupMarks=<file>}, after which the app quits) over several cold launches and
 * takes the median of each.
 */
public final class StartupMarks {

    /** {@code -Dtorrenta.startupMarks=<file>}: write the marks there after the first paint, then quit. */
    public static final String PROPERTY = "torrenta.startupMarks";

    /** A phase and how long after the process began it ended. */
    public record Mark(String phase, long millis) {}

    private static final Instant START =
            ProcessHandle.current().info().startInstant().orElseGet(Instant::now);

    private static final List<Mark> MARKS = new ArrayList<>();

    private StartupMarks() {}

    /** Records the end of {@code phase} now. */
    public static synchronized void mark(String phase) {
        MARKS.add(new Mark(phase, Math.max(0, Instant.now().toEpochMilli() - START.toEpochMilli())));
    }

    public static synchronized List<Mark> marks() {
        return List.copyOf(MARKS);
    }

    /** {@code main 120 ms · prepared 340 ms · …}: the Debug Log's line. Pure. */
    public static String line(List<Mark> marks) {
        return marks.stream().map(m -> m.phase() + " " + m.millis() + " ms").collect(Collectors.joining(" · "));
    }

    /** {@code phase millis}, a line each: the file the measuring script reads. Pure. */
    public static String file(List<Mark> marks) {
        return marks.stream().map(m -> m.phase() + " " + m.millis() + "\n").collect(Collectors.joining());
    }
}
