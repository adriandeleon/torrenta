package com.torrenta.ui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Separator;
import javafx.scene.control.ToolBar;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The main toolbar (TBAR-04, -05, -06, -07, -14, -15; Pauta 6.2.0). */
@FxTest
class ToolbarFxTest {

    private static final PseudoClass ON = PseudoClass.getPseudoClass("on");

    private static FakeEngine engine() {
        return new FakeEngine().put(FakeEngine.torrent("a1", "Alpha", TorrentState.DOWNLOADING, 0.5));
    }

    /** TBAR-15: a narrow band overflows the icon cluster, never the tail, which stays at the right edge. */
    @Test
    void aNarrowWindowOverflowsTheClusterAndKeepsTheTail(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            List<ToolBar> bars = Fx.call(f.window::toolbarsForTest);
            ToolBar cluster = bars.get(0);
            ToolBar tail = bars.get(1);
            assertEquals(2, tail.getItems().size(), "Simple mode's switch and Settings");
            assertFalse(cluster.getItems().stream().anyMatch(tail.getItems()::contains));
            assertFalse(Fx.call(() -> overflowing(cluster)), "a wide window shows every icon");

            // The status bar keeps the window wider than the toolbar needs, so the band is narrowed
            // itself, as a narrower window would narrow it.
            Fx.run(() -> ((javafx.scene.layout.Region) tail.getParent()).setMaxWidth(300));
            Fx.waitUntil("the cluster to overflow", () -> overflowing(cluster));
            Fx.pulse();
            Fx.run(() -> {
                Node settings = tail.getItems().get(1);
                assertTrue(settings.isVisible() && settings.getScene() != null, "Settings stays");
                Bounds b = settings.localToScene(settings.getBoundsInLocal());
                double right = tail.getParent()
                        .localToScene(tail.getParent().getBoundsInLocal())
                        .getMaxX();
                assertTrue(
                        right - b.getMaxX() < 16, "flush with the bar's right edge: " + b.getMaxX() + " of " + right);
                assertTrue(right <= 302, "the band as narrowed: " + right);
            });
        }
    }

    private static boolean overflowing(ToolBar bar) {
        Node chevron = bar.lookup(".tool-bar-overflow-button");
        return chevron != null && chevron.isVisible();
    }

    /** TBAR-05: Simple mode's hidden groups leave no stray separator; all come back after. */
    @Test
    void hiddenGroupsLeaveNoStraySeparator(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            ToolBar cluster = Fx.call(() -> f.window.toolbarsForTest().getFirst());
            int separators = Fx.call(() -> (int) cluster.getItems().stream()
                    .filter(n -> n instanceof Separator && n.isVisible())
                    .count());
            assertEquals(2, separators, "both groups' gaps show in the full window");
            f.action("toggle-simple");
            Fx.run(() -> assertTidy(cluster));
            f.action("toggle-simple");
            Fx.run(() -> {
                assertTidy(cluster);
                assertEquals(
                        separators,
                        cluster.getItems().stream()
                                .filter(n -> n instanceof Separator && n.isVisible())
                                .count());
            });
        }
    }

    private static void assertTidy(ToolBar bar) {
        List<Node> shown = new ArrayList<>();
        for (Node n : bar.getItems()) if (n.isVisible()) shown.add(n);
        assertFalse(shown.isEmpty());
        assertFalse(shown.getFirst() instanceof Separator, "leading");
        assertFalse(shown.getLast() instanceof Separator, "trailing");
        for (int i = 1; i < shown.size(); i++)
            assertFalse(shown.get(i) instanceof Separator && shown.get(i - 1) instanceof Separator, "doubled");
        for (Node n : bar.getItems()) if (n instanceof Separator) assertEquals(n.isVisible(), n.isManaged());
    }

    /** TBAR-07: the palette's button looks on while the palette is up, and off once it closes. */
    @Test
    void thePalettesButtonLooksOnWhileItShows(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, engine())) {
            Button button = Fx.call(() ->
                    (Button) f.window.toolbarsForTest().getFirst().getItems().getLast());
            assertFalse(Fx.call(() -> button.getPseudoClassStates().contains(ON)));
            f.action("palette");
            assertTrue(Fx.call(() -> button.getPseudoClassStates().contains(ON)), "on while it shows");
            f.action("focus-key:ESCAPE");
            assertFalse(Fx.call(() -> button.getPseudoClassStates().contains(ON)), "off once it closes");
            Button simple = Fx.call(() ->
                    (Button) f.window.toolbarsForTest().getLast().getItems().getFirst());
            f.action("toggle-simple");
            assertTrue(Fx.call(() -> simple.getPseudoClassStates().contains(ON)), "Simple mode's switch too");
            f.action("toggle-simple");
        }
    }

    /** TBAR-14: one delay, 400 ms, for every tooltip, made in one place. */
    @Test
    void everyTooltipWaitsTheSameAndIsMadeInOnePlace() throws IOException {
        assertEquals(400, Fx.call(() -> Tooltips.of("x").getShowDelay().toMillis()), 0.1);
        assertEquals(400, Fx.call(() -> Tooltips.of().getShowDelay().toMillis()), 0.1);
        List<String> elsewhere = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                if (p.getFileName().toString().equals("Tooltips.java")) continue;
                String text = Files.readString(p);
                if (text.contains("new Tooltip(") || text.contains("new javafx.scene.control.Tooltip("))
                    elsewhere.add(p.toString());
            }
        }
        assertEquals(List.of(), elsewhere, "a tooltip made outside Tooltips");
        // Not in the stylesheets too: a duration does not survive the packaged app's .bss (StyleCompiler).
        assertFalse(css().contains("-fx-show-delay"));
    }

    /** TBAR-04 and TBAR-06: no rule between a toolbar's groups, and none inside the top band. */
    @Test
    void theGroupsArePartedBySpaceAndTheTopBarsAreOneBand() {
        String css = css();
        assertTrue(css.contains(".tool-bar .separator > .line {\n    -fx-border-color: transparent;"));
        assertTrue(
                css.contains(".chrome-band,\n.chrome-band > .menu-bar {\n    -fx-background-color: -color-bg-subtle;"));
        String toolbar =
                css.substring(css.indexOf(".main-toolbar {"), css.indexOf("}", css.indexOf(".main-toolbar {")));
        assertTrue(toolbar.contains("-fx-border-color: transparent;"), toolbar);
        String header =
                css.substring(css.indexOf(".window-header {"), css.indexOf("}", css.indexOf(".window-header {")));
        assertFalse(header.contains("-color-border"), "no hairline under the menu bar: " + header);
    }

    private static String css() {
        try (InputStream in = ToolbarFxTest.class.getResourceAsStream("/com/torrenta/styles/app.css")) {
            // A Windows checkout writes CRLF; the rules are compared as written, with LF.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
