package com.torrenta.ui;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javafx.scene.input.KeyCombination;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChordsTest {

    /**
     * No key is handed out twice. Compared by the text the platform shows, so Shortcut and Control
     * meet where they are the same key (off macOS); a scene holds one action per key, and the
     * second of two never fires.
     */
    @Test
    void noTwoActionsShareAChord() {
        Map<String, String> owner = new HashMap<>();
        Chords.all().forEach((name, chord) -> {
            String other = owner.putIfAbsent(chord.getDisplayText(), name);
            assertNull(other, chord.getDisplayText() + " is both " + other + " and " + name);
        });
    }

    /** KBD-05: Shortcut+Shift+P opens the palette, as in every adl app; Alt+X, Editora's M-x, does too. */
    @Test
    void thePaletteIsShortcutShiftPAndAltXToo() {
        assertEquals(KeyCombination.keyCombination("Shortcut+Shift+P"), Chords.of("palette.show"));
        assertEquals(KeyCombination.keyCombination("Alt+X"), Chords.of("palette.metaX"), "Editora's M-x");
    }

    @Test
    void everyEntryIsListedUnderAMenu() {
        for (String name : Chords.all().keySet()) {
            assertTrue(List.of("file", "torrent", "view").contains(Chords.group(name)), name);
        }
        assertEquals("torrent", Chords.group("edit.undo"));
        assertEquals("view", Chords.group("palette.show"));
    }

    @Test
    void selectAllIsFixedAndEverythingElseRebindable() {
        assertEquals(Map.of("edit.selectAll", Chords.of("edit.selectAll")), Chords.fixed());
        assertFalse(Chords.rebindable().containsKey("edit.selectAll"));
        assertEquals(Chords.all().size() - 1, Chords.rebindable().size());
    }

    @Test
    void setLocationKeepsItsChordAndTheDetailsPaneHasItsOwn() {
        assertEquals(KeyCombination.keyCombination("Shortcut+Shift+D"), Chords.of("torrent.setLocation"));
        assertEquals(KeyCombination.keyCombination("Shortcut+I"), Chords.of("tool.detail"));
    }

    @Test
    void everyViewHasItsDigit() {
        for (View v : View.values()) {
            assertEquals(KeyCombination.keyCombination("Shortcut+" + v.number()), Chords.view(v));
        }
    }

    @Test
    void anUnknownNameFailsAtOnce() {
        assertThrows(IllegalArgumentException.class, () -> Chords.of("no-such-command"));
    }
}
