package com.torrenta.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;

import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * Every command in the window, findable by typing part of its name. Editora's palette: the input
 * is the first row, led by a chip naming the chord that opened it; rows embolden the characters
 * the query matched and show the chord in the keyboard's own hue; a legend closes the card.
 *
 * <p>An in-scene overlay rather than a window of its own: a second Stage would take OS focus and
 * getting it back is the thing that has to work. Whatever the user does here, the next keystroke
 * belongs to the list again.
 */
final class CommandPalette {

    /** Height of one command row, and how many the list shows before it scrolls; the kit's. */
    static final double ROW_HEIGHT = 36;

    static final int VISIBLE_ROWS = 8;

    private final StackPane host;
    private final Runnable onHidden;
    private final Label prefixChip = new Label();
    private final TextField query = new TextField();
    private final ListView<Command> results = new ListView<>();
    private final Label hint = new Label();
    /** The keys the active keymap gives the palette (PAL-06, PAL-07). */
    private PaletteKeys keys = PaletteKeys.FIXED;
    /** What had the focus when the palette opened: it gets it back as the palette closes (PAL-07). */
    private @Nullable Node previousFocus;
    /** PAL-08: the chord that opens the selected command's page, and what opens it; null for none. */
    private javafx.scene.input.@Nullable KeyCodeCombination helpChord;

    private java.util.function.Consumer<String> openDocs = url -> {};

    /** The help chord the keymap leaves free and the opener of a URL; the legend says the chord. */
    void setHelp(javafx.scene.input.@Nullable KeyCodeCombination chord, java.util.function.Consumer<String> open) {
        helpChord = chord;
        openDocs = open;
        hint.setText(legendWithHelp());
    }

    private String legendWithHelp() {
        String legend = legend(keys);
        javafx.scene.input.KeyCodeCombination help = helpChord;
        return help == null ? legend : legend + "      " + tr("palette.help", help.getDisplayText());
    }

    /** A press on the card, as the keyboard gives it: the test's. */
    void keyForTest(KeyEvent press) {
        onKey(press);
    }

    /** The help chord the palette answers: the test's. */
    javafx.scene.input.@Nullable KeyCodeCombination helpChordForTest() {
        return helpChord;
    }

    /** The selected command's one line (PAL-02): what it does, read from {@code command.<id>.desc}. */
    private final Label description = new Label();

    private final VBox card = new VBox(6);
    private final Region backdrop = new Region();
    private List<Command> commands = List.of();
    /**
     * What a query reads as when it is a command with an argument ({@code set-category Films}):
     * the window's, from {@link OmniCommand}; the row it gives leads the list.
     */
    private Function<String, Optional<Command>> resolver = q -> Optional.empty();

    void setResolver(Function<String, Optional<Command>> resolver) {
        this.resolver = resolver;
    }
    /** A row whose command cannot run now: drawn grayed (PAL-02). */
    private static final javafx.css.PseudoClass UNAVAILABLE = javafx.css.PseudoClass.getPseudoClass("unavailable");

    /** The query of the current filter pass, read by the cells to embolden the matched characters. */
    private String currentQuery = "";

    /**
     * @param openerChord the chord that opens the palette, shown as a chip leading the input so the
     *     palette introduces itself by its keyboard identity; blank for none
     */
    CommandPalette(StackPane host, Runnable onHidden, String openerChord) {
        this.host = host;
        this.onHidden = onHidden;
        backdrop.getStyleClass().add("palette-backdrop");
        backdrop.setOnMousePressed(e -> hide());

        // Kit shape: no title header; the first row IS the input, led by the chord chip.
        prefixChip.getStyleClass().add("palette-prefix");
        prefixChip.setText(openerChord == null ? "" : openerChord);
        prefixChip.setVisible(!prefixChip.getText().isEmpty());
        prefixChip.setManaged(prefixChip.isVisible());
        query.getStyleClass().add("palette-input");
        query.setPromptText(tr("palette.prompt"));
        Accessible.name(query, tr("palette.prompt"));
        query.textProperty().addListener((o, was, now) -> refilter(now));
        HBox inputRow = new HBox(9, prefixChip, query);
        inputRow.setAlignment(Pos.CENTER_LEFT);
        inputRow.getStyleClass().add("palette-input-row");
        HBox.setHgrow(query, Priority.ALWAYS);

        results.getStyleClass().add("palette-list");
        Accessible.name(results, tr("a11y.commands"));
        results.setPlaceholder(new Label(tr("palette.noMatch")));
        results.setCellFactory(view -> new CommandCell());
        // A whole number of rows: a fixed height cut the last row in half.
        UiZoom.bind(results.fixedCellSizeProperty(), ROW_HEIGHT);
        results.setPrefHeight(listHeight(0));
        results.insetsProperty()
                .addListener((o, was, in) -> results.setPrefHeight(listHeight(in.getTop() + in.getBottom())));

        hint.getStyleClass().add("palette-hint");
        hint.setText(legend(keys));
        description.getStyleClass().add("palette-description");
        description.setWrapText(true);
        description.setMinHeight(Region.USE_PREF_SIZE);
        results.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> describe(now));

