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
        copy.setOnAction(e -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(text.getText());
            Clipboard.getSystemClipboard().setContent(content);
        });
        Button clear = new Button(tr("debugLog.clear"));
        clear.setOnAction(e -> {
            DebugLog.clear();
            refresh();
        });
        Button export = new Button(tr("debugLog.export"));
        export.setOnAction(e -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle(tr("debugLog.exportTitle"));
            chooser.setInitialFileName(exportName(java.time.LocalDateTime.now()));
            java.io.File chosen = chooser.showSaveDialog(stage);
            if (chosen != null) exportTo(chosen.toPath());
        });
        Button report = new Button(tr("debugLog.report"));
        report.setOnAction(e -> onReport.run());
        Button close = new Button(tr("common.close"));
        close.setOnAction(e -> stage.hide());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, refresh, copy, clear, export, report, spacer, close);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(10, text, findBar, path, buttons);
        root.setPadding(new Insets(12));

        Scene scene = new Scene(root, 820, 460);
        scene.getStylesheets()
                .add(DebugLogWindow.class
                        .getResource("/com/torrenta/styles/app.css")
                        .toExternalForm());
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

    /** The file Export offers: {@code torrenta-debug-2026-12-01-0930.log}. */
    static String exportName(java.time.LocalDateTime at) {
        return "torrenta-debug-" + at.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")) + ".log";
    }

    /**
     * Writes the log as it stands to {@code file}, whole or not at all (DIAG-03), and says where
     * under the text; a failure is said there too.
     */
    void exportTo(java.nio.file.Path file) {
        try {
            java.nio.file.Path dir = file.toAbsolutePath().getParent();
            java.nio.file.Path tmp =
                    java.nio.file.Files.createTempFile(dir, file.getFileName().toString(), ".part");
            try {
                java.nio.file.Files.writeString(tmp, DebugLog.text(), java.nio.charset.StandardCharsets.UTF_8);
                java.nio.file.Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                java.nio.file.Files.deleteIfExists(tmp);
            }
            path.setText(tr("debugLog.exported", file));
        } catch (java.io.IOException | RuntimeException e) {
            path.setText(tr("debugLog.exportFailed", file, String.valueOf(e.getMessage())));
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

    FindBar findBar() {
        return findBar;
    }

    /** For a capture of the window itself. */
    Scene scene() {
        return stage.getScene();
    }
}
