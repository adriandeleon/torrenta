package com.torrenta.ui;

import java.time.Instant;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import com.torrenta.engine.EngineEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The message history card works from the keyboard alone (KBD-15, Pauta 6.2.0). */
@ExtendWith(FxToolkit.class)
class MessageLogPopupTest {

    @Test
    void tabReachesCopyAndClearAndEnterClears() {
        boolean[] cleared = Fx.call(() -> {
            MessageLog log = new MessageLog();
            log.add("one", EngineEvent.Level.INFO, Instant.now());
            log.add("two", EngineEvent.Level.ERROR, Instant.now());
            StackPane host = new StackPane(new Label("status"));
            MessageLogPopup popup = new MessageLogPopup(host, host.getChildren().getFirst(), log, () -> {});
            Stage stage = new Stage();
            stage.setScene(new Scene(host, 800, 600));
            stage.show();
            assertEquals(1, log.unreadErrors());
            popup.show();
            assertEquals(0, log.unreadErrors(), "opening the history marks its errors read (MLOG-06)");
            for (Button b : popup.buttons()) assertTrue(b.isFocusTraversable(), b.getText());
            assertEquals(2, popup.visibleLines().size());
            Button clear = popup.buttons().get(1);
            clear.requestFocus();
            clear.fire(); // what Space or Enter does on a focused button
            boolean empty = popup.visibleLines().isEmpty() && log.entries().isEmpty();
            popup.hide();
            stage.hide();
            return new boolean[] {empty, popup.isShowing()};
        });
        assertTrue(cleared[0], "Clear emptied the log");
        assertFalse(cleared[1]);
    }
}
