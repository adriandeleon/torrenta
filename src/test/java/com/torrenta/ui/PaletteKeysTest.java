package com.torrenta.ui;

import java.util.List;

import javafx.scene.input.KeyCode;

import org.junit.jupiter.api.Test;

import static com.torrenta.ui.PaletteKeys.Action.CANCEL;
import static com.torrenta.ui.PaletteKeys.Action.LINE_DOWN;
import static com.torrenta.ui.PaletteKeys.Action.LINE_UP;
import static com.torrenta.ui.PaletteKeys.Action.NONE;
import static com.torrenta.ui.PaletteKeys.Action.PAGE_DOWN;
import static com.torrenta.ui.PaletteKeys.Action.PAGE_UP;
import static com.torrenta.ui.PaletteKeys.Action.RUN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** What a key does in the palette, from the active keymap (PAL-06, PAL-07; Pauta 6.2.0). */
class PaletteKeysTest {

    private static PaletteKeys.Action bare(PaletteKeys keys, KeyCode code) {
        return keys.resolve(code, false, false, false, false);
    }

    private static PaletteKeys.Action ctrl(PaletteKeys keys, KeyCode code) {
        return keys.resolve(code, false, true, false, false);
    }

    private static PaletteKeys.Action alt(PaletteKeys keys, KeyCode code) {
        return keys.resolve(code, false, false, true, false);
    }

    @Test
    void theFixedKeysWorkInEveryKeymap() {
        for (String id : Keymap.PRESETS) {
            for (boolean mac : List.of(false, true)) {
                PaletteKeys keys = PaletteKeys.of(Keymap.load(id, mac), mac);
                assertEquals(RUN, bare(keys, KeyCode.ENTER), id);
                assertEquals(CANCEL, bare(keys, KeyCode.ESCAPE), id);
                assertEquals(LINE_DOWN, bare(keys, KeyCode.DOWN), id);
                assertEquals(LINE_UP, bare(keys, KeyCode.UP), id);
                assertEquals(PAGE_DOWN, bare(keys, KeyCode.PAGE_DOWN), id);
                assertEquals(PAGE_UP, bare(keys, KeyCode.PAGE_UP), id);
                assertEquals(NONE, bare(keys, KeyCode.A), "typing is the field's");
                assertEquals(LINE_DOWN, ctrl(keys, KeyCode.N), id + ": Control+N on every platform");
                assertEquals(LINE_UP, ctrl(keys, KeyCode.P), id);
            }
        }
    }

    @Test
    void emacsMovesAPageAndCancelsOnItsOwnChords() {
        PaletteKeys emacs = PaletteKeys.of(Keymap.load("emacs", false), false);
        assertEquals(PAGE_DOWN, ctrl(emacs, KeyCode.V));
        assertEquals(PAGE_UP, alt(emacs, KeyCode.V));
        assertEquals(CANCEL, ctrl(emacs, KeyCode.G));
        assertEquals(KeyCode.G, emacs.cancelChord().getCode());
        assertEquals(2, emacs.moveChords().size());

        PaletteKeys cua = PaletteKeys.of(Keymap.load("cua", false), false);
        assertEquals(NONE, ctrl(cua, KeyCode.G), "CUA has no cancel chord");
        assertEquals(NONE, ctrl(cua, KeyCode.V), "nor a page chord: Ctrl+V reaches the field");
        assertNull(cua.cancelChord());
        assertEquals(NONE, cua.resolve(KeyCode.N, true, true, false, false), "Ctrl+Shift+N is not Ctrl+N");
        assertEquals(NONE, PaletteKeys.FIXED.resolve(KeyCode.N, false, true, false, false));
    }
}
