package com.torrenta.ui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bundled keymaps (KBD-05, KBD-09, KBD-10, KBD-11, KBD-21; Pauta 6.2.0). */
class KeymapTest {

    /** Where macOS keeps Cmd for itself: the views' Ctrl+Tab stays Control there (KBD-21). */
    private static final Set<String> CONTROL_ON_A_MAC =
            Set.of("view.next", "view.previous", "nav.lineDown", "nav.lineUp");

    /** KBD-09 and KBD-10: Emacs and CUA, CUA's Mac variant, and the three editors' with theirs. */
    @Test
    void everyKeymapShipsAsAJsonResource() {
        for (String file : List.of(
                "emacs.json",
                "cua.json",
                "cua.mac.json",
                "intellij.json",
                "intellij.mac.json",
                "vscode.json",
                "vscode.mac.json",
                "sublime.json",
                "sublime.mac.json")) {
            assertNotNull(Keymap.class.getResource("/com/torrenta/keymaps/" + file), file);
        }
        assertEquals("/com/torrenta/keymaps/cua.mac.json", Keymap.resource("cua", true));
        assertEquals("/com/torrenta/keymaps/emacs.json", Keymap.resource("emacs", true), "Emacs has one file");
    }

    /** Each preset parses on both platforms, under the name Settings lists it by. */
    @Test
    void everyPresetLoadsUnderItsName() {
        for (String id : Keymap.PRESETS) {
            for (boolean mac : List.of(false, true)) {
                Keymap keymap = Keymap.load(id, mac);
                assertEquals(id, keymap.id());
                assertEquals(Keymap.NAMES.get(id), keymap.name(), id);
                assertEquals(Keymap.name(id), keymap.name());
                assertFalse(keymap.bindings().isEmpty(), id);
            }
        }
        assertEquals("cua", Keymap.resolve(null));
        assertEquals("cua", Keymap.resolve("vim"));
        assertEquals("CUA", Keymap.name("nonsense"));
    }

    /** KBD-21: a keymap and its Mac variant bind the same commands; Cmd is where Ctrl was. */
    @Test
    void aMacVariantBindsTheSameCommands() throws IOException {
        for (String id : Keymap.PRESETS) {
            if (Keymap.class.getResource("/com/torrenta/keymaps/" + id + ".mac.json") == null) continue;
            Map<String, String> other = tokens(id + ".json");
            Map<String, String> mac = tokens(id + ".mac.json");
            assertEquals(other.keySet(), mac.keySet(), id);
            mac.forEach((command, token) -> {
                assertFalse(other.get(command).contains("Cmd-"), id + ".json names Cmd: " + command);
                if (!CONTROL_ON_A_MAC.contains(command))
                    assertFalse(token.startsWith("C-"), id + ".mac.json keeps Ctrl: " + command + " " + token);
            });
        }
        for (String id : List.of("cua", "vscode", "sublime")) {
            Map<String, String> other = tokens(id + ".json");
            Map<String, String> mac = tokens(id + ".mac.json");
            other.forEach((command, token) -> {
                if (!CONTROL_ON_A_MAC.contains(command))
                    assertEquals(token.replaceFirst("^C-", "Cmd-"), mac.get(command), id + " " + command);
            });
        }
    }

    /** KBD-05: the palette is M-x in Emacs and Ctrl+Shift+P (Cmd on a Mac) in the others. */
    @Test
    void thePaletteIsMetaXInEmacsAndShortcutShiftPElsewhere() {
        KeyCombination metaX = new KeyCodeCombination(KeyCode.X, KeyCombination.ALT_DOWN);
        KeyCombination shiftP = KeyCombination.keyCombination("Shortcut+Shift+P");
        for (boolean mac : List.of(false, true)) {
            assertEquals(metaX, Keymap.load("emacs", mac).chord("palette.show"));
            for (String id : List.of("cua", "intellij", "vscode", "sublime"))
                assertEquals(shiftP, Keymap.load(id, mac).chord("palette.show"), id);
        }
    }

