package com.torrenta.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;

import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The one picker for every list choice a command opens (QOPEN-01, Pauta 6.2.0): an engine profile to
 * switch to, a category for the selection. The palette's card in the window's own scene, titled with
 * what is being chosen, a field that filters as it is typed (fuzzy, by {@link CommandMatcher}, ties
 * in the list's own order, the matched letters emboldened as the palette's are), the list under it.
 * The palette's keys move ({@link PaletteKeys}: the arrows, Page Up and Down, the keymap's line and
 * page keys); Enter or a click chooses, the card closing first; Esc, the keymap's cancel chord or a
 * press outside the card cancels, and the focus goes back to what had it.
 *
 * @param <T> what is chosen; {@code label} names a row
 */
final class Picker<T> {

    private final StackPane host;
    private final Runnable onHidden;
    private final Label title = new Label();
    private final TextField query = new TextField();
    private final ListView<T> results = new ListView<>();
    private final Label hint = new Label();
    private final VBox card = new VBox(6);
    private final Region backdrop = new Region();
    private PaletteKeys keys = PaletteKeys.FIXED;
    private List<T> items = List.of();
    private Function<T, String> label = String::valueOf;
    private Consumer<T> onChoose = t -> {};
    private @Nullable Node previousFocus;
    private String currentQuery = "";

    Picker(StackPane host, Runnable onHidden) {
        this.host = host;
        this.onHidden = onHidden;
        backdrop.getStyleClass().add("palette-backdrop");
        backdrop.setOnMousePressed(e -> hide());
        title.getStyleClass().add("picker-title");
        query.getStyleClass().add("palette-input");
        query.textProperty().addListener((o, was, now) -> refilter(now));
        results.getStyleClass().add("palette-list");
        results.setPlaceholder(new Label(tr("picker.noMatch")));
        results.setCellFactory(view -> new Row());
        UiZoom.bind(results.fixedCellSizeProperty(), CommandPalette.ROW_HEIGHT);
        hint.getStyleClass().add("palette-hint");
        card.getStyleClass().addAll("command-palette", "picker");
        card.getChildren().addAll(title, query, results, hint);
        UiZoom.bind(card.prefWidthProperty(), 520);
        UiZoom.bind(card.maxWidthProperty(), 520);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(card, Pos.TOP_CENTER);
        card.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        setKeys(PaletteKeys.FIXED);
    }

    /** The keymap's moving and cancelling keys, the palette's (PAL-09: applied live). */
    void setKeys(PaletteKeys keys) {
        this.keys = keys;
        hint.setText(CommandPalette.legend(keys));
    }

    /**
     * Opens the card on {@code items}, {@code current} selected, its title {@code what}; {@code
     * onChoose} hears the row chosen, after the card has closed. Another picker or the palette showing
     * is closed first: one card at a time.
     */
    void show(String what, List<T> items, Function<T, String> label, @Nullable T current, Consumer<T> onChoose) {
        this.items = List.copyOf(items);
        this.label = label;
        this.onChoose = onChoose;
        title.setText(what);
        query.setPromptText(tr("picker.prompt"));
        Accessible.name(query, what);
        Accessible.name(results, what);
        if (!isShowing()) {
            Scene scene = host.getScene();
            previousFocus = scene == null ? null : scene.getFocusOwner();
            host.getChildren().addAll(backdrop, card);
        }
        query.setText("");
        refilter("");
        int at = current == null ? 0 : Math.max(0, this.items.indexOf(current));
        select(at);
        query.requestFocus();
    }

    boolean isShowing() {
        return host.getChildren().contains(card);
    }

    /** Closes the card without a choice; the focus goes back to what had it, else to the window's list. */
    void hide() {
        if (!isShowing()) return;
        host.getChildren().removeAll(backdrop, card);
        Node back = previousFocus;
        previousFocus = null;
        if (back != null && back.getScene() == host.getScene() && back.isVisible() && !back.isDisabled()) {
            back.requestFocus();
        } else {
            onHidden.run();
        }
    }

    /**
     * The rows matching {@code query}, best first by {@link CommandMatcher}'s score, ties in the
     * given order; every row, in order, for a blank one. Pure.
     */
    static <T> List<T> rank(String query, List<T> items, Function<T, String> label) {
        if (query == null || query.isBlank()) return List.copyOf(items);
        record Scored<T>(T item, int score, int order) {}
        List<Scored<T>> scored = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            int score = CommandMatcher.score(query, label.apply(items.get(i)));
            if (score != CommandMatcher.NO_MATCH) scored.add(new Scored<>(items.get(i), score, i));
        }
        scored.sort(Comparator.<Scored<T>>comparingInt(Scored::score).reversed().thenComparingInt(Scored::order));
        return scored.stream().map(Scored::item).toList();
    }

    private void refilter(String text) {
        currentQuery = text == null ? "" : text;
        results.getItems().setAll(rank(currentQuery, items, label));
        int rows = Math.min(
                CommandPalette.VISIBLE_ROWS, Math.max(1, results.getItems().size()));
        results.setPrefHeight(rows * CommandPalette.ROW_HEIGHT * UiZoom.factor().get() + 2);
        if (!results.getItems().isEmpty()) select(0);
    }

    private void onKey(KeyEvent e) {
        switch (keys.resolve(e.getCode(), e.isShiftDown(), e.isControlDown(), e.isAltDown(), e.isMetaDown())) {
            case RUN -> chooseSelected();
            case CANCEL -> hide();
            case LINE_DOWN -> move(1);
            case LINE_UP -> move(-1);
            case PAGE_DOWN -> page(CommandPalette.VISIBLE_ROWS);
            case PAGE_UP -> page(-CommandPalette.VISIBLE_ROWS);
            case NONE -> {
                return;
            }
        }
        e.consume();
    }

    private void move(int delta) {
        int count = results.getItems().size();
        if (count > 0) select(Math.floorMod(results.getSelectionModel().getSelectedIndex() + delta, count));
    }

    private void page(int delta) {
        int count = results.getItems().size();
        if (count > 0)
            select(Math.max(0, Math.min(count - 1, results.getSelectionModel().getSelectedIndex() + delta)));
    }

    private void select(int index) {
        if (index < 0 || index >= results.getItems().size()) return;
        results.getSelectionModel().select(index);
        results.getFocusModel().focus(index);
        results.scrollTo(index);
        results.notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    }

    /** The card closes first, then the choice runs: what it opens is never under the card. */
    private void chooseSelected() {
        T chosen = results.getSelectionModel().getSelectedItem();
        if (chosen == null) return;
        Consumer<T> then = onChoose;
        hide();
        then.accept(chosen);
    }

    // ---- the test's -----------------------------------------------------------------------------

    String titleForTest() {
        return title.getText();
    }

    List<String> rowsForTest() {
        return results.getItems().stream().map(label).toList();
    }

    @Nullable
    String selectedForTest() {
        T selected = results.getSelectionModel().getSelectedItem();
        return selected == null ? null : label.apply(selected);
    }

    void typeForTest(String text) {
        query.setText(text);
    }

    void keyForTest(KeyEvent press) {
        onKey(press);
    }

    /** A row: the label as runs, the matched letters emboldened, as the palette's rows are. */
    private final class Row extends ListCell<T> {
        private final TextFlow text = new TextFlow();

        Row() {
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && !isEmpty() && getItem() != null) {
                    getListView().getSelectionModel().select(getItem());
                    chooseSelected();
                }
            });
        }

        @Override
        protected void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            String name = label.apply(item);
            MatchText.relabel(text.getChildren(), name, currentQuery);
            setAccessibleText(name);
            setGraphic(text);
        }
    }
}
