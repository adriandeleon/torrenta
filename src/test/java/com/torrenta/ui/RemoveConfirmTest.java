package com.torrenta.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@FxTest
class RemoveConfirmTest {

    @Test
    void aKindNamesItsKeysInCamelCase() {
        assertEquals("feed", RemoveConfirm.Kind.FEED.key());
        assertEquals("watchFolder", RemoveConfirm.Kind.WATCH_FOLDER.key());
        assertEquals("engineProfile", RemoveConfirm.Kind.ENGINE_PROFILE.key());
    }

    /** Every kind asks a question of its own that names the thing, never a bare key. */
    @ParameterizedTest
    @EnumSource(RemoveConfirm.Kind.class)
    void everyKindHasAHeaderAndAQuestionNamingTheThing(RemoveConfirm.Kind kind) {
        String header = RemoveConfirm.header(kind);
        String question = RemoveConfirm.question(kind, "Linux ISOs");
        assertFalse(header.startsWith("confirm."), header);
        assertFalse(question.startsWith("confirm."), question);
        assertTrue(question.contains("Linux ISOs"), question);
        assertTrue(header.startsWith("Remove"), header);
    }

    /**
     * CONF-13: before a destructive action Cancel is the default, alone, and the verb is red; read
     * off a question that is built and never shown (CONF-12).
     */
    @Test
    void cancelIsTheDefaultAndTheVerbIsRed() {
        java.util.List<Object> found = Fx.call(() -> {
            javafx.scene.control.Alert ask =
                    new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION, "?");
            javafx.scene.control.ButtonType yes = RemoveConfirm.destructive(ask, "Remove");
            javafx.scene.control.DialogPane pane = ask.getDialogPane();
            java.util.List<javafx.scene.control.ButtonBar.ButtonData> defaults = pane.getButtonTypes().stream()
                    .filter(t -> ((javafx.scene.control.Button) pane.lookupButton(t)).isDefaultButton())
                    .map(javafx.scene.control.ButtonType::getButtonData)
                    .toList();
            boolean red = pane.lookupButton(yes).getStyleClass().contains(atlantafx.base.theme.Styles.DANGER);
            return java.util.List.of(defaults, red);
        });
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of(java.util.List.of(javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE), true),
                found);
    }

    /** CONF-12: the hook answers one question, never shown, and is spent by it. */
    @Test
    void theHookAnswersOneQuestionOnly() {
        RemoveConfirm.answerForCapture = true;
        org.junit.jupiter.api.Assertions.assertTrue(Fx.call(() -> RemoveConfirm.ask(null, "h", "q", "Remove")));
        org.junit.jupiter.api.Assertions.assertNull(RemoveConfirm.answerForCapture, "spent");
        RemoveConfirm.answerForCapture = false;
        org.junit.jupiter.api.Assertions.assertFalse(Fx.call(() -> RemoveConfirm.askPlain(null, "h", "q")));
        org.junit.jupiter.api.Assertions.assertNull(RemoveConfirm.answerForCapture);
    }
}