    /**
     * No keymap hands a key out twice, takes Select All's, names something the window has no chord
     * for, or binds a bare key (which typing in the filter would set off).
     */
    @Test
    void everyKeymapIsSound() {
        for (String id : Keymap.PRESETS) {
            for (boolean mac : List.of(false, true)) {
                Keymap keymap = Keymap.load(id, mac);
                Map<KeyCombination, String> owner = new HashMap<>();
                owner.put(Keybindings.normalize(Chords.of("edit.selectAll"), mac), "edit.selectAll");
                keymap.bindings().forEach((command, chord) -> {
                    // The palette's own keys work only while it shows, beside the window's (PAL-06).
                    if (PaletteKeys.NAMES.contains(command)) return;
                    assertTrue(Chords.all().containsKey(command), id + ": " + command);
                    String other = owner.put(Keybindings.normalize(chord, mac), command);
                    assertNull(
                            other, id + (mac ? ".mac" : "") + ": " + chord + " is both " + other + " and " + command);
                    KeyCodeCombination code = (KeyCodeCombination) Keybindings.normalize(chord, mac);
                    // A function key types nothing, so it may stand alone (F6 for the regions, ACC-06).
                    assertTrue(
                            code.getCode().isFunctionKey()
                                    || code.getControl() == KeyCombination.ModifierValue.DOWN
                                    || code.getAlt() == KeyCombination.ModifierValue.DOWN
                                    || code.getMeta() == KeyCombination.ModifierValue.DOWN,
                            id + ": " + command + " is a bare key");
                });
            }
        }
    }

    /** CUA is Torrenta's own keys: every name in the table has a chord there, on both platforms. */
    @Test
    void cuaBindsTheWholeTable() {
        for (boolean mac : List.of(false, true)) {
            Map<String, KeyCombination> table = Chords.table(Keymap.load("cua", mac));
            table.forEach((name, chord) -> assertNotNull(chord, name));
        }
        assertEquals(
                Chords.all().keySet(), Chords.table(Keymap.load("emacs", false)).keySet());
        assertFalse(Chords.rebindable(Keymap.load("emacs", false)).containsKey("edit.selectAll"));
    }

    /** A token reads as Mirada's: Control, Alt, Cmd and Shift before a key's name. */
    @Test
    void tokensReadAsTheFamilysAndStoreAsShortcut() throws IOException {
        assertEquals(KeyCombination.keyCombination("Ctrl+Shift+P"), Keymap.token("C-S-p"));
        assertEquals(KeyCombination.keyCombination("Meta+Comma"), Keymap.token("Cmd-,"));
        assertEquals(KeyCombination.keyCombination("Alt+X"), Keymap.token("M-x"));
        assertEquals(new KeyCodeCombination(KeyCode.BACK_QUOTE, KeyCombination.CONTROL_DOWN), Keymap.token("C-`"));
        assertEquals(KeyCombination.keyCombination("Ctrl+Shift+Home"), Keymap.token("C-S-home"));
        assertEquals(
                new KeyCodeCombination(KeyCode.PAGE_DOWN, KeyCombination.CONTROL_DOWN), Keymap.token("C-pagedown"));
        assertEquals(KeyCombination.keyCombination("Ctrl+Alt+1"), Keymap.token("C-M-1"));
        assertNull(Keymap.token("C-nosuchkey"));
        assertNull(Keymap.token(""));
        assertNull(Keymap.token(null));
        // Stored as the settings store a recorded chord: the platform's command key is Shortcut.
        Keymap linux = Keymap.parse("t", "{\"name\":\"T\",\"bindings\":{\"a\":\"C-k\",\"b\":\"C-tab\"}}", false);
        assertEquals(KeyCombination.keyCombination("Shortcut+K"), linux.chord("a"));
        Keymap mac = Keymap.parse("t", "{\"bindings\":{\"a\":\"Cmd-k\",\"b\":\"C-tab\"}}", true);
        assertEquals(KeyCombination.keyCombination("Shortcut+K"), mac.chord("a"));
        assertEquals(KeyCombination.keyCombination("Ctrl+Tab"), mac.chord("b"), "Control stays Control on a Mac");
        assertEquals("t", mac.name(), "no name: the id");
        assertNull(mac.chord("nothing"));
    }

    @Test
    void aBrokenFileFailsLoudly() {
        assertThrows(IOException.class, () -> Keymap.parse("t", "[]", false));
        assertThrows(IOException.class, () -> Keymap.parse("t", "{\"bindings\":{\"a\":[\"C-k\"]}}", false));
        assertThrows(IOException.class, () -> Keymap.parse("t", "{\"bindings\":{\"a\":\"C-nosuchkey\"}}", false));
        assertThrows(IOException.class, () -> Keymap.parse("t", "{\"bindings\":{\"a\":\"C-k\",\"a\":\"C-j\"}}", false));
        assertThrows(IOException.class, () -> Keymap.parse("t", "{\"other\":1}", false));
    }

    /** The file's own tokens, in its order. */
    private static Map<String, String> tokens(String file) throws IOException {
        try (InputStream in = Keymap.class.getResourceAsStream("/com/torrenta/keymaps/" + file)) {
            assertNotNull(in, file);
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> out = new LinkedHashMap<>();
            var m = java.util.regex.Pattern.compile("\"([a-zA-Z.0-9]+)\": \"([^\"]+)\"")
                    .matcher(json);
            while (m.find()) if (!m.group(1).equals("name")) out.put(m.group(1), m.group(2));
            return out;
        }
    }
}
