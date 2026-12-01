package com.torrenta.ui;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

import com.torrenta.AppInfo;
import com.torrenta.PautaConformance;
import com.torrenta.PautaConformance.Conformance;
import com.torrenta.PautaConformance.Entry;
import com.torrenta.PautaConformance.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Pauta window (PWIN-01 to PWIN-08, Pauta 6.2.0), built on the real toolkit. */
@ExtendWith(FxToolkit.class)
class PautaWindowTest {

    private static final String ISSUE = "https://github.com/adriandeleon/torrenta/issues/194";

    private static Entry entry(String rule, String level, Kind kind, String reason, String link) {
        return new Entry(rule, level, "https://pauta-project.dev/6.2.0/x/#" + rule.toLowerCase(), kind, reason, link);
    }

    private static final List<Entry> SOME = List.of(
            entry(
                    "SET-11",
                    "SHOULD",
                    Kind.DEVIATION,
                    "Kept as it is.",
                    "https://github.com/adriandeleon/torrenta/blob/master/docs/decisions/0007-x.md"),
            entry("KBD-01", "MUST", Kind.PENDING, "Not yet.", ISSUE),
            entry("REL-01", "MUST", Kind.NOT_APPLICABLE, "No such target.", null),
            entry("KBD-02", "SHOULD", Kind.PENDING, "Soon.", ISSUE));

    @Test
    void theWindowGroupsTheExceptionsByKindWithTheirLinks() {
        List<String> opened = new ArrayList<>();
        PautaWindow window = Fx.call(() -> new PautaWindow(null, opened::add, SOME));
        List<String> groups = new ArrayList<>();
        List<String> rules = new ArrayList<>();
        Fx.run(() -> {
            for (var node : window.list().getChildren()) {
                if (node instanceof Label header) groups.add(header.getText());
                if (node instanceof HBox row && row.getChildren().get(0) instanceof Hyperlink id)
                    rules.add(id.getText());
            }
        });
        assertEquals(List.of("Pending", "Deviation", "Not applicable"), groups);
        assertEquals(List.of("KBD-01", "KBD-02", "SET-11", "REL-01"), rules, "MUSTs first within a kind");
        Fx.run(() -> {
            HBox first = (HBox) window.list().getChildren().get(1);
            ((Hyperlink) first.getChildren().get(0)).fire();
        });
        assertEquals(List.of("https://pauta-project.dev/6.2.0/x/#kbd-01"), opened, "the rule's own address");
        assertEquals("Pauta Conformance", Fx.call(() -> window.dialog().getTitle()));
        Fx.run(() -> window.copyButton().fire());
        assertEquals("Copied", Fx.call(() -> window.copyButton().getText()));
    }

    @Test
    void noExceptionsIsOneLine() {
        PautaWindow window = Fx.call(() -> new PautaWindow(null, url -> {}, List.of()));
        String text = Fx.call(() -> ((Label) window.list().getChildren().get(0)).getText());
        assertEquals(
                "No exceptions: " + AppInfo.NAME + " meets every MUST and SHOULD of Pauta " + AppInfo.PAUTA_EDITION
                        + ".",
                text);
        assertEquals("", PautaWindow.counts(List.of()));
    }

    @Test
    void theBundledListOpens() {
        PautaWindow window = Fx.call(() -> new PautaWindow(null, url -> {}));
        assertTrue(Fx.call(() -> window.list().getChildren().size())
                > PautaConformance.exceptions().size());
    }

    @Test
    void theMeaningAndTheCountsSayWhatIsPending() {
        assertEquals("Partial", PautaWindow.conformanceName(Conformance.PARTIAL));
        assertTrue(
                PautaWindow.meaning(Conformance.PARTIAL, SOME).endsWith("1 is pending."),
                PautaWindow.meaning(Conformance.PARTIAL, SOME));
        List<Entry> shoulds = List.of(SOME.get(0), SOME.get(3));
        assertEquals(Conformance.CORE, PautaConformance.of(shoulds));
        assertTrue(PautaWindow.meaning(Conformance.CORE, shoulds).contains("1 SHOULD is pending"));
        assertTrue(PautaWindow.meaning(Conformance.COMPLETE, List.of()).contains("meets every MUST and SHOULD"));
        assertEquals("2 pending · 1 deviation · 1 not applicable", PautaWindow.counts(SOME));
    }

    @Test
    void copyAsTextIsMarkdownWithEveryException() {
        String md = PautaWindow.markdown(SOME);
        assertTrue(md.startsWith("# Pauta " + AppInfo.PAUTA_EDITION), md);
        assertTrue(
                md.contains(
                        "\n## Pending\n\n- [KBD-01](https://pauta-project.dev/6.2.0/x/#kbd-01) MUST: Not yet. [#194]("
                                + ISSUE + ")\n"),
                md);
        assertTrue(md.contains("## Not applicable\n\n- [REL-01]"), md);
        assertFalse(
                md.contains("[REL-01](https://pauta-project.dev/6.2.0/x/#rel-01) MUST: No such target. ["),
                "no link, none shown");
        assertTrue(md.endsWith(AppInfo.pautaUrl() + "\n"), md);
        assertTrue(PautaWindow.markdown(List.of()).contains("No exceptions"));
    }
}
