package com.torrenta.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import com.torrenta.engine.TorrentLabels;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The Edit Tags dialog: a checkbox per tag that exists, and a field for new ones.
 *
 * <p>Shaped as the Add dialog: its own stage, the app's stylesheet and font, Enter applies, Escape
 * cancels. Opened for a whole selection: a tag every selected torrent has is checked, one some
 * have is indeterminate and stays as it is unless touched, one none has is clear. Apply hands back
 * what to add and what to remove, and the window applies that to each torrent's own tags.
 */
final class TagsDialog {

    /** Tags to put on every selected torrent, and tags to take off every one. */
    record Result(List<String> add, List<String> remove) {}

    private final Stage stage = new Stage();
    /** A tag's box: on, off, or mixed (some of the selected torrents have it), the model the cells show. */
    enum Tri {
        ON,
        OFF,
        MIXED
    }

    /** Every tag's state, in the list's order; the cells draw only the visible ones (PERF-08). */
    private final Map<String, javafx.beans.property.ObjectProperty<Tri>> states = new LinkedHashMap<>();
    /** The list of tags, for the menu's and the commands' selected row. */
    private javafx.scene.control.@Nullable ListView<String> tagList;

    /** The selected tag on every torrent ({@code on}) or on none: the window's commands run it too. */
    void tickSelected(boolean on) {
        var list = tagList;
        if (list == null) return;
        String tag = list.getSelectionModel().getSelectedItem();
        var state = tag == null ? null : states.get(tag);
        if (state == null) return;
        state.set(on ? Tri.ON : Tri.OFF);
        list.refresh();
    }

    /** The tags that started mixed: only those can be set back to mixed. */
    private final java.util.Set<String> startedMixed = new java.util.HashSet<>();

    private final TextField newTags = new TextField();
    private final Button apply = new Button(tr("dialog.common.apply"));
    private @Nullable Result result;

    /**
     * @param subject the torrent's name, or what the selection is ("3 torrents")
     * @param existing the tags that exist, from the store
     * @param selected each selected torrent's tags
     */
    TagsDialog(Window owner, String subject, List<String> existing, List<List<String>> selected) {
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(tr("dialog.tags.title", subject));

        TreeSet<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        all.addAll(existing);
        for (List<String> tags : selected) all.addAll(tags);
        for (String tag : all) {
            long holders = selected.stream().filter(tags -> tags.contains(tag)).count();
            Tri state = holders == selected.size() ? Tri.ON : holders > 0 ? Tri.MIXED : Tri.OFF;
            if (state == Tri.MIXED) startedMixed.add(tag);
            states.put(tag, new javafx.beans.property.SimpleObjectProperty<>(state));
        }
        // A list of every tag there is: virtualised, so a thousand tags build a screenful of boxes.
        javafx.scene.control.ListView<String> scroll =
                new javafx.scene.control.ListView<>(javafx.collections.FXCollections.observableArrayList(all));
        scroll.setCellFactory(v -> new TagCell());
        scroll.setFixedCellSize(28);
        scroll.setPlaceholder(hint(tr("dialog.tags.noTags")));
        scroll.setPrefHeight(Math.min(260, 28 * Math.max(1, all.size()) + 16));
        scroll.getStyleClass().add("tags-list");
        tagList = scroll;
        // Its right-click menu (MENU-05): the selected tag on every torrent, or on none; commands too.
        javafx.scene.control.MenuItem on = new javafx.scene.control.MenuItem(tr("dialog.tags.onAll"));
        on.setOnAction(e -> tickSelected(true));
        javafx.scene.control.MenuItem off = new javafx.scene.control.MenuItem(tr("dialog.tags.offAll"));
        off.setOnAction(e -> tickSelected(false));
        scroll.setContextMenu(ContextMenus.register(new javafx.scene.control.ContextMenu(on, off)));
        Accessible.name(scroll, tr("sidebar.section.tags"));

        newTags.setPromptText(tr("dialog.tags.newTags.prompt"));
        Accessible.name(newTags, tr("dialog.tags.newTags.prompt"));
        HBox.setHgrow(newTags, Priority.ALWAYS);
        HBox newRow = new HBox(8, muted(tr("common.add")), newTags);
        newRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        apply.setDefaultButton(true);
        apply.setOnAction(e -> confirm());
        Button cancel = new Button(tr("common.cancel"));
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> cancel());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, spacer, cancel, apply);

        VBox content = new VBox(12, muted(tr("dialog.common.tags")), scroll, newRow, buttons);
        content.setPadding(new Insets(14));
        Scene scene = new Scene(content, 420, 150 + scroll.getPrefHeight());
        scene.getStylesheets()
                .add(TagsDialog.class
                        .getResource("/com/torrenta/styles/app.css")
                        .toExternalForm());
        Fonts.installUiFont(scene);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) cancel();
        });
        stage.setScene(scene);
        DialogFit.install(stage);
    }

    /** Blocks on a nested event loop, as a dialog does; empty when cancelled. */
    Optional<Result> showAndWait() {
        newTags.requestFocus();
        stage.showAndWait();
        return Optional.ofNullable(result);
    }

    Scene scene() {
        return stage.getScene();
    }

    boolean isShowing() {
        return stage.isShowing();
    }

    String title() {
        return stage.getTitle();
    }

    void cancel() {
        result = null;
        stage.hide();
    }

    /** Presses Apply: checked adds, clear removes, indeterminate leaves alone; the field adds. */
    void confirm() {
        List<String> add = new ArrayList<>();
        List<String> remove = new ArrayList<>();
        states.forEach((tag, state) -> {
            if (state.get() == Tri.ON) add.add(tag);
            else if (state.get() == Tri.OFF) remove.add(tag);
        });
        add.addAll(TorrentLabels.normalizeTags(List.of(newTags.getText())));
        result = new Result(TorrentLabels.normalizeTags(add), TorrentLabels.normalizeTags(remove));
        stage.hide();
    }

    /** A visible row's box, showing its tag's state and writing what a click makes of it. */
    private final class TagCell extends javafx.scene.control.ListCell<String> {
        private final CheckBox box = new CheckBox();
        private @Nullable String tag;
        private boolean drawing;

        TagCell() {
            box.selectedProperty().addListener(o -> written());
            box.indeterminateProperty().addListener(o -> written());
        }

        private void written() {
            String t = tag;
            if (drawing || t == null) return;
            var state = states.get(t);
            if (state != null) state.set(box.isIndeterminate() ? Tri.MIXED : box.isSelected() ? Tri.ON : Tri.OFF);
        }

        @Override
        protected void updateItem(@Nullable String item, boolean empty) {
            super.updateItem(item, empty);
            drawing = true;
            try {
                String shown = empty ? null : item;
                tag = shown;
                var held = shown == null ? null : states.get(shown);
                if (shown == null || held == null) {
                    setGraphic(null);
                    return;
                }
                Tri state = held.get();
                box.setText(shown);
                box.setAllowIndeterminate(startedMixed.contains(shown));
                box.setIndeterminate(state == Tri.MIXED);
                box.setSelected(state == Tri.ON);
                setGraphic(box);
            } finally {
                drawing = false;
            }
        }
    }

    private static Label hint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-hint");
        label.setWrapText(true);
        return label;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-label");
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }
}
