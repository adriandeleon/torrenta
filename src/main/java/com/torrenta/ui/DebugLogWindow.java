package com.torrenta.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import com.torrenta.AppInfo;

import static com.torrenta.i18n.Messages.tr;

/**
 * Shows what {@link DebugLog} has captured, with a button to copy it and one to turn it into a
 * problem report (Help → Report a Problem). Termina's.
 * Non-modal and reusable, like the event log's window: closing hides it, the next opening shows it
 * again, refreshed.
 */
final class DebugLogWindow {

    private final Stage stage = new Stage();
    private final TextArea text = new TextArea();
    private final Label path = new Label();
    /** Shortcut+F, a node under the text (FIND-01). */
    private final FindBar findBar = new FindBar(text);

    /** {@code onReport} opens Report a Problem, the way to take this log to an issue. */
    DebugLogWindow(Window owner, Runnable onReport) {
        text.setEditable(false);
        text.setWrapText(false);
        text.getStyleClass().add("debug-log-text");
        Accessible.name(text, tr("command.debugLog"));
        VBox.setVgrow(text, Priority.ALWAYS);

        path.getStyleClass().add("debug-log-file");
        path.setWrapText(true);

        Button refresh = new Button(tr("debugLog.refresh"));
        refresh.setOnAction(e -> refresh());
        Button copy = new Button(tr("common.copy"));
        copy.setOnAction(e -> copyAll());
        Button clear = new Button(tr("debugLog.clear"));
        clear.setOnAction(e -> clearLog());
        Button export = new Button(tr("debugLog.export"));
        export.setOnAction(e -> export());
        Button report = new Button(tr("debugLog.report"));
        report.setOnAction(e -> onReport.run());
        Button close = new Button(tr("common.close"));
        close.setOnAction(e -> stage.hide());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, refresh, copy, clear, export, report, spacer, close);
        buttons.setAlignment(Pos.CENTER_LEFT);

        // The text's own menu (MENU-05): what the buttons and the window's commands do, not the stock
        // Cut, Copy and Paste of a text area, which a read-only log has no use for but Copy.
        javafx.scene.control.MenuItem copySelection = new javafx.scene.control.MenuItem(tr("common.copy"));
        ContextMenus.tag(copySelection, "debugLog.copySelection");
        copySelection.setOnAction(e -> copySelection());
        javafx.scene.control.MenuItem copyAll = new javafx.scene.control.MenuItem(tr("debugLog.copyAll"));
        ContextMenus.tag(copyAll, "debugLog.copy");
        copyAll.setOnAction(e -> copyAll());
        javafx.scene.control.MenuItem find = new javafx.scene.control.MenuItem(tr("find.prompt"));
        ContextMenus.tag(find, "debugLog.find");
        find.setOnAction(e -> findBar.openOrNext());
        javafx.scene.control.MenuItem exportItem = new javafx.scene.control.MenuItem(tr("debugLog.export"));
        ContextMenus.tag(exportItem, "debugLog.export");
        exportItem.setOnAction(e -> export());
        javafx.scene.control.MenuItem clearItem = new javafx.scene.control.MenuItem(tr("debugLog.clear"));
        ContextMenus.tag(clearItem, "debugLog.clear");
        clearItem.setOnAction(e -> clearLog());
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(
                copySelection,
                copyAll,
                new javafx.scene.control.SeparatorMenuItem(),
                find,
                exportItem,
                new javafx.scene.control.SeparatorMenuItem(),
                clearItem);
        menu.setOnShowing(e -> copySelection.setDisable(text.getSelectedText().isEmpty()));
        text.setContextMenu(ContextMenus.register(menu));

        VBox root = new VBox(10, text, findBar, path, buttons);
        root.setPadding(new Insets(12));

