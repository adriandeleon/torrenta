package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * A stream handed to the FX thread in batches (PERF-07, Pauta 6.2.0): any thread {@link #add}s, the
 * FX thread drains what has gathered, at most once every {@link #MIN_GAP_MS}, never one {@code
 * runLater} per item. Log records, engine events and a command's output lines arrive at their
 * source's pace, and a burst of a thousand is one hand-over, not a thousand.
 */
final class FxBatch<T> {

    /** The shortest time between two drains: a frame. */
    static final long MIN_GAP_MS = 16;

    private static final ScheduledExecutorService DELAYS = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("fx-batch").factory());

    private final Consumer<List<T>> drain;
    private final Consumer<Runnable> fxThread;
    private final LongSupplier clockMs;
    private final List<T> buffer = new ArrayList<>();
    private boolean scheduled;
    private long lastDrain = Long.MIN_VALUE / 2;

    /** Drains through {@code drain} on the FX thread. */
    FxBatch(Consumer<List<T>> drain) {
        this(drain, javafx.application.Platform::runLater, System::currentTimeMillis);
    }

    /** The same with the hop and the clock given: the tests'. */
    FxBatch(Consumer<List<T>> drain, Consumer<Runnable> fxThread, LongSupplier clockMs) {
        this.drain = drain;
        this.fxThread = fxThread;
        this.clockMs = clockMs;
    }

    /** Any thread: {@code item} joins the next batch, which is scheduled if none is yet. */
    void add(T item) {
        long wait;
        synchronized (this) {
            buffer.add(item);
            if (scheduled) return;
            scheduled = true;
            wait = Math.max(0, lastDrain + MIN_GAP_MS - clockMs.getAsLong());
        }
        if (wait == 0) fxThread.accept(this::drainNow);
        else DELAYS.schedule(() -> fxThread.accept(this::drainNow), wait, TimeUnit.MILLISECONDS);
    }

    private void drainNow() {
        List<T> items;
        synchronized (this) {
            items = List.copyOf(buffer);
            buffer.clear();
            scheduled = false;
            lastDrain = clockMs.getAsLong();
        }
        if (!items.isEmpty()) drain.accept(items);
    }
}
