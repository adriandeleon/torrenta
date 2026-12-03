package com.torrenta.ui;

import java.util.List;

import com.torrenta.session.SpeedHistory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** ACC-03, ACC-06 and ACC-09's rules (Pauta 6.2.0), without a window. */
class AccessibilityPureTest {

    /** ACC-06: the next region round the window, those hidden skipped. */
    @Test
    void theRegionsStepRoundTheShownOnes() {
        boolean[] all = {true, true, true};
        assertEquals(1, FocusRegions.step(all, 0, 1));
        assertEquals(2, FocusRegions.step(all, 1, 1));
        assertEquals(0, FocusRegions.step(all, 2, 1), "round again");
        assertEquals(2, FocusRegions.step(all, 0, -1), "and backwards");
        boolean[] noSidebar = {false, true, true};
        assertEquals(1, FocusRegions.step(noSidebar, 2, 1), "the hidden sidebar skipped");
        assertEquals(2, FocusRegions.step(noSidebar, 1, -1));
        assertEquals(1, FocusRegions.step(new boolean[] {false, true, false}, 1, 1), "nowhere else to go");
    }

    /** ACC-09: Windows' high-contrast mode wins over any setting while it is on. */
    @Test
    void theHighContrastModeWinsWhileItIsOn() {
        assertEquals(Theme.HIGH_CONTRAST, Theme.forSetting("nord-light", false, true));
        assertEquals(Theme.HIGH_CONTRAST, Theme.forSetting(Theme.SYSTEM, true, true));
        assertEquals(Theme.NORD_LIGHT, Theme.forSetting("nord-light", false, false));
        assertEquals(Theme.EDITORA_DARK, Theme.forSetting(Theme.SYSTEM, true, false));
        assertEquals("Windows.SPI.HighContrast", Theme.WINDOWS_HIGH_CONTRAST);
        assertEquals(Theme.HIGH_CONTRAST, Theme.byId("high-contrast", Theme.DEFAULT), "the picker offers it too");
    }

    /** ACC-03: the pieces map and the speed lines say what they draw. */
    @Test
    void theCanvasesSayWhatTheyDraw() {
        boolean[] have = {true, true, false, false, false};
        int[] availability = {1, 1, 0, 2, 0};
        boolean[] skipped = {false, false, false, false, true};
        assertEquals(
                "2 of 5 pieces here; 1 missing pieces that no connected peer has",
                PieceStrip.spoken(have, availability, skipped));
        assertEquals(
                "0 of 3 pieces here; 0 missing pieces that no connected peer has",
                PieceStrip.spoken(new boolean[3], new int[0], new boolean[0]),
                "no counts, no claim that nobody has them");

        List<SpeedHistory.Sample> samples = List.of(
                new SpeedHistory.Sample(1, 5_000, 0),
                new SpeedHistory.Sample(50, 2_000_000, 300),
                new SpeedHistory.Sample(100, 1_000, 200));
        String down = Sparkline.spoken(samples, 60, 100, Sparkline.Series.DOWN);
        assertEquals(StatsText.spokenRate(true, 1_000, 2_000_000), down, "the first sample is out of the window");
        assertEquals(
                StatsText.spokenRate(true, 1_000, 2_000_000) + "; " + StatsText.spokenRate(false, 200, 300),
                Sparkline.spoken(samples, 60, 100, Sparkline.Series.BOTH));
        assertEquals(StatsText.spokenRate(false, 0, 0), Sparkline.spoken(List.of(), 60, 100, Sparkline.Series.UP));
        assertEquals(true, down.startsWith("Download: "), down);
    }
}
