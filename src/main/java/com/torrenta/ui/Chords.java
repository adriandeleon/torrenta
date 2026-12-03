package com.torrenta.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import org.jspecify.annotations.Nullable;

/**
 * Every chord the main window binds <em>by default</em>, by name: under the command's id where it is
 * a command's accelerator or the hint a command shows, under a name of its own for a scene
 * accelerator no command carries. The names and the menu each is listed under are here; the chords
 * are the keymap's ({@link Keymap}, KBD-09), CUA's unless Settings picks another, and the user's key
 * bindings are laid over them ({@link Keybindings}). {@code ChordsTest} and {@code KeymapTest} see
 * that no keymap hands a key out twice: Ctrl+Shift+D was once both Set Location and the details
 * pane, and only one of them ever fired.
 */
final class Chords {

    /** The menu each entry is listed under on the Keyboard page: {@code file}, {@code torrent}, {@code view}. */
    private static final Map<String, String> GROUPS = groups();

    /**
     * Chords the window answers to that no binding or keymap moves: Select All is the list's own
     * Ctrl+A (TableView's behaviour, and every text field's), so a row for it would move nothing.
     */
    private static final Map<String, KeyCombination> FIXED =
            Map.of("edit.selectAll", new KeyCodeCombination(KeyCode.A, KeyCombination.SHORTCUT_DOWN));

    /** The default keymap's table, the fixed chord in its place: what a command is built with. */
    private static final Map<String, @Nullable KeyCombination> TABLE =
            table(Keymap.load(Keymap.DEFAULT, Keybindings.MAC));

    private Chords() {}

    private static Map<String, String> groups() {
        Map<String, String> t = new LinkedHashMap<>();
        // File
        for (String name : List.of(
                "file.create", "file.open", "file.addMagnet", "file.addFromClipboard", "app.quit", "app.settings"))
            t.put(name, "file");
        // Torrent. Undo is a filter of the scene's, like Ctrl+Tab: a text field keeps Ctrl+Z for
        // its own undo.
        for (String name : List.of(
                "edit.undo",
                "torrent.forceResume",
                "torrent.recheck",
                "torrent.reannounce",
                "torrent.sequential",
                "torrent.limits",
                "torrent.queue.top",
                "torrent.queue.up",
                "torrent.queue.down",
                "torrent.queue.bottom",
                "torrent.setLocation",
                "torrent.setCategory",
                "torrent.editTags",
                "torrent.copyName",
                "torrent.copyHash",
                "torrent.copyMagnet",
                "torrent.export",
                "torrent.openFolder",
                "speed.toggleAlternative")) t.put(name, "torrent");
        // View. The palette is Shortcut+Shift+P, every adl app's (KBD-05), M-x in Emacs, and the
        // other of the two as a second chord of its own, as Ctrl+F is the filter's. Ctrl+Tab is
        // Control on macOS too, where Cmd+Tab belongs to the system. The first nine saved views are
        // a filter of the scene's, not accelerators: Ctrl+Alt is AltGr on many layouts, and AltGr+2
        // types an @ that a text field must keep.
        List<String> view = new ArrayList<>(List.of("palette.show", "palette.metaX", "view.search", "view.rss"));
        for (View v : View.values()) view.add(viewName(v));
        view.addAll(List.of("view.next", "view.previous", "filter.focus", "filter.saveView"));
        for (int n = 1; n <= 9; n++) view.add("filter.savedView." + n);
        view.addAll(List.of(
                "filter.find",
                "edit.selectAll",
                "view.eventLog",
                "view.statistics",
                "view.messageLog",
                "tool.sidebar",
                "view.focusSidebar",
                // ACC-06: F6 and Shift+F6 walk the window's regions, as browsers and editors do.
                "view.focusNextRegion",
                "view.focusPreviousRegion",
                "tool.detail",
                // The interface zoom (WIN-12): Torrenta has no content of its own to zoom, so the keys are its.
                "view.zoomIn",
                "view.zoomOut",
                "view.zoomReset"));
        for (String name : view) t.put(name, "view");
        return Collections.unmodifiableMap(t);
    }

    /**
     * Every name in the menus' order with the chord {@code keymap} gives it (null for none), and the
     * fixed chords in their places. A keymap may bind commands that are not here as well; those are
     * the Keyboard page's to list ({@link Keymap#chord}).
     */
    static Map<String, @Nullable KeyCombination> table(Keymap keymap) {
        Map<String, @Nullable KeyCombination> t = new LinkedHashMap<>();
        for (String name : GROUPS.keySet()) t.put(name, FIXED.containsKey(name) ? FIXED.get(name) : keymap.chord(name));
        return Collections.unmodifiableMap(t);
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
    static Map<String, @Nullable KeyCombination> all() {
        return TABLE;
    }

    /** What the Keyboard page can move: the table without {@link #fixed}, in the menus' order. */
    static Map<String, @Nullable KeyCombination> rebindable() {
        return rebindable(Keymap.load(Keymap.DEFAULT, Keybindings.MAC));
    }

    /** What the Keyboard page can move, on {@code keymap}'s chords: null for a name it leaves unbound. */
    static Map<String, @Nullable KeyCombination> rebindable(Keymap keymap) {
        Map<String, @Nullable KeyCombination> out = new LinkedHashMap<>(table(keymap));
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
}
