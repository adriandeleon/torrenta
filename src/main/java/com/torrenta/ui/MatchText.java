package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;

import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.text.Text;

/**
 * A palette row's title as styled runs: the characters the query matched wear
 * {@value #MATCHED} (accent, bold: the kit's {@code <mark>}), the rest {@value #PLAIN}. The runs
 * come from the matcher's own placement, so the highlight and the ranking always agree. Editora's.
 */
final class MatchText {

    static final String MATCHED = "palette-match";
    static final String PLAIN = "palette-cell-text";

    private MatchText() {}

    /** A stretch of the title, matched or not. */
    record Segment(String text, boolean matched) {}

    /** Nothing is highlighted for a blank query, which is exactly the "no filter typed yet" state. Pure. */
    static List<Segment> segments(String text, String query) {
        String s = text == null ? "" : text;
        List<Integer> hits = CommandMatcher.positions(query, s);
        List<Segment> parts = new ArrayList<>();
        int pos = 0;
        int i = 0;
        while (i < hits.size()) {
            int start = hits.get(i);
            int end = start + 1;
            while (i + 1 < hits.size() && hits.get(i + 1) == end) {
                end++;
                i++;
            }
            if (start > pos) parts.add(new Segment(s.substring(pos, start), false));
            parts.add(new Segment(s.substring(start, end), true));
            pos = end;
            i++;
        }
        if (pos < s.length() || parts.isEmpty()) parts.add(new Segment(s.substring(pos), false));
        return parts;
    }

    /** The title as new runs. */
    static List<Text> runs(String text, String query) {
        List<Text> out = new ArrayList<>();
        for (Segment segment : segments(text, query)) {
            Text t = new Text();
            relabel(t, segment);
            out.add(t);
        }
        return out;
    }

    /**
     * Lays the title over the runs a row already has (PERF-09): each keystroke relabels a visible
     * row's {@link Text}s and makes a new one only when the title needs more runs than the row had,
     * rather than building every row's runs again.
     */
    static void relabel(ObservableList<Node> runs, String text, String query) {
        List<Segment> segments = segments(text, query);
        for (int i = 0; i < segments.size(); i++) {
            if (i < runs.size() && runs.get(i) instanceof Text t) relabel(t, segments.get(i));
            else {
                Text t = new Text();
                relabel(t, segments.get(i));
                if (i < runs.size()) runs.set(i, t);
                else runs.add(t);
            }
        }
        if (runs.size() > segments.size()) runs.remove(segments.size(), runs.size());
    }

    private static void relabel(Text t, Segment segment) {
        t.setText(segment.text());
        String want = segment.matched() ? MATCHED : PLAIN;
        String other = segment.matched() ? PLAIN : MATCHED;
        if (!t.getStyleClass().contains(want)) {
            t.getStyleClass().remove(other);
            t.getStyleClass().add(want);
        }
    }
}
