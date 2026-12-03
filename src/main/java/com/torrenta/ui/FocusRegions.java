package com.torrenta.ui;

/**
 * Which region of the window takes the keyboard next (ACC-06, Pauta 6.2.0): the regions in their
 * order, those not showing skipped, round again past either end. Pure.
 */
final class FocusRegions {

    private FocusRegions() {}

    /**
     * The region {@code delta} steps from {@code current} among the {@code shown} ones; {@code
     * current} itself when no other shows.
     */
    static int step(boolean[] shown, int current, int delta) {
        int n = shown.length;
        int at = current;
        for (int i = 0; i < n; i++) {
            at = Math.floorMod(at + Integer.signum(delta), n);
            if (shown[at]) return at;
        }
        return current;
    }
}
