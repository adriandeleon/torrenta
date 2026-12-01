package com.torrenta.ui;

import static com.torrenta.i18n.Messages.tr;

/**
 * The views that share the window's centre, in the order the strip shows them, Ctrl+Tab walks
 * them and the numerals reach them: Ctrl+1 is the first. The id is what the capture hook says; the
 * command that shows the view is {@code view.<id>}.
 */
public enum View {
    TRANSFERS("transfers", "view.transfers"),
    SEARCH("search", "view.search"),
    RSS("rss", "view.rss");

    private final String id;
    private final String key;

    View(String id, String key) {
        this.id = id;
        this.key = key;
    }

    /** The capture hook's name for this view; {@code view.} and it is the command that shows it. */
    public String id() {
        return id;
    }

    /** The name on the strip, read from the catalogue at call time. */
    public String label() {
        return tr(key);
    }

    /** The place on the strip and the numeral in the chord: 1 for the first. */
    public int number() {
        return ordinal() + 1;
    }
}
