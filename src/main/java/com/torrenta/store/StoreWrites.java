package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The JSON stores' file writes, on a thread of their own (PERF-01): a store changes its state at once
 * and hands the file's text here, made on this thread from a copy, so whoever changed it (the FX
 * thread among them) never waits for a disk. Writes to one file keep their order and a burst is one
 * write, the last; each is beside the file and moved into place. {@link #flush} waits for what is
 * queued: the quit, the headless hook, an export and a test that reads a file back call it.
 */
public final class StoreWrites {

    private static final Logger LOG = Logger.getLogger(StoreWrites.class.getName());

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "store-write");
        t.setDaemon(true);
        return t;
    });

    /** How a file is written: beside it and moved into place, or owner-only too (the profiles). */
    @FunctionalInterface
    public interface Writer {
        void write(Path file, String text) throws IOException;
    }

    private record Job(Supplier<String> text, Writer writer) {}

    /** The text each file is waiting to have, the latest asked for. */
    private static final Map<Path, Job> PENDING = new LinkedHashMap<>();

    /** Writes inline and throws what failed: the window tests' setting, as they set the UI's inline work. */
    public static volatile boolean inline;

    /** Told of a write that failed, off the caller's thread: the window says it on the status bar. */
    private static volatile java.util.function.Consumer<String> onFailure = file -> {};

    private StoreWrites() {}

    /** Who hears that a file could not be written: its path and the reason. */
    public static void setOnFailure(java.util.function.Consumer<String> listener) {
        onFailure = listener;
    }

    /** Writes {@code text} (made on the writer's thread) to {@code file} soon; any thread. */
    public static void later(Path file, Supplier<String> text) throws IOException {
        later(file, text, StoreWrites::write);
    }

    /** As {@link #later(Path, Supplier)}, written by {@code writer}. */
    public static synchronized void later(Path file, Supplier<String> text, Writer writer) throws IOException {
        if (inline) {
            writer.write(file, text.get());
            return;
        }
        // A drain per write: one queued while another drains finds an empty map and returns, so no
        // write is ever left waiting for the next.
        boolean first = PENDING.put(file, new Job(text, writer)) == null;
        if (first) WRITER.submit(StoreWrites::drain);
    }

    private static void drain() {
        while (true) {
            Map.Entry<Path, Job> next;
            synchronized (StoreWrites.class) {
                var it = PENDING.entrySet().iterator();
                if (!it.hasNext()) return;
                next = it.next();
                it.remove();
            }
            try {
                Job job = next.getValue();
                job.writer().write(next.getKey(), job.text().get());
            } catch (IOException | RuntimeException e) {
                LOG.log(Level.WARNING, "Could not write " + next.getKey(), e);
                onFailure.accept(next.getKey() + ": " + e.getMessage());
            }
        }
    }

    /** Waits, up to five seconds, for every write queued so far; never on the FX thread but at a test. */
    public static void flush() {
        Future<?> wait = WRITER.submit(() -> {});
        try {
            wait.get(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            LOG.log(Level.WARNING, "The store writes did not finish", e);
        }
    }

    /** Written beside the file and moved into place, so a crash mid-write never truncates it. */
    static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".part");
        try {
            Files.writeString(tmp, text);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
