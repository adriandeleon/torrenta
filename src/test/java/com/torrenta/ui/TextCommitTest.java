package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Settings field commits on Enter or blur, marks what fails its check, never writes it (SET-04). */
@FxTest
class TextCommitTest {

    @Test
    void typingWaitsForEnterOrBlurAndABadValueIsMarkedNotWritten() {
        List<String> written = new ArrayList<>();
        Fx.run(() -> {
            TextField field = new TextField();
            TextField other = new TextField();
            TextCommit.onEnterOrBlur(field, () -> false, t -> t.matches("\\d\\d:\\d\\d"), written::add);
            Stage stage = new Stage();
            stage.setScene(new Scene(new VBox(field, other)));
            stage.show();

            field.requestFocus();
            field.setText("09:3");
            field.setText("09:30");
            assertEquals(List.of(), written, "nothing while typing");
            field.fireEvent(new javafx.event.ActionEvent());
            assertEquals(List.of("09:30"), written, "Enter commits");

            field.setText("25");
            other.requestFocus(); // the field loses the focus
            assertEquals(List.of("09:30"), written, "a bad value is not written");
            assertTrue(field.getPseudoClassStates().contains(TextCommit.INVALID), "and is marked");

            field.requestFocus();
            field.setText("10:00");
            assertFalse(field.getPseudoClassStates().contains(TextCommit.INVALID), "a good value lifts the mark");
            other.requestFocus();
            assertEquals(List.of("09:30", "10:00"), written, "leaving the field commits");

            field.setText("11:00"); // set by the window, the field not focused: written at once
            assertEquals(List.of("09:30", "10:00", "11:00"), written);
            stage.hide();
        });
    }
}