        Scene scene = new Scene(root, 820, 460);
        scene.getStylesheets().add(UiZoom.sheet("app.css"));
        Fonts.installUiFont(scene);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) stage.hide();
        });
        // Find, and run again while the bar is open, the next match (FIND-04); F3 and Shift+F3 step.
        scene.getAccelerators()
                .put(
                        new javafx.scene.input.KeyCodeCombination(
                                KeyCode.F, javafx.scene.input.KeyCombination.SHORTCUT_DOWN),
                        findBar::openOrNext);
        scene.getAccelerators().put(new javafx.scene.input.KeyCodeCombination(KeyCode.F3), () -> findBar.step(true));
        scene.getAccelerators()
                .put(
                        new javafx.scene.input.KeyCodeCombination(
                                KeyCode.F3, javafx.scene.input.KeyCombination.SHIFT_DOWN),
                        () -> findBar.step(false));

        stage.setTitle(tr("debugLog.title", AppInfo.NAME));
        stage.setScene(scene);
        // Owned but not modal: the point is to watch it while provoking whatever is going wrong.
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
    }

    // ---- what the buttons and the menu do, which the window's commands run too (KBD-01) ------

    /** The whole log to the clipboard. */
    void copyAll() {
        ClipboardContent content = new ClipboardContent();
        content.putString(DebugLog.text());
        Clipboard.getSystemClipboard().setContent(content);
    }

    /** The selected text to the clipboard, when there is some. */
    void copySelection() {
        String selected = text.getSelectedText();
        if (selected.isEmpty()) return;
        ClipboardContent content = new ClipboardContent();
        content.putString(selected);
        Clipboard.getSystemClipboard().setContent(content);
    }

    void clearLog() {
        DebugLog.clear();
        refresh();
    }

    /** Export…: a file chosen, then {@link #exportTo}. */
    void export() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(tr("debugLog.exportTitle"));
        chooser.setInitialFileName(exportName(java.time.LocalDateTime.now()));
        java.io.File chosen = chooser.showSaveDialog(stage);
        if (chosen != null) exportTo(chosen.toPath());
    }

    /** The file Export offers: {@code torrenta-debug-2026-12-01-0930.log}. */
    static String exportName(java.time.LocalDateTime at) {
        return "torrenta-debug-" + at.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")) + ".log";
    }

    /**
     * Writes the log as it stands to {@code file}, whole or not at all (DIAG-03), and says where
     * under the text; a failure is said there too.
     */
    void exportTo(java.nio.file.Path file) {
        // Written on a virtual thread (PERF-01); the line under the text says how it went.
        String log = DebugLog.text();
        OffFx.run("debug-log-export", () -> {
            String said = writeExport(file, log);
            OffFx.back(() -> path.setText(said));
        });
    }

    /** The log written to {@code file}, whole or not at all; what the line under the text says. */
    static String writeExport(java.nio.file.Path file, String log) {
        try {
            java.nio.file.Path dir = file.toAbsolutePath().getParent();
            java.nio.file.Path tmp =
                    java.nio.file.Files.createTempFile(dir, file.getFileName().toString(), ".part");
            try {
                java.nio.file.Files.writeString(tmp, log, java.nio.charset.StandardCharsets.UTF_8);
                java.nio.file.Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                java.nio.file.Files.deleteIfExists(tmp);
            }
            return tr("debugLog.exported", file);
        } catch (java.io.IOException | RuntimeException e) {
            return tr("debugLog.exportFailed", file, String.valueOf(e.getMessage()));
        }
    }

    /** What the line under the text says now: the log file, or what Export did. */
    String pathLine() {
        return path.getText();
    }

    private void refresh() {
        // As text, not a prompt: the area takes the focus, and a focused area shows no prompt.
        String captured = DebugLog.text();
        text.setText(captured.isEmpty() ? tr("debugLog.empty") : captured);
        // Scrolled to the end: the newest line is the one being looked for.
        text.positionCaret(text.getText().length());
        text.setScrollTop(Double.MAX_VALUE);
        path.setText(DebugLog.file() == null ? "" : tr("debugLog.file", DebugLog.file()));
    }

    /** Shows, refreshed, or brings to the front; hidden by its Close button or Esc. */
    void show() {
        refresh();
        if (stage.isShowing()) {
            stage.toFront();
            stage.requestFocus();
        } else {
            stage.show();
        }
    }

    boolean isShowing() {
        return stage.isShowing();
    }

    /** The text the find bar selected: its active match. */
    String selectedText() {
        return text.getSelectedText();
    }

    /** For the capture hook: the text's menu, opened as a right-click opens it. */
    void showMenuForCapture() {
        javafx.scene.control.ContextMenu menu = text.getContextMenu();
        if (menu != null) menu.show(text, javafx.geometry.Side.TOP, 40, 60);
    }

    FindBar findBar() {
        return findBar;
    }

    /** For a capture of the window itself. */
    Scene scene() {
        return stage.getScene();
    }
}
