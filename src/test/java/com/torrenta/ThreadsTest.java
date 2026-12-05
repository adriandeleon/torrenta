package com.torrenta;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PERF-04 (Pauta 6.2.0): every thread the app starts has a name, and every platform thread is a
 * daemon, so a thread dump says what runs and no stray worker keeps the process alive. Read off the
 * sources: a {@code Thread.ofPlatform()} chain says {@code daemon()} and {@code name(…)}, a
 * {@code new Thread(…, "name")} is followed by {@code setDaemon(true)}, a virtual thread is named,
 * and every executor is built with a factory.
 */
class ThreadsTest {

    /**
     * The two that must not be daemons: the quit thread ends in {@code System.exit} after the last
     * writes, and a daemon one would let the JVM end first; a shutdown hook is never started by us.
     */
    private static final List<String> NOT_DAEMONS = List.of("name(\"quit\")", "addShutdownHook(new Thread(");

    private static final Pattern PLATFORM = Pattern.compile("Thread\\.ofPlatform\\(\\)");
    private static final Pattern VIRTUAL = Pattern.compile("Thread\\.ofVirtual\\(\\)");
    private static final Pattern NEW_THREAD = Pattern.compile("new Thread\\(");
    private static final Pattern EXECUTOR =
            Pattern.compile("Executors\\.new(SingleThreadExecutor|SingleThreadScheduledExecutor|"
                    + "FixedThreadPool|CachedThreadPool|ScheduledThreadPool|WorkStealingPool)\\(\\s*\\)");

    @Test
    void everyThreadIsNamedAndEveryPlatformThreadADaemon() {
        List<String> wrong = new ArrayList<>();
        for (Path file : sources()) {
            String text = read(file);
            String name = file.toString();
            Matcher m = PLATFORM.matcher(text);
            while (m.find()) {
                String chain = chain(text, m.start());
                if (!chain.contains(".name(")) wrong.add(name + ": unnamed platform thread: " + chain);
                if (!chain.contains(".daemon()") && NOT_DAEMONS.stream().noneMatch(chain::contains))
                    wrong.add(name + ": platform thread not a daemon: " + chain);
            }
            m = VIRTUAL.matcher(text);
            while (m.find()) {
                String chain = chain(text, m.start());
                if (!chain.contains(".name(")) wrong.add(name + ": unnamed virtual thread: " + chain);
            }
            m = NEW_THREAD.matcher(text);
            while (m.find()) {
                String around = text.substring(Math.max(0, m.start() - 40), Math.min(text.length(), m.start() + 900));
                if (NOT_DAEMONS.stream().anyMatch(around::contains)) continue;
                if (!around.contains("setDaemon(true)"))
                    wrong.add(name + ": new Thread without setDaemon(true) at " + line(text, m.start()));
                if (!Pattern.compile("new Thread\\([^;]*\"[\\w-]+\"\\s*\\)")
                        .matcher(around)
                        .find()) wrong.add(name + ": new Thread without a name at " + line(text, m.start()));
            }
            if (text.contains("Thread.startVirtualThread("))
                wrong.add(name + ": Thread.startVirtualThread makes an unnamed thread");
            m = EXECUTOR.matcher(text);
            while (m.find()) wrong.add(name + ": executor without a thread factory at " + line(text, m.start()));
        }
        assertEquals(List.of(), wrong);
    }

    @Test
    void theSweepSeesTheSources() {
        assertTrue(sources().size() > 300, "the main sources were found");
    }

    /** From {@code start} to the call that makes the thread: {@code start(}, {@code unstarted(} or {@code factory()}. */
    private static String chain(String text, int start) {
        int end = text.length();
        for (String stop : List.of(".start(", ".unstarted(", ".factory()")) {
            int at = text.indexOf(stop, start);
            if (at >= 0) end = Math.min(end, at + stop.length());
        }
        return text.substring(start, end).replaceAll("\\s+", "");
    }

    private static int line(String text, int at) {
        return (int) text.substring(0, at).chars().filter(c -> c == '\n').count() + 1;
    }

    private static List<Path> sources() {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            return files.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
