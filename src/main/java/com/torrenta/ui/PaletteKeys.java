package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import org.jspecify.annotations.Nullable;

/**
 * What a key does in the palette (PAL-06, PAL-07; Pauta 6.2.0), the app template's {@code
 * PickerKeys}: Enter runs, Esc cancels, ↑ ↓ move a line and Page Up/Down a page whatever the keymap,
 * and beside them the chords the active keymap binds to {@code nav.lineDown}, {@code nav.lineUp},
 * {@code nav.pageDown}, {@code nav.pageUp} and {@code edit.cancel} ({@code C-n}, {@code C-p},
 * {@code C-v}, {@code M-v} and {@code C-g} in Emacs). Those names are the palette's, not the
 * window's: no command runs them, so a keymap may give them a key a window command has too.
 *
 * <p>Pure: the chords are kept with their modifiers written out ({@link Keybindings#normalize}) and
 * a press is compared by hand, since {@code KeyCombination.match} asks the toolkit for the shortcut
 * key.
 */
record PaletteKeys(
        List<KeyCodeCombination> lineDown,
        List<KeyCodeCombination> lineUp,
        List<KeyCodeCombination> pageDown,
        List<KeyCodeCombination> pageUp,
        List<KeyCodeCombination> cancel) {

    /** The names a keymap gives the palette's keys under, beside the window's commands. */
    static final List<String> NAMES =
            List.of("nav.lineDown", "nav.lineUp", "nav.pageDown", "nav.pageUp", "edit.cancel");

    /** What a press asks of the palette. */
    enum Action {
        RUN,
        CANCEL,
        LINE_DOWN,
        LINE_UP,
        PAGE_DOWN,
        PAGE_UP,
        /** Not the palette's: typing, left to the field. */
        NONE
    }

    /** No keymap chords: the fixed keys alone. */
    static final PaletteKeys FIXED = new PaletteKeys(List.of(), List.of(), List.of(), List.of(), List.of());

    /** The keys {@code keymap} gives the palette, written out for this platform. */
    static PaletteKeys of(Keymap keymap, boolean mac) {
        return new PaletteKeys(
                chords(keymap, "nav.lineDown", mac),
                chords(keymap, "nav.lineUp", mac),
                chords(keymap, "nav.pageDown", mac),
                chords(keymap, "nav.pageUp", mac),
                chords(keymap, "edit.cancel", mac));
    }

    private static List<KeyCodeCombination> chords(Keymap keymap, String name, boolean mac) {
        KeyCombination chord = keymap.chord(name);
        if (chord == null) return List.of();
        return Keybindings.normalize(chord, mac) instanceof KeyCodeCombination code ? List.of(code) : List.of();
    }

    /** What a press of {@code code} with these modifiers does: the fixed keys first, then the keymap's. */
    Action resolve(KeyCode code, boolean shift, boolean control, boolean alt, boolean meta) {
        boolean bare = !shift && !control && !alt && !meta;
        if (bare) {
            switch (code) {
                case ENTER -> {
                    return Action.RUN;
                }
                case ESCAPE -> {
                    return Action.CANCEL;
                }
                case DOWN -> {
                    return Action.LINE_DOWN;
                }
                case UP -> {
                    return Action.LINE_UP;
                }
                case PAGE_DOWN -> {
                    return Action.PAGE_DOWN;
                }
                case PAGE_UP -> {
                    return Action.PAGE_UP;
                }
                default -> {
                    // not a fixed key
                }
            }
        }
        if (any(cancel, code, shift, control, alt, meta)) return Action.CANCEL;
        if (any(lineDown, code, shift, control, alt, meta)) return Action.LINE_DOWN;
        if (any(lineUp, code, shift, control, alt, meta)) return Action.LINE_UP;
        if (any(pageDown, code, shift, control, alt, meta)) return Action.PAGE_DOWN;
        if (any(pageUp, code, shift, control, alt, meta)) return Action.PAGE_UP;
        return Action.NONE;
    }

    private static boolean any(
            List<KeyCodeCombination> chords, KeyCode code, boolean shift, boolean control, boolean alt, boolean meta) {
        for (KeyCodeCombination c : chords) {
            if (c.getCode() == code
                    && down(c.getShift()) == shift
                    && down(c.getControl()) == control
                    && down(c.getAlt()) == alt
                    && down(c.getMeta()) == meta) return true;
        }
        return false;
    }

    private static boolean down(KeyCombination.ModifierValue value) {
        return value == KeyCombination.ModifierValue.DOWN;
    }

    /**
     * The palette's help chord (PAL-08, Pauta 6.2.0): the first of Ctrl+H, F1 and Shift+F1 that no
     * chord in force takes, compared by their display text; Ctrl is the Control key on every platform,
     * Cmd+H belonging to macOS. Null when all three are taken. Pure.
     */
    static @Nullable KeyCodeCombination helpChord(java.util.Collection<String> taken) {
        for (KeyCodeCombination candidate : HELP_CHORDS) {
            if (!taken.contains(candidate.getDisplayText())) return candidate;
        }
        return null;
    }

    /** Ctrl+H, F1, Shift+F1: the help chord's candidates, in order. */
    static final List<KeyCodeCombination> HELP_CHORDS = List.of(
            new KeyCodeCombination(KeyCode.H, KeyCombination.CONTROL_DOWN),
            new KeyCodeCombination(KeyCode.F1),
            new KeyCodeCombination(KeyCode.F1, KeyCombination.SHIFT_DOWN));

    /** Whether a press of {@code code} with these modifiers is {@code chord}. Pure. */
    static boolean pressed(
            KeyCodeCombination chord, KeyCode code, boolean shift, boolean control, boolean alt, boolean meta) {
        return any(List.of(chord), code, shift, control, alt, meta);
    }

    /** The legend's keys for moving: the arrows, then the keymap's line keys. */
    List<KeyCodeCombination> moveChords() {
        List<KeyCodeCombination> out = new ArrayList<>(lineDown);
        out.addAll(lineUp);
        return out;
    }

    /** The keymap's cancel chord, or null for Esc alone. */
    @Nullable
    KeyCodeCombination cancelChord() {
        return cancel.isEmpty() ? null : cancel.getFirst();
    }
}