        card.getStyleClass().add("command-palette");
        card.getChildren().addAll(inputRow, results, description, hint);
        UiZoom.bind(card.prefWidthProperty(), 620);
        // Hug the content; never stretch to fill the overlay.
        UiZoom.bind(card.maxWidthProperty(), 620);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(card, Pos.TOP_CENTER);
        // On the card, so it runs before the ListView's own handling of Up/Down and before the
        // TextField swallows anything. Enter and Escape would otherwise never reach us.
        card.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
    }

    /**
     * A keymap applied live (PAL-09): the opener chip, the legend, the keys that move and cancel, and,
     * while the palette shows, its rows with the commands' new chords.
     */
    void rebind(String openerChord, PaletteKeys keys, List<Command> commands) {
        prefixChip.setText(openerChord == null ? "" : openerChord);
        prefixChip.setVisible(!prefixChip.getText().isEmpty());
        prefixChip.setManaged(prefixChip.isVisible());
        this.keys = keys;
        hint.setText(legendWithHelp());
        if (isShowing()) {
            this.commands = List.copyOf(commands);
            refilter(query.getText());
        }
    }

    /** The legend under the list: the arrows and the keymap's line keys, Esc and its cancel chord. */
    static String legend(PaletteKeys keys) {
        StringBuilder move = new StringBuilder("↑↓");
        for (KeyCombination chord : keys.moveChords()) move.append(' ').append(chord.getDisplayText());
        KeyCombination cancel = keys.cancelChord();
        String close = cancel == null ? "Esc" : "Esc " + cancel.getDisplayText();
        return tr("palette.legend", move.toString(), close);
    }

    /** The legend as the card shows it: the test's. */
    String legendForTest() {
        return hint.getText();
    }

    /** The opener chip's text: the test's. */
    String openerForTest() {
        return prefixChip.getText();
    }

    /** The list height for {@link #VISIBLE_ROWS} rows, or fewer when there are fewer, inside {@code insets}. */
    double listHeight(double insets) {
        int rows = Math.min(VISIBLE_ROWS, Math.max(1, results.getItems().size()));
        return rows * ROW_HEIGHT * UiZoom.factor().get() + insets;
    }

    /** The visible result labels, so a capture run can assert on the ranking rather than a picture. */
    List<String> visibleCommands() {
        return results.getItems().stream().map(Command::label).toList();
    }

    /** Types into the query field as the user would, running the same filter. */
    void setQueryForCapture(String text) {
        query.setText(text);
    }

    boolean isShowing() {
        return host.getChildren().contains(card);
    }

    /** Whether the card is up: what lights the toolbar's palette button (TBAR-07). */
    private final javafx.beans.property.ReadOnlyBooleanWrapper showing =
            new javafx.beans.property.ReadOnlyBooleanWrapper();

    javafx.beans.property.ReadOnlyBooleanProperty showingProperty() {
        return showing.getReadOnlyProperty();
    }

    /** Opens over every command; one that cannot run now is listed, grayed (PAL-02). */
    void show(List<Command> commands) {
        if (isShowing()) {
            hide();
            return;
        }
        show(commands, "");
    }

    /** Opens with a query already in it: the omnibox hands over what was typed after its {@code >}. */
    void show(List<Command> commands, String initialQuery) {
        this.commands = List.copyOf(commands);
        if (!isShowing()) {
            Scene scene = host.getScene();
            previousFocus = scene == null ? null : scene.getFocusOwner();
            host.getChildren().addAll(backdrop, card);
            showing.set(true);
        }
        query.setText(initialQuery == null ? "" : initialQuery);
        refilter(query.getText());
        query.requestFocus();
        query.positionCaret(query.getText().length());
    }

    /** Closes the card; the focus goes back to what had it, else to the window's list (PAL-07). */
    void hide() {
        if (!isShowing()) return;
        host.getChildren().removeAll(backdrop, card);
        showing.set(false);
        Node back = previousFocus;
        previousFocus = null;
        if (back != null && back.getScene() == host.getScene() && back.isVisible() && !back.isDisabled()) {
            back.requestFocus();
        } else {
            onHidden.run();
        }
    }

    private void refilter(String text) {
        currentQuery = text == null ? "" : text;
        List<Command> rows = new ArrayList<>(rank(text, commands));
        resolver.apply(currentQuery).ifPresent(typed -> rows.addFirst(typed));
        results.getItems().setAll(rows);
        if (!results.getItems().isEmpty()) select(0);
        Insets in = results.getInsets();
        results.setPrefHeight(listHeight(in == null ? 0 : in.getTop() + in.getBottom()));
    }

    /**
     * The commands that match, best first (KBD-06): a title the query spells whole leads, then the
     * fuzzy matches of the title by their score, then the commands found only by a word of their id
     * ({@code torrent} finds Force Recheck, {@code torrent.recheck}). The description is shown, never
     * matched. Ties go to what can run now, then to the given order, which is the menus' order.
     */
    static List<Command> rank(String query, List<Command> commands) {
        record Scored(Command command, int tier, int score, boolean runs, int order) {}
        String spelled = plain(query);
        List<Scored> scored = new ArrayList<>();
        for (int i = 0; i < commands.size(); i++) {
            Command command = commands.get(i);
            boolean runs = command.enabled().get();
            int score = CommandMatcher.score(query, command.label());
            if (score != CommandMatcher.NO_MATCH) {
                int tier = !spelled.isEmpty() && plain(command.label()).equals(spelled) ? 2 : 1;
                scored.add(new Scored(command, tier, score, runs, i));
            } else if (byIdWords(query, command.id())) {
                scored.add(new Scored(command, 0, 0, runs, i));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::tier)
                .thenComparingInt(Scored::score)
                .reversed()
                .thenComparing(Scored::runs, Comparator.reverseOrder())
                .thenComparingInt(Scored::order));
        return scored.stream().map(Scored::command).toList();
    }

    /** A title or a query as compared whole: lower case, without an ellipsis or the spaces at its ends. */
    private static String plain(@Nullable String text) {
        return text == null ? "" : text.replace("…", "").strip().toLowerCase(Locale.ROOT);
    }

    /** The words of a command's id: {@code torrent.removeWithData} is torrent, remove, with, data. Pure. */
    static List<String> idWords(String id) {
        List<String> words = new ArrayList<>();
        for (String part : id.split("[.\\-_]")) {
            for (String word : part.split("(?<=[a-z0-9])(?=[A-Z])"))
                if (!word.isEmpty()) words.add(word.toLowerCase(Locale.ROOT));
        }
        return words;
    }

    /** Whether every word of the query begins a word of the id. Pure. */
    static boolean byIdWords(@Nullable String query, String id) {
        if (query == null || query.isBlank()) return false;
        List<String> words = idWords(id);
        for (String q : query.strip().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (words.stream().noneMatch(w -> w.startsWith(q))) return false;
        }
        return true;
    }

    /** Every press on the card: the keymap's and the fixed keys (PAL-06, PAL-07), the rest to the field. */
    private void onKey(KeyEvent e) {
        javafx.scene.input.KeyCodeCombination help = helpChord;
        if (help != null
                && PaletteKeys.pressed(
                        help, e.getCode(), e.isShiftDown(), e.isControlDown(), e.isAltDown(), e.isMetaDown())) {
            openSelectedDocs();
            e.consume();
            return;
        }
        PaletteKeys.Action action =
                keys.resolve(e.getCode(), e.isShiftDown(), e.isControlDown(), e.isAltDown(), e.isMetaDown());
        switch (action) {
            case RUN -> runSelected();
            case CANCEL -> hide();
            case LINE_DOWN -> move(1);
            case LINE_UP -> move(-1);
            case PAGE_DOWN -> page(VISIBLE_ROWS);
            case PAGE_UP -> page(-VISIBLE_ROWS);
            case NONE -> {
                return;
            }
        }
        e.consume();
    }

    /** A line: wraps at either end. */
    private void move(int delta) {
        int count = results.getItems().size();
        if (count == 0) return;
        int index = results.getSelectionModel().getSelectedIndex();
        select(Math.floorMod(index + delta, count));
    }

    /** A page: stops at either end. */
    private void page(int delta) {
        int count = results.getItems().size();
        if (count == 0) return;
        int index = results.getSelectionModel().getSelectedIndex();
        select(Math.max(0, Math.min(count - 1, index + delta)));
    }

    /**
     * Selects row {@code index} and says so to a screen reader (ACC-08): the focus stays in the field,
     * so the list's focused item moves and the list announces it.
     */
    private void select(int index) {
        results.getSelectionModel().select(index);
        results.getFocusModel().focus(index);
        results.scrollTo(index);
        results.notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    }

    /** The selected row's index: the test's. */
    int selectedIndexForTest() {
        return results.getSelectionModel().getSelectedIndex();
    }

    /** The accessible text of the row showing {@code id}, as a cell sets it: the test's. */
    static String spoken(Command command) {
        return spoken(command, tr("palette.unavailable", "").strip());
    }

    /** As {@link #spoken(Command)}, a grayed row saying {@code reason}. */
    static String spoken(Command command, String reason) {
        String text = command.hint().isEmpty() ? command.label() : command.label() + ", " + command.hint();
        return command.enabled().get() ? text : text + ", " + reason;
    }

    /**
     * Why a grayed command cannot run (KBD-04): the window's reason for it, else the general one. The
     * row's spoken text and the line under the list say it.
     */
    private java.util.function.Function<Command, String> reasons =
            c -> tr("palette.unavailable", "").strip();

    void setReasons(java.util.function.Function<Command, String> reasons) {
        this.reasons = reasons;
    }

    /** The line under the list: the selected command's description, and why it is grayed when it is. */
    private void describe(@Nullable Command command) {
        if (command == null) {
            description.setText("");
            return;
        }
        String what = command.id().equals("omni") ? "" : command.description();
        description.setText(
                command.enabled().get()
                        ? what
                        : what.isEmpty() ? reasons.apply(command) : reasons.apply(command) + " " + what);
    }

    /** Whether the rows list the command {@code id}: the test's. */
    boolean listsForTest(String id) {
        return results.getItems().stream().anyMatch(c -> c.id().equals(id));
    }

    /** The selected command's description, as the card shows it: the test's. */
    String descriptionLine() {
        return description.getText();
    }

    /** PAL-08: the selected command's page on the website; the palette closes first, as a run does. */
    private void openSelectedDocs() {
        Command command = results.getSelectionModel().getSelectedItem();
        if (command == null || command.id().equals("omni")) return;
        hide();
        openDocs.accept(com.torrenta.AppInfo.commandDocs(command.id()));
    }

    private void runSelected() {
        Command command = results.getSelectionModel().getSelectedItem();
        // A grayed command does nothing; the palette stays, and its line says why.
        if (command != null && !command.enabled().get()) return;
        // Hidden first: the command may open a dialog, and the palette must not still be sitting
        // over it, or, worse, take the focus back afterwards.
        hide();
        if (command != null) command.run().run();
    }

    /** A row: the title as styled runs on the left, the chord right-aligned, as the menus show it. */
    private final class CommandCell extends ListCell<Command> {
        private final TextFlow title = new TextFlow();
        private final Label key = new Label();
        private final HBox box = new HBox(10, title, spacer(), key);

        private static Region spacer() {
            Region region = new Region();
            HBox.setHgrow(region, Priority.ALWAYS);
            return region;
        }

        CommandCell() {
            key.getStyleClass().add("keybinding");
            box.setAlignment(Pos.CENTER_LEFT);
            // A click runs the row; the keyboard runs the selected one on Enter.
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && !isEmpty() && getItem() != null) {
                    getListView().getSelectionModel().select(getItem());
                    runSelected();
                }
            });
        }

        @Override
        protected void updateItem(Command item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                pseudoClassStateChanged(UNAVAILABLE, false);
                return;
            }
            MatchText.relabel(title.getChildren(), item.label(), currentQuery);
            key.setText(item.hint());
            pseudoClassStateChanged(UNAVAILABLE, !item.enabled().get());
            box.setOpacity(item.enabled().get() ? 1 : 0.45);
            // The row reads as its title and chord, and says when it cannot run: it lays out its own
            // nodes (ACC-01, ACC-08).
            setAccessibleText(spoken(item, reasons.apply(item)));
            setGraphic(box);
        }
    }
}
