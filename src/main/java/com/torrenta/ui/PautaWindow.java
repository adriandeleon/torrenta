package com.torrenta.ui;

import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.function.Consumer;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Window;

import com.torrenta.AppInfo;
import com.torrenta.PautaConformance;
import com.torrenta.PautaConformance.Conformance;
import com.torrenta.PautaConformance.Entry;
import com.torrenta.PautaConformance.Kind;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The Pauta window, the app template's (PWIN-01 to PWIN-08): the edition, the conformance with what
 * it means, a count per kind, and every exception the app records, built like About. It reads
 * {@code pauta.json} through {@link PautaConformance} and the edition from {@link AppInfo}; it holds
 * no rule IDs or conformance names of its own (PWIN-03). Opened by {@code help.pauta}: the Help
 * menu, the palette and About's conformance link.
 */
public final class PautaWindow {

    private final Dialog<Void> dialog = new Dialog<>();
    private final VBox list = new VBox(2);
    private final Button copy = new Button(tr("pauta.copy"));

    public PautaWindow(@Nullable Window owner, Consumer<String> openUrl) {
        this(owner, openUrl, PautaConformance.exceptions());
    }

    PautaWindow(@Nullable Window owner, Consumer<String> openUrl, List<Entry> exceptions) {
        List<Entry> sorted = PautaConformance.sorted(exceptions);
        Conformance conformance = PautaConformance.of(exceptions);
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle(tr("dialog.pauta.title"));
        dialog.getDialogPane().getStyleClass().addAll("about-dialog", "pauta-dialog");
        dialog.getDialogPane()
                .getStylesheets()
                .add(PautaWindow.class
                        .getResource("/com/torrenta/styles/app.css")
                        .toExternalForm());
        Fonts.installUiFont(dialog.getDialogPane());

        Label edition = new Label(tr("pauta.edition", AppInfo.PAUTA_EDITION));
        edition.getStyleClass().add("about-name");
        Label pill = new Label(conformanceName(conformance));
        pill.getStyleClass().addAll("pauta-conformance", conformance.key());
        Label meaning = new Label(meaning(conformance, exceptions));
        meaning.getStyleClass().add("about-tagline");
        meaning.setWrapText(true);
        VBox head = new VBox(4, edition, new HBox(pill), meaning);
        head.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(14, head);
        String counts = counts(exceptions);
        if (!counts.isEmpty()) {
            Label countsLabel = new Label(counts);
            countsLabel.getStyleClass().add("about-update-muted");
            content.getChildren().add(countsLabel);
        }
        fillList(sorted, openUrl);
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(320);
        scroll.getStyleClass().add("pauta-list");
        content.getChildren().add(scroll);

        VBox links = new VBox(
                2,
                link(tr("pauta.rules", AppInfo.PAUTA_EDITION), () -> openUrl.accept(AppInfo.pautaUrl())),
                link(tr("pauta.docs"), () -> openUrl.accept(AppInfo.pautaDocsUrl())));
        copy.setOnAction(e -> {
            ClipboardContent text = new ClipboardContent();
            text.putString(markdown(exceptions));
            Clipboard.getSystemClipboard().setContent(text);
            copy.setText(tr("pauta.copied"));
        });
        content.getChildren().addAll(links, copy);
        content.getStyleClass().add("about-content");
        content.setPrefWidth(600);

        dialog.getDialogPane().setContent(content);
        ButtonType close = new ButtonType(tr("common.close"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().add(close);
        if (dialog.getDialogPane().lookupButton(close) instanceof Button button) button.setDefaultButton(true);
    }

    /** One group header per kind present, then its rows; one line when there are none (PWIN-05, PWIN-08). */
    private void fillList(List<Entry> sorted, Consumer<String> openUrl) {
        if (sorted.isEmpty()) {
            Label none = new Label(tr("pauta.none", AppInfo.NAME, AppInfo.PAUTA_EDITION));
            none.setWrapText(true);
            list.getChildren().add(none);
            return;
        }
        Kind group = null;
        for (Entry entry : sorted) {
            if (entry.kind() != group) {
                group = entry.kind();
                Label header = new Label(tr("pauta.kind." + group.key()));
                header.getStyleClass().add("pauta-group");
                list.getChildren().add(header);
            }
            list.getChildren().add(row(entry, openUrl));
        }
    }

    /** The rule's ID linked to its address in this edition, its level, the reason and the entry's link. */
    private static Node row(Entry entry, Consumer<String> openUrl) {
        Hyperlink id = new Hyperlink(entry.rule());
        id.getStyleClass().add("pauta-rule");
        id.setOnAction(e -> openUrl.accept(entry.url()));
        id.setMinWidth(80);
        Label level = new Label(entry.level());
        level.getStyleClass().addAll("about-update-muted", "pauta-level");
        level.setMinWidth(56);
        TextFlow reason = new TextFlow(new Text(entry.reason()));
        reason.getStyleClass().add("pauta-reason");
        String target = entry.link();
        if (target != null) {
            Hyperlink link = new Hyperlink(linkText(target));
            link.setOnAction(e -> openUrl.accept(target));
            reason.getChildren().addAll(new Text(" "), link);
        }
        HBox.setHgrow(reason, Priority.ALWAYS);
        HBox row = new HBox(8, id, level, reason);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("pauta-row");
        return row;
    }

    private static String linkText(String link) {
        String issue = PautaConformance.issueNumber(link);
        if (issue != null) return issue;
        String decision = PautaConformance.decisionNumber(link);
        if (decision != null) return tr("pauta.decision", decision);
        return tr("pauta.link");
    }

    private static Hyperlink link(String text, Runnable onClick) {
        Hyperlink link = new Hyperlink(text);
        link.setOnAction(e -> onClick.run());
        return link;
    }

    /** Complete, Core or Partial, in the active language. */
    static String conformanceName(Conformance conformance) {
        return tr("pauta.conformance." + conformance.key());
    }

    /** The sentence under the pill: what the conformance means for this app (PWIN-02). */
    static String meaning(Conformance conformance, List<Entry> exceptions) {
        return switch (conformance) {
            case COMPLETE -> tr("pauta.conformance.complete.desc", AppInfo.NAME);
            case CORE ->
                tr("pauta.conformance.core.desc", AppInfo.NAME, PautaConformance.pending(exceptions, "SHOULD"));
            case PARTIAL ->
                tr("pauta.conformance.partial.desc", AppInfo.NAME, PautaConformance.pending(exceptions, "MUST"));
        };
    }

    /** "3 pending · 1 deviation"; a kind with none is left out, and no exceptions is empty. */
    static String counts(List<Entry> exceptions) {
        StringJoiner line = new StringJoiner(" · ");
        for (Map.Entry<Kind, Integer> count :
                PautaConformance.counts(exceptions).entrySet()) {
            line.add(tr("pauta.count." + count.getKey().key(), count.getValue()));
        }
        return line.toString();
    }

    /** Copy as text (PWIN-06): the edition, the conformance and the list as Markdown, one line per exception. */
    static String markdown(List<Entry> exceptions) {
        Conformance conformance = PautaConformance.of(exceptions);
        StringBuilder text = new StringBuilder();
        text.append("# ")
                .append(tr("pauta.edition", AppInfo.PAUTA_EDITION))
                .append(": ")
                .append(conformanceName(conformance))
                .append("\n\n")
                .append(meaning(conformance, exceptions))
                .append('\n');
        if (exceptions.isEmpty()) {
            text.append('\n')
                    .append(tr("pauta.none", AppInfo.NAME, AppInfo.PAUTA_EDITION))
                    .append('\n');
        }
        Kind group = null;
        for (Entry entry : PautaConformance.sorted(exceptions)) {
            if (entry.kind() != group) {
                group = entry.kind();
                text.append("\n## ").append(tr("pauta.kind." + group.key())).append("\n\n");
            }
            text.append("- [")
                    .append(entry.rule())
                    .append("](")
                    .append(entry.url())
                    .append(") ")
                    .append(entry.level())
                    .append(": ")
                    .append(entry.reason());
            String link = entry.link();
            if (link != null)
                text.append(" [")
                        .append(linkText(link))
                        .append("](")
                        .append(link)
                        .append(')');
            text.append('\n');
        }
        text.append('\n').append(AppInfo.pautaUrl()).append('\n');
        return text.toString();
    }

    public Dialog<Void> dialog() {
        return dialog;
    }

    VBox list() {
        return list;
    }

    Button copyButton() {
        return copy;
    }

    /** Shows the window without blocking the caller, as About does. */
    public void show() {
        dialog.show();
    }
}
