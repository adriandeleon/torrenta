package com.torrenta.ui;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;

import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;

import com.torrenta.AppInfo;
import com.torrenta.engine.EngineEvent;

import static com.torrenta.i18n.Messages.tr;

/**
 * The event log in a window of its own: time, level, torrent, message; a level filter; copy and
 * clear. Non-modal and reusable: closing hides it, the next Ctrl+Shift+L shows it again with the
 * log it kept scrolling through.
 */
final class LogWindow {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Stage stage = new Stage();
    private final EventLog log;
    private final FilteredList<EventLog.Line> visible;
    private final CheckBox info = new CheckBox(tr("eventLog.info"));
    private final CheckBox warnings = new CheckBox(tr("eventLog.warnings"));
    private final CheckBox errors = new CheckBox(tr("eventLog.errors"));
    /** The words a line must have (FIND-03): a log shown as a list is narrowed, not searched. */
    private final TextField filter = new TextField();

    private final TableView<EventLog.Line> table;

    LogWindow(Window owner, EventLog log) {
        this.log = log;
        this.visible = new FilteredList<>(log.events());
        stage.initOwner(owner);
        stage.setTitle(tr("eventLog.title", AppInfo.NAME));

        table = new TableView<>(visible);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(tr("eventLog.empty")));
        table.getStyleClass().add("event-table");
        Accessible.name(table, tr("command.eventLog"));
        TableColumn<EventLog.Line, String> time =
                column(tr("eventLog.column.time"), 80, e -> TIME.format(e.at().atZone(ZoneId.systemDefault())));
        TableColumn<EventLog.Line, String> level = column(tr("eventLog.column.level"), 80, e -> levelLabel(e.level()));
        TableColumn<EventLog.Line, String> torrent = column(tr("eventLog.column.torrent"), 200, EventLog.Line::torrent);
        TableColumn<EventLog.Line, String> message = column(tr("eventLog.column.message"), 400, EventLog.Line::text);
        table.getColumns().addAll(List.of(time, level, torrent, message));
        table.setRowFactory(v -> new TableRow<>() {
            @Override
            protected void updateItem(EventLog.Line item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("event-warning", "event-error");
                if (!empty && item != null) {
                    if (item.level() == EngineEvent.Level.WARNING)
                        getStyleClass().add("event-warning");
                    if (item.level() == EngineEvent.Level.ERROR) getStyleClass().add("event-error");
                }
            }
        });
        // New events at the bottom: follow them, as a log does.
        log.events().addListener((javafx.collections.ListChangeListener<EventLog.Line>) c -> {
            if (!visible.isEmpty()) table.scrollTo(visible.size() - 1);
        });

        for (CheckBox box : List.of(info, warnings, errors)) {
            box.setSelected(true);
            box.selectedProperty().addListener((o, was, now) -> refilter());
        }
        filter.setPromptText(tr("logFilter.prompt"));
        filter.setAccessibleText(tr("logFilter.prompt"));
        filter.setPrefColumnCount(18);
        filter.textProperty().addListener((o, was, now) -> refilter());
        filter.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() != KeyCode.ESCAPE) return;
            escapeFilter();
            e.consume(); // not the window's Escape, which hides it
        });
        Button copy = new Button(tr("common.copy"));
        copy.setOnAction(e -> copyVisible());
        Button clear = new Button(tr("eventLog.clear"));
        clear.setOnAction(e -> clearLog());
        // The table's own menu (MENU-05): the bar's two, which the window's commands run too.
        javafx.scene.control.MenuItem copyItem = new javafx.scene.control.MenuItem(tr("common.copy"));
        ContextMenus.tag(copyItem, "eventLog.copy");
        copyItem.setOnAction(e -> copyVisible());
        javafx.scene.control.MenuItem clearItem = new javafx.scene.control.MenuItem(tr("eventLog.clear"));
        ContextMenus.tag(clearItem, "eventLog.clear");
        clearItem.setOnAction(e -> clearLog());
        table.setContextMenu(ContextMenus.register(new javafx.scene.control.ContextMenu(copyItem, clearItem)));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(10, filter, new Label(tr("eventLog.show")), info, warnings, errors, spacer, copy, clear);
        bar.setPadding(new Insets(8));
        bar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        bar.getStyleClass().add("event-bar");

        BorderPane root = new BorderPane(table);
        root.setTop(bar);
        Scene scene = new Scene(root, 820, 420);
        scene.getStylesheets().add(UiZoom.sheet("app.css"));
        Fonts.installUiFont(scene);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) stage.hide();
        });
        stage.setScene(scene);
    }

    /** Shows, or brings to the front; hidden by its own close button or Esc. */
    void show() {
        if (stage.isShowing()) {
            stage.toFront();
            stage.requestFocus();
        } else {
            stage.show();
        }
    }

    /** For a capture of the log itself. */
    Scene scene() {
        return stage.getScene();
    }

    boolean isShowing() {
        return stage.isShowing();
    }

    static String levelLabel(EngineEvent.Level level) {
        return switch (level) {
            case INFO -> tr("eventLog.level.info");
            case WARNING -> tr("eventLog.level.warning");
            case ERROR -> tr("eventLog.level.error");
        };
    }

    private void refilter() {
        boolean i = info.isSelected();
        boolean w = warnings.isSelected();
        boolean e = errors.isSelected();
        String words = filter.getText();
        visible.setPredicate(event -> switch (event.level()) {
                    case INFO -> i;
                    case WARNING -> w;
                    case ERROR -> e;
                }
                && LogFilter.matches(words, event.torrent(), event.text()));
    }

    /** Escape in the filter: a box with words empties, an empty one gives the list the keyboard (FIND-14). */
    void escapeFilter() {
        if (!filter.getText().isEmpty()) filter.clear();
        else table.requestFocus();
    }

    TextField filter() {
        return filter;
    }

    /** How many lines the filters let through. */
    int shown() {
        return visible.size();
    }

    void clearLog() {
        log.clear();
    }

    /** Copy: every line the filters let through, as tab-separated text. */
    void copyVisible() {
        StringBuilder text = new StringBuilder();
        for (EventLog.Line e : visible) {
            text.append(TIME.format(e.at().atZone(ZoneId.systemDefault())))
                    .append('\t')
                    .append(levelLabel(e.level()))
                    .append('\t')
                    .append(e.torrent())
                    .append('\t')
                    .append(e.text())
                    .append('\n');
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text.toString());
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static TableColumn<EventLog.Line, String> column(
            String title, double width, Function<EventLog.Line, String> text) {
        TableColumn<EventLog.Line, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(
                cell -> new javafx.beans.property.ReadOnlyObjectWrapper<>(text.apply(cell.getValue())));
        column.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
            }
        });
        return column;
    }

    /** Local alias so the row factory reads without the full generic spelling. */
    private abstract static class TableRow<T> extends javafx.scene.control.TableRow<T> {}
}
