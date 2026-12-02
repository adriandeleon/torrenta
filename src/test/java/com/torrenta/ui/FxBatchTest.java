package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A burst is one hand-over, in order, and two hand-overs are a frame apart at least (PERF-07). */
class FxBatchTest {

    @Test
    void aBurstIsOneHandOverInOrder() {
        List<Runnable> handed = new ArrayList<>();
        List<List<Integer>> drained = new ArrayList<>();
        AtomicLong now = new AtomicLong(1_000);
        FxBatch<Integer> batch = new FxBatch<>(drained::add, handed::add, now::get);
        for (int i = 0; i < 1000; i++) batch.add(i);
        assertEquals(1, handed.size(), "one runLater for a thousand items");
        handed.getFirst().run();
        assertEquals(1, drained.size());
        assertEquals(1000, drained.getFirst().size());
        assertEquals(0, drained.getFirst().getFirst());
        assertEquals(999, drained.getFirst().getLast());
    }

    @Test
    void theNextBatchWaitsAFrameAfterTheLast() throws Exception {
        List<Runnable> handed = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<List<Integer>> drained = new ArrayList<>();
        AtomicLong now = new AtomicLong(1_000);
        FxBatch<Integer> batch = new FxBatch<>(drained::add, handed::add, now::get);
        batch.add(1);
        handed.getFirst().run(); // drained at 1000
        batch.add(2); // within the frame: scheduled for later, not handed over now
        assertEquals(1, handed.size());
        long deadline = System.currentTimeMillis() + 2000;
        while (handed.size() < 2 && System.currentTimeMillis() < deadline) Thread.onSpinWait();
        assertEquals(2, handed.size(), "handed over once the frame has passed");
        handed.get(1).run();
        assertEquals(List.of(List.of(1), List.of(2)), drained);
    }
}
