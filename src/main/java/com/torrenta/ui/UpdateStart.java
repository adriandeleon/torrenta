package com.torrenta.ui;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import com.torrenta.update.UpdateCheck;

/**
 * When the automatic update check runs (DIAG-05, Pauta 6.2.0): {@link #AFTER_FIRST_FRAME} after
 * the window's first frame, once for the whole process however many windows open, not when the
 * last check was less than a day ago, and never with the setting off. A check the person asks for
 * runs when asked, past all of this.
 */
final class UpdateStart {

    /** How long after the first frame: the start is the window's, not the network's. */
    static final Duration AFTER_FIRST_FRAME = Duration.ofSeconds(5);

    private static final AtomicBoolean CLAIMED = new AtomicBoolean();

    private UpdateStart() {}

    /**
     * Whether this window checks now: the setting on, a day since {@code lastCheckMs}, and no
     * window of this process has checked yet (the first to ask claims it).
     */
    static boolean due(boolean enabled, long lastCheckMs, long nowMs) {
        if (!enabled) return false;
        if (!UpdateCheck.isDue(lastCheckMs, nowMs, UpdateCheck.DEFAULT_INTERVAL_MS)) return false;
        return CLAIMED.compareAndSet(false, true);
    }

    /** Tests only: as if the process had just started. */
    static void resetForTest() {
        CLAIMED.set(false);
    }
}
