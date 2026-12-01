package com.torrenta.ui;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The automatic update check: after the first frame, once a process, a day apart, never when off (DIAG-05). */
class UpdateStartTest {

    private static final long DAY = Duration.ofDays(1).toMillis();

    @AfterEach
    void fresh() {
        UpdateStart.resetForTest();
    }

    @Test
    void itWaitsAtLeastThreeSecondsAfterTheFirstFrame() {
        assertTrue(UpdateStart.AFTER_FIRST_FRAME.compareTo(Duration.ofSeconds(3)) >= 0);
    }

    @Test
    void theFirstWindowChecksAndNoOtherThisProcess() {
        UpdateStart.resetForTest();
        assertTrue(UpdateStart.due(true, 0, 10 * DAY));
        assertFalse(UpdateStart.due(true, 0, 10 * DAY), "a second window does not check again");
    }

    @Test
    void notWhenOffAndNotWithinADay() {
        UpdateStart.resetForTest();
        assertFalse(UpdateStart.due(false, 0, 10 * DAY), "the setting off");
        assertFalse(UpdateStart.due(true, 10 * DAY - 1000, 10 * DAY), "checked less than a day ago");
        assertTrue(UpdateStart.due(true, 8 * DAY, 10 * DAY), "a skip does not use up the process's check");
    }
}
