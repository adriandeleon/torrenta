package com.torrenta.ui;

import java.util.Locale;
import java.util.Optional;

import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import atlantafx.base.theme.Styles;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The one question asked before something is removed: the torrent list, the RSS tab and every
 * list in Settings ask it the same way, with a Remove button and Cancel, so nothing goes on a
 * single click anywhere. The Remove button is red ({@code danger}), never the accent.
 */
final class RemoveConfirm {

    /** What is being removed; each has a header and a question naming it. */
    enum Kind {
        FEED,
        RULE,
        WATCH_FOLDER,
        SEARCH_PROVIDER,
        ENGINE_PROFILE,
        CATEGORY,
        TAG,
        VIEW,
        TRACKER,
        WEB_SEED;

        /** The catalogue segment: {@code confirm.remove.<key>}. */
        String key() {
            String[] words = name().toLowerCase(Locale.ROOT).split("_");
            StringBuilder out = new StringBuilder(words[0]);
            for (int i = 1; i < words.length; i++)
                out.append(Character.toUpperCase(words[i].charAt(0))).append(words[i].substring(1));
            return out.toString();
        }
    }

    private RemoveConfirm() {}

    /** "Remove feed", the dialog's header. */
    static String header(Kind kind) {
        return tr("confirm.remove." + kind.key() + ".header");
    }

    /** "Remove the feed “Linux ISOs” and its articles? …", worded by what the removal does. */
    static String question(Kind kind, String name) {
        return tr("confirm.remove." + kind.key(), name);
    }

    /** FX thread. Asks before removing {@code name}; true when Remove was pressed. */
    static boolean ask(Window owner, Kind kind, String name) {
        return ask(owner, header(kind), question(kind, name), tr("common.remove"));
    }

    /** FX thread. The question itself, for a removal worded its own way; true on {@code button}. */
    /** The capture hook's answer to the next question, which is then not shown; null for a person's. */
    static @Nullable Boolean answerForCapture;

    static boolean ask(Window owner, String header, String text, String button) {
        return ask(owner, header, header, text, button);
    }

    /**
     * FX thread. A question before a destructive action whose window title is not its header (CONF-12:
     * every question goes through here, so the capture hook answers it and a test never presses a
     * native button); true on {@code button}.
     */
    static boolean ask(Window owner, String title, String header, String text, String button) {
        Boolean captured = takeCaptured();
        if (captured != null) return captured;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, text);
        confirm.setTitle(title);
        confirm.setHeaderText(header);
        if (owner != null) confirm.initOwner(owner);
        DialogPanes.styled(confirm.getDialogPane());
        ButtonType yes = destructive(confirm, button);
        Optional<ButtonType> answer = confirm.showAndWait();
        return answer.isPresent() && answer.get() == yes;
    }

    /**
     * FX thread. A question before something that is not destructive (connecting Settings Sync,
     * which takes in another machine's settings): OK and Cancel, OK the default; true on OK. The
     * capture hook answers it as it answers {@link #ask} (CONF-12).
     */
    static boolean askPlain(Window owner, String header, String text) {
        Boolean captured = takeCaptured();
        if (captured != null) return captured;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, text);
        confirm.setTitle(header);
        confirm.setHeaderText(header);
        if (owner != null) confirm.initOwner(owner);
        DialogPanes.styled(confirm.getDialogPane());
        StockButtons.translate(confirm);
        return StockButtons.confirmed(confirm.showAndWait());
    }

    /** The hook's answer, taken so it answers one question only; null for a person's. */
    private static @Nullable Boolean takeCaptured() {
        Boolean captured = answerForCapture;
        answerForCapture = null;
        return captured;
    }

    /**
     * Makes {@code ask} a question before a destructive action (Pauta CONF-03, CONF-13): its
     * buttons become the action's own verb, red, and Cancel, which is the default and has the
     * opening focus, so an Enter in a question that has just opened keeps what the person has.
     * The red one runs from a click or from Tab then Space. Returns the action's button type.
     */
    static ButtonType destructive(Alert ask, String verb) {
        ButtonType yes = new ButtonType(verb, ButtonType.OK.getButtonData());
        ButtonType no = StockButtons.cancel();
        ask.getButtonTypes().setAll(yes, no);
        Button action = (Button) ask.getDialogPane().lookupButton(yes);
        action.getStyleClass().add(Styles.DANGER);
        action.setDefaultButton(false);
        ((Button) ask.getDialogPane().lookupButton(no)).setDefaultButton(true);
        return yes;
    }
}
