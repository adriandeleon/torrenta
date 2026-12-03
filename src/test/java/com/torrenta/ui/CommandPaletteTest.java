package com.torrenta.ui;

import java.util.List;

import javafx.beans.property.SimpleBooleanProperty;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ranking, on plain commands; the matcher's own scoring has its own test. */
class CommandPaletteTest {

    private static Command c(String label) {
        return new Command(label, label, null, null, new SimpleBooleanProperty(true), () -> {});
    }

    private static List<String> rank(String query, String... labels) {
        List<Command> commands =
                java.util.Arrays.stream(labels).map(CommandPaletteTest::c).toList();
        return CommandPalette.rank(query, commands).stream().map(Command::label).toList();
    }

    @Test
    void emptyQueryKeepsMenuOrder() {
        assertEquals(
                List.of("Pause / Resume", "Force Resume", "Remove…"),
                rank("", "Pause / Resume", "Force Resume", "Remove…"));
    }

    @Test
    void aTypedPrefixFindsTheCommandThatStartsWithIt() {
        assertEquals(
                "Force Resume",
                rank("resu", "Remove…", "Force Recheck", "Force Resume").get(0));
        assertEquals(
                "Copy Name",
                rank("cn", "Copy Magnet Link", "Copy Name", "Copy Info-Hash").get(0));
    }

    @Test
    void nonMatchesDropOut() {
        assertEquals(List.of("Copy Magnet Link"), rank("magnet", "Pause / Resume", "Copy Magnet Link", "Remove…"));
        assertEquals(List.of(), rank("zzz", "Pause / Resume"));
    }

    @Test
    void hintDefaultsToTheAcceleratorText() {
        Command withHint = new Command("x", "X", null, "Space", new SimpleBooleanProperty(true), () -> {});
        assertEquals("Space", withHint.hint());
        Command none = c("Y");
        assertEquals("", none.hint());
    }

    @Test
    void titleRunsEmboldenExactlyTheMatchedCharacters() {
        var runs = MatchText.runs("Force Recheck", "frec");
        assertEquals(
                List.of("F|palette-match", "orce ", "Rec|palette-match", "heck"),
                runs.stream()
                        .map(t -> t.getText() + (t.getStyleClass().contains(MatchText.MATCHED) ? "|palette-match" : ""))
                        .toList());
        var plain = MatchText.runs("Remove…", "");
        assertEquals(1, plain.size());
        assertEquals("Remove…", plain.get(0).getText());
        assertTrue(plain.get(0).getStyleClass().contains(MatchText.PLAIN));
        assertEquals(1, MatchText.runs("", "x").size(), "never an empty flow");
    }

    /** PERF-09: a keystroke relabels the runs a row has; a new one only when the title needs more. */
    @Test
    void aRowRelabelsItsRunsRatherThanMakingNewOnes() {
        javafx.collections.ObservableList<javafx.scene.Node> runs =
                javafx.collections.FXCollections.observableArrayList();
        MatchText.relabel(runs, "Force Recheck", "frec");
        assertEquals(4, runs.size());
        List<javafx.scene.Node> before = List.copyOf(runs);
        MatchText.relabel(runs, "Force Recheck", "for");
        assertEquals(2, runs.size());
        assertSame(before.get(0), runs.get(0), "the first run kept");
        assertSame(before.get(1), runs.get(1), "the second run kept");
        assertEquals("For", ((javafx.scene.text.Text) runs.get(0)).getText());
        assertTrue(runs.get(0).getStyleClass().contains(MatchText.MATCHED));
        assertEquals("ce Recheck", ((javafx.scene.text.Text) runs.get(1)).getText());
        assertEquals(List.of(MatchText.PLAIN), runs.get(1).getStyleClass(), "one style class, swapped");
        MatchText.relabel(runs, "Force Recheck", "");
        assertEquals(1, runs.size());
        assertSame(before.get(0), runs.get(0));
        assertEquals(List.of(MatchText.PLAIN), runs.get(0).getStyleClass());
    }

    /** KBD-06: a title spelled whole leads the fuzzy hits; a word of the id finds what the title lacks. */
    @Test
    void aSpelledTitleLeadsAndAnIdWordFindsTheRest() {
        javafx.beans.property.SimpleBooleanProperty on = new javafx.beans.property.SimpleBooleanProperty(true);
        Command recheck = new Command("torrent.recheck", "Force Recheck", null, "", on, () -> {});
        Command pause = new Command("torrent.pauseResume", "Pause / Resume", null, "", on, () -> {});
        Command stats = new Command("view.statistics", "Statistics", null, "", on, () -> {});
        Command state = new Command("view.stateColors", "State Colors", null, "", on, () -> {});
        assertEquals(
                List.of("Force Recheck", "Pause / Resume"),
                CommandPalette.rank("torrent", List.of(stats, recheck, pause)).stream()
                        .map(Command::label)
                        .toList(),
                "found by the id's namespace, in the menus' order");
        assertEquals(
                "Statistics",
                CommandPalette.rank("statistics", List.of(state, stats))
                        .getFirst()
                        .label());
        assertEquals(
                java.util.Set.of("Statistics", "State Colors"),
                CommandPalette.rank("stat", List.of(state, stats, recheck)).stream()
                        .limit(2)
                        .map(Command::label)
                        .collect(java.util.stream.Collectors.toSet()));
        // A title match always ranks above a match by the id alone.
        Command view = new Command("view.transfers", "Transfers", null, "", on, () -> {});
        Command viewer = new Command("tool.detail", "Details Viewer", null, "", on, () -> {});
        assertEquals(
                List.of("Details Viewer", "Transfers"),
                CommandPalette.rank("view", List.of(view, viewer)).stream()
                        .map(Command::label)
                        .toList());
        assertEquals(List.of("torrent", "remove", "with", "data"), CommandPalette.idWords("torrent.removeWithData"));
        assertTrue(CommandPalette.byIdWords("rem dat", "torrent.removeWithData"));
        assertFalse(CommandPalette.byIdWords("rem zz", "torrent.removeWithData"));
        assertFalse(CommandPalette.byIdWords(" ", "torrent.removeWithData"));
    }
}
