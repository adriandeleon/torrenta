package com.torrenta.ui;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import org.jspecify.annotations.Nullable;

/**
 * Every chord the main window binds <em>by default</em>, in one table: under the command's id where
 * it is a command's accelerator or the hint a command shows, under a name of its own for a scene
 * accelerator no command carries. The user's key bindings are laid over it ({@link Keybindings});
 * the window reads the result, so a key cannot be handed out twice without {@code ChordsTest}
 * seeing it: Ctrl+Shift+D was once both Set Location and the details pane, and only one of them
 * ever fired.
 */
final class Chords {

    /** The menu each entry is listed under on the Keyboard page: {@code file}, {@code torrent}, {@code view}. */
    private static final Map<String, String> GROUPS = new LinkedHashMap<>();

    private static final Map<String, KeyCombination> TABLE = table();

    /**
     * Chords the window answers to that no binding can move: Select All is the list's own Ctrl+A
     * (TableView's behaviour, and every text field's), so a row for it would move nothing.
     */
    private static final Map<String, KeyCombination> FIXED = Map.of("edit.selectAll", TABLE.get("edit.selectAll"));

    private Chords() {}

    private static Map<String, KeyCombination> table() {
        Map<String, KeyCombination> t = new LinkedHashMap<>();
        // File
        t.put("file.create", chord(KeyCode.N));
        t.put("file.open", chord(KeyCode.O));
        t.put("file.addMagnet", chord(KeyCode.M));
        t.put("file.addFromClipboard", chord(KeyCode.V));
        t.put("app.quit", chord(KeyCode.Q));
        t.put("app.settings", chord(KeyCode.COMMA));
        listUnder(t, "file");
        // Torrent. Undo is a filter of the scene's, like Ctrl+Tab: a text field keeps Ctrl+Z for
        // its own undo.
        t.put("edit.undo", chord(KeyCode.Z));
        t.put("torrent.forceResume", shiftChord(KeyCode.U));
        t.put("torrent.recheck", shiftChord(KeyCode.R));
        t.put("torrent.reannounce", shiftChord(KeyCode.A));
        t.put("torrent.sequential", shiftChord(KeyCode.S));
        t.put("torrent.limits", chord(KeyCode.L));
        t.put("torrent.queue.top", shiftChord(KeyCode.HOME));
        t.put("torrent.queue.up", shiftChord(KeyCode.UP));
        t.put("torrent.queue.down", shiftChord(KeyCode.DOWN));
        t.put("torrent.queue.bottom", shiftChord(KeyCode.END));
        t.put("torrent.setLocation", shiftChord(KeyCode.D));
        t.put("torrent.setCategory", shiftChord(KeyCode.G));
        t.put("torrent.editTags", chord(KeyCode.T));
        t.put("torrent.copyName", chord(KeyCode.C));
        t.put("torrent.copyHash", shiftChord(KeyCode.H));
        t.put("torrent.copyMagnet", shiftChord(KeyCode.C));
        t.put("torrent.export", shiftChord(KeyCode.E));
        t.put("torrent.openFolder", shiftChord(KeyCode.O));
        t.put("speed.toggleAlternative", shiftChord(KeyCode.J));
        listUnder(t, "torrent");
        // View. The palette is Shortcut+Shift+P, every adl app's (KBD-05), and Alt+X as well, Editora's
        // M-x, a second chord of its own as Ctrl+F is the filter's.
        t.put("palette.show", shiftChord(KeyCode.P));
        t.put("palette.metaX", new KeyCodeCombination(KeyCode.X, KeyCombination.ALT_DOWN));
        t.put("view.search", shiftChord(KeyCode.F));
        t.put("view.rss", chord(KeyCode.R));
        for (View v : View.values()) t.put(viewName(v), chord(KeyCode.valueOf("DIGIT" + v.number())));
        // Control on macOS too, where Cmd+Tab belongs to the system.
        t.put("view.next", new KeyCodeCombination(KeyCode.TAB, KeyCombination.CONTROL_DOWN));
        t.put(
                "view.previous",
                new KeyCodeCombination(KeyCode.TAB, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN));
        t.put("filter.focus", chord(KeyCode.K));
        t.put("filter.saveView", chord(KeyCode.S));
        // The first nine saved views. A filter of the scene's, not accelerators: Ctrl+Alt is AltGr
        // on many layouts, and AltGr+2 types an @ that a text field must keep.
        for (int n = 1; n <= 9; n++)
            t.put(
                    "filter.savedView." + n,
                    new KeyCodeCombination(
                            KeyCode.valueOf("DIGIT" + n), KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN));
        t.put("filter.find", chord(KeyCode.F));
        t.put("edit.selectAll", chord(KeyCode.A));
        t.put("view.eventLog", shiftChord(KeyCode.L));
        t.put("view.statistics", shiftChord(KeyCode.T));
        t.put("view.messageLog", shiftChord(KeyCode.M));
        t.put("tool.sidebar", shiftChord(KeyCode.B));
        t.put("view.focusSidebar", chord(KeyCode.B));
        t.put("tool.detail", chord(KeyCode.I));
        // The interface zoom (WIN-12): Torrenta has no content of its own to zoom, so the keys are its.
        t.put("view.zoomIn", chord(KeyCode.EQUALS));
        t.put("view.zoomOut", chord(KeyCode.MINUS));
        t.put("view.zoomReset", chord(KeyCode.DIGIT0));
        listUnder(t, "view");
        return Collections.unmodifiableMap(t);
    }

    /** Puts every entry of {@code t} that has no group yet under {@code group}. */
    private static void listUnder(Map<String, KeyCombination> t, String group) {
        for (String name : t.keySet()) GROUPS.putIfAbsent(name, group);
    }

    /** The chord named, a command's id or one of the table's own names; a typo fails at once. */
    static KeyCombination of(String name) {
        KeyCombination c = TABLE.get(name);
        if (c == null) throw new IllegalArgumentException("No chord is named " + name);
        return c;
    }

    /** Shortcut and the view's place on the strip: Ctrl+1 for Transfers. */
    static KeyCombination view(View v) {
        return of(viewName(v));
    }

    /** The whole table, in the menus' order, for the test that no key is in it twice. */
    static Map<String, KeyCombination> all() {
        return TABLE;
    }

    /** What the Keyboard page can move: the table without {@link #fixed}, in the menus' order. */
    static Map<String, KeyCombination> rebindable() {
        Map<String, KeyCombination> out = new LinkedHashMap<>(TABLE);
        out.keySet().removeAll(FIXED.keySet());
        return Collections.unmodifiableMap(out);
    }

    /** The chords no binding moves, by name. */
    static Map<String, KeyCombination> fixed() {
        return FIXED;
    }

    /** The menu an entry is listed under ({@code file}, {@code torrent}, {@code view}), or null for no entry. */
    static @Nullable String group(String name) {
        return GROUPS.get(name);
    }

    /** The table's name for the chord that shows view {@code v} by its place: {@code view-1}. */
    static String viewName(View v) {
        return "view.number." + v.number();
    }

    private static KeyCombination chord(KeyCode key) {
        return new KeyCodeCombination(key, KeyCombination.SHORTCUT_DOWN);
    }

    private static KeyCombination shiftChord(KeyCode key) {
        return new KeyCodeCombination(key, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
    }
}
