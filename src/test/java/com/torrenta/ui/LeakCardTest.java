package com.torrenta.ui;

import java.util.List;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import com.torrenta.net.LeakCheck;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The leak card works from the keyboard: it opens on Check now, and Enter presses it (KBD-15, Pauta 6.2.0). */
@ExtendWith(FxToolkit.class)
class LeakCardTest {

    @Test
    void theCardOpensOnCheckNowAndBothButtonsAreInTheTabOrder() {
        int[] checks = {0};
        String[] focused = Fx.call(() -> {
            StackPane host = new StackPane(new Label("status"));
            LeakCard card = new LeakCard(host, host.getChildren().getFirst(), () -> {}, () -> checks[0]++, () -> {});
            card.update(new LeakView(LeakCheck.Verdict.PROTECTED, "fine", List.of()), false);
            Stage stage = new Stage();
            Scene scene = new Scene(host, 800, 600);
            stage.setScene(scene);
            stage.show();
            card.show();
            Node owner = scene.getFocusOwner();
            String first = owner instanceof Button b ? b.getText() : String.valueOf(owner);
            List<Button> buttons = host.lookupAll(".button").stream()
                    .filter(Button.class::isInstance)
                    .map(Button.class::cast)
                    .toList();
            for (Button b : buttons) assertTrue(b.isFocusTraversable(), b.getText());
            ((Button) owner).fire(); // what Enter or Space does on it
            card.hide();
            stage.hide();
            return new String[] {first, String.valueOf(buttons.size())};
        });
        assertEquals(com.torrenta.i18n.Messages.tr("leak.checkNow"), focused[0]);
        assertEquals("2", focused[1]);
        assertEquals(1, checks[0]);
    }
}
