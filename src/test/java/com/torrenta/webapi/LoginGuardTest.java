package com.torrenta.webapi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Five failures ban an hour; the addresses remembered are capped, the newest kept (PERF-11). */
class LoginGuardTest {

    @Test
    void theFifthFailureInARowBansForAnHourAndAGoodLoginClears() {
        LoginGuard guard = new LoginGuard();
        for (int i = 1; i < LoginGuard.MAX_FAILURES; i++) assertFalse(guard.failed("1.2.3.4", 0));
        assertTrue(guard.failed("1.2.3.4", 0));
        assertFalse(guard.allowed("1.2.3.4", LoginGuard.BAN_MILLIS - 1));
        assertTrue(guard.allowed("1.2.3.4", LoginGuard.BAN_MILLIS));
        guard.failed("5.6.7.8", 0);
        guard.succeeded("5.6.7.8");
        assertEquals(0, guard.size());
    }

    @Test
    void aSprayOfAddressesIsCappedAndTheNewestKept() {
        LoginGuard guard = new LoginGuard();
        for (int i = 0; i < LoginGuard.MAX_ADDRESSES + 500; i++) guard.failed("10.0." + (i / 256) + "." + (i % 256), i);
        assertEquals(LoginGuard.MAX_ADDRESSES, guard.size());
        // The newest still counts: four more failures ban it.
        String newest =
                "10.0." + ((LoginGuard.MAX_ADDRESSES + 499) / 256) + "." + ((LoginGuard.MAX_ADDRESSES + 499) % 256);
        for (int i = 1; i < LoginGuard.MAX_FAILURES - 1; i++) guard.failed(newest, 0);
        assertTrue(guard.failed(newest, 0));
    }
}
