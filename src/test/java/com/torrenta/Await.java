package com.torrenta;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

/**
 * How a test waits (QUAL-07, Pauta 6.2.0): on a condition, bounded, never a fixed sleep that hopes
 * the work is done. What the test owns it waits on with a latch; what it cannot hook (libtorrent's
 * alert thread, a daemon, curl) it looks at again until the condition holds or the time is up,
 * failing with what it waited for. {@code NoSleepTest} keeps {@code Thread.sleep} out of the tests.
 */
public final class Await {

    /** A condition that may ask something that throws. */
    @FunctionalInterface
    public interface Check {
        boolean test() throws Exception;
    }

    /** How long between two looks at a condition. */
    private static final Duration LOOK = Duration.ofMillis(20);

    private Await() {}

    /** Waits until {@code condition} holds; fails with {@code what} once {@code timeout} has passed. */
    public static void until(String what, Duration timeout, Check condition) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!test(what, condition)) {
            if (System.nanoTime() > deadline) throw new AssertionError("timed out waiting for: " + what);
            look(LOOK.toMillis());
        }
    }

    /**
     * That {@code condition} holds at every look for the whole of {@code window}: the shape of "nothing
     * happens", looked at all along rather than once at the end of a sleep.
     */
    public static void holds(String what, Duration window, Check condition) {
        long end = System.nanoTime() + window.toNanos();
        do {
            if (!test(what, condition)) throw new AssertionError("no longer holds: " + what);
            look(LOOK.toMillis());
        } while (System.nanoTime() < end);
        if (!test(what, condition)) throw new AssertionError("no longer holds: " + what);
    }

    /**
     * The pause between two looks of a bounded loop that acts between them (dials a peer, asks the
     * DHT again): the loop's own condition and deadline are what end it.
     */
    public static void look(long millis) {
        LockSupport.parkNanos(Duration.ofMillis(millis).toNanos());
        if (Thread.interrupted()) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting");
        }
    }

    private static boolean test(String what, Check condition) {
        try {
            return condition.test();
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Exception e) {
            throw new AssertionError("failed while waiting for: " + what, e);
        }
    }
}
