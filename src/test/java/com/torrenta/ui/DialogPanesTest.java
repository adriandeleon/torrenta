package com.torrenta.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One button order for every dialog, Cancel before every action, on every OS (WIN-11, Pauta 6.2.0). */
@FxTest
class DialogPanesTest {

    @Test
    void cancelComesBeforeEveryActionInTheOrder() {
        String order = DialogPanes.BUTTON_ORDER;
        int cancel = order.indexOf('C');
        for (char action : "UYNBXIAO".toCharArray())
            assertTrue(order.indexOf(action) > cancel, action + " after C in " + order);
    }

    @Test
    void aStyledAlertTakesTheOrderWhateverTheOsWouldHaveGiven() throws Exception {
        String order = Fx.call(() -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "?", ButtonType.OK, ButtonType.CANCEL);
            DialogPanes.styled(alert.getDialogPane());
            DialogPanes.styled(alert.getDialogPane()); // twice: the sheet is put on once
            long sheets = alert.getDialogPane().getStylesheets().stream()
                    .filter(s -> s.equals(UiZoom.sheet("app.css")))
                    .count();
            assertEquals(1, sheets, "the app's stylesheet on the dialog's own scene (WIN-04)");
            return ((ButtonBar) alert.getDialogPane().lookup(".button-bar")).getButtonOrder();
        });
        assertEquals(DialogPanes.BUTTON_ORDER, order);
    }

    /** A dialog built anywhere in the window code goes through {@link DialogPanes#styled}: counted per file. */
    @Test
    void everyDialogInTheSourceIsStyled() throws IOException {
        Pattern built =
                Pattern.compile("new (Alert|TextInputDialog|(javafx\\.scene\\.control\\.)?ChoiceDialog<|Dialog<)");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/torrenta/ui"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file);
                int dialogs = 0;
                for (Matcher m = built.matcher(text); m.find(); ) dialogs++;
                int styled = text.split("DialogPanes\\.styled\\(", -1).length - 1;
                assertTrue(styled >= dialogs, file + ": " + dialogs + " dialogs, " + styled + " styled");
            }
        }
    }
}
