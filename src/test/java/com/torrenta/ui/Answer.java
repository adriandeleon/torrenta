package com.torrenta.ui;

/**
 * Answers the next confirmation question through its capture hook (CONF-12, Pauta 6.2.0): the
 * question is never shown and no native button is pressed. Waits until the question has taken the
 * answer, which for one asked after a worker's reply comes a moment later.
 */
final class Answer {

    private Answer() {}

    static void next(boolean yes, Fx.Action action) {
        RemoveConfirm.answerForCapture = yes;
        try {
            // Handed over, not waited on: what follows the answer may open a window of its own
            // (a failed write's warning), which the test then answers.
            javafx.application.Platform.runLater(() -> {
                try {
                    action.run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            Fx.waitUntil("the question to be asked", () -> RemoveConfirm.answerForCapture == null);
        } finally {
            RemoveConfirm.answerForCapture = null;
        }
        Fx.pulse();
    }
}
