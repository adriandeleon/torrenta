package com.torrenta.ui;

import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A resize of both sizes queues one redraw for the next pulse, not two (PERF-06). */
@FxTest
class RedrawCoalesceTest {

    @Test
    void aSparklineAndTheSpeedGraphRedrawOnceAPulse() {
        Sparkline spark = Fx.call(() -> new Sparkline(Sparkline.Series.BOTH, 80, 16));
        SpeedGraph graph = Fx.call(() -> new SpeedGraph(600, false));
        Fx.run(() -> {
            Stage stage = new Stage();
            stage.setScene(new Scene(new Pane(spark, graph), 600, 400));
            stage.show();
        });
        Fx.pulse();
        Fx.run(() -> {
            spark.resize(120, 24); // width and height both move
            assertTrue(spark.redrawPending(), "one redraw queued");
            graph.resize(500, 300);
            graph.layout(); // the canvas follows its pane's new size
            assertTrue(graph.paintPending(), "one paint queued");
        });
        Fx.pulse();
        assertFalse(Fx.call(spark::redrawPending), "drawn, and no second one left");
        assertFalse(Fx.call(graph::paintPending));
    }
}
