package com.torrenta.ui;

import java.nio.file.Path;

import javafx.scene.Node;
import javafx.scene.control.Label;

import com.torrenta.engine.EngineEvent;
import com.torrenta.engine.FakeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The status bar's error count is the message history's unread errors, and a click opens it (MLOG-02, -06). */
@ExtendWith(FxToolkit.class)
class ErrorBadgeTest {

    @Test
    void anErrorIsCountedAndAClickOpensTheHistoryWhichMarksItRead(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine();
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            // The Sync badge shares the style: the count is the one whose words say errors.
            java.util.function.Supplier<java.util.List<Label>> counts =
                    () -> Fx.call(() -> f.stage.getScene().getRoot().lookupAll(".error-badge").stream()
                            .filter(Label.class::isInstance)
                            .map(Label.class::cast)
                            .filter(l -> l.isVisible() && l.getText().endsWith("error")
                                    || l.isVisible() && l.getText().endsWith("errors"))
                            .toList());
            assertTrue(counts.get().isEmpty(), "no error yet");
            engine.emit(EngineEvent.session(EngineEvent.Level.ERROR, "the disk is full"));
            engine.emit(EngineEvent.session(EngineEvent.Level.WARNING, "a tracker is slow"));
            Fx.waitUntil("the count", () -> !counts.get().isEmpty());
            Label badge = counts.get().getFirst();
            assertEquals("1 error", Fx.call(badge::getText));
            Fx.run(() -> badge.getOnMouseClicked().handle(null));
            Fx.pulse();
            Node history = Fx.call(() -> f.stage.getScene().getRoot().lookup(".message-log"));
            assertTrue(history != null && Fx.call(history::isVisible), "the message history is open");
            assertFalse(Fx.call(badge::isVisible), "opening it marked the error read");
        }
    }
}
