package com.torrenta.webapi;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Failed logins by address: the fifth in a row bans the address for an hour, a good login clears
 * its count. qBittorrent's rule. Thread-safe; the clock is the caller's, so it is tested.
 */
public final class LoginGuard {

    /** Failures in a row that ban. */
    public static final int MAX_FAILURES = 5;

    /** How long a ban lasts. */
    public static final long BAN_MILLIS = 60 * 60 * 1000;

    /**
     * Addresses remembered at most (PERF-11): a spray of addresses must not grow the map for the
     * life of the process. Past it, a lapsed ban goes first, then the address heard from longest ago.
     */
    public static final int MAX_ADDRESSES = 10_000;

    private record Count(int failures, long bannedUntil) {}

    /** In order of the last failure, oldest first. */
    private final Map<String, Count> counts = new LinkedHashMap<>(16, 0.75f, true);

    /** Whether {@code address} may try now. */
    public synchronized boolean allowed(String address, long now) {
        Count c = counts.get(address);
        if (c == null || c.bannedUntil() == 0) return true;
        if (now < c.bannedUntil()) return false;
        counts.remove(address);
        return true;
    }

    /** A wrong user or password from {@code address}; true when this one banned it. */
    public synchronized boolean failed(String address, long now) {
        Count c = counts.getOrDefault(address, new Count(0, 0));
        int failures = c.failures() + 1;
        boolean ban = failures >= MAX_FAILURES;
        counts.put(address, new Count(failures, ban ? now + BAN_MILLIS : 0));
        if (counts.size() > MAX_ADDRESSES) trim(now);
        return ban;
    }

    /** Lapsed bans out first, then the oldest until the cap holds. */
    private void trim(long now) {
        counts.values().removeIf(c -> c.bannedUntil() != 0 && now >= c.bannedUntil());
        Iterator<String> oldest = counts.keySet().iterator();
        while (counts.size() > MAX_ADDRESSES && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }

    /** How many addresses are remembered: the test's. */
    synchronized int size() {
        return counts.size();
    }

    /** A good login from {@code address}: its count starts over. */
    public synchronized void succeeded(String address) {
        counts.remove(address);
    }
}
