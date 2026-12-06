package com.torrenta.ui;

import java.util.List;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import org.jspecify.annotations.Nullable;

/**
 * One row of the menu bar (MENU-02, MENU-15, MENU-18; Pauta 6.2.0; Editora's {@code MainMenuBar}
 * rows). No row carries a {@code KeyCombination} accelerator: the window's chords are the scene's,
 * and the row only shows its command's chord, written in by {@link #setChord} whenever the keymap
 * moves. In the window a row is a {@link CustomMenuItem} laying out an icon column, the title, a
 * spacer and the chord in the keyboard colour, every chord of a menu starting at one column
 * ({@link #alignColumns}). On the macOS system menu bar, which draws text alone, the row is a plain
 * item whose text is the title with the chord after it, and no graphic.
 *
 * <p>An on/off row ({@link #toggle}) carries a check mark before its title while it is on, and an
 * equal blank while it is off, so its title lines up with the others'.
 */
final class MenuRow {

    /** The style class of a row whose command deletes, discards or clears (MENU-12): its title in red. */
    static final String DANGER = "danger";

    /**
     * Whether command {@code id} deletes, discards or clears something (MENU-12): its last word is a
     * remove, a delete or a clear. A Settings row's palette command is a setting, not an act, unless it
     * is a table's own Remove. Pure.
     */
    static boolean destructive(String id) {
        String last = id.substring(id.lastIndexOf('.') + 1);
        if (id.startsWith("settings.")) return last.equals("remove");
        return last.startsWith("remove") || last.startsWith("delete") || last.equals("clear");
    }

    /** The mark an on row carries before its title; an off row two en spaces of about its width. */
    static final String CHECK = "✓ ";

    private static final String BLANK = "  ";

    /** The icon column's width at 100 %, and the gaps after it and before the chord (MENU-18). */
    static final double ICON_COLUMN = 22;

    static final double TITLE_GAP = 8;
    static final double CHORD_GAP = 18;

    /** The menus' fonts at 100 % (ui-font.css, MENU-16): what a title and a chord are measured at. */
    private static final double TITLE_SIZE = 14;

    private static final double CHORD_SIZE = 11;
    private static final Text MEASURE = new Text();

    private final MenuItem item;
    private final @Nullable Label title;
    private final @Nullable Label chord;
    private final @Nullable BooleanProperty checked;
    private String titleText = "";
    private String chordText = "";

    private MenuRow(MenuItem item, @Nullable Label title, @Nullable Label chord, @Nullable BooleanProperty checked) {
        this.item = item;
        this.title = title;
        this.chord = chord;
        this.checked = checked;
        item.getProperties().put(MenuRow.class, this);
        if (checked != null) checked.addListener((o, was, now) -> draw());
    }

    /** A command's row: drawn by the window, or as text on the system menu bar. */
    static MenuRow of(@Nullable Node icon, boolean systemMenu) {
        return build(icon, systemMenu, null);
    }

    /** An on/off row, its mark following {@link #checked()}. */
    static MenuRow toggle(@Nullable Node icon, boolean systemMenu) {
        return build(icon, systemMenu, new SimpleBooleanProperty());
    }

    private static MenuRow build(@Nullable Node icon, boolean systemMenu, @Nullable BooleanProperty checked) {
        if (systemMenu) return new MenuRow(new MenuItem(), null, null, checked);
        Label title = new Label();
        title.getStyleClass().add("menu-item-title");
        Label chord = new Label();
        chord.getStyleClass().add("menu-item-chord");
        HBox content = content(iconColumn(icon), title, chord);
        // JavaFX fires a CustomMenuItem only on a click on its content node: the row's padding sits
        // outside it, so a click there did nothing and the menu stayed open. app.css moves the
        // padding onto the content (ROW_CONTENT), which then fills the whole row.
        content.getStyleClass().add(ROW_CONTENT);
        CustomMenuItem item = new CustomMenuItem(content);
        item.getStyleClass().add(ROW);
        item.setHideOnClick(true);
        return new MenuRow(item, title, chord, checked);
    }

    /**
     * A submenu laid out as a row, so it takes part in its menu's columns and its arrow lands at the
     * menu's right edge: its title drawn in the graphic (the label app.css collapses), and a chord
     * cell kept empty but as wide as the menu's widest chord. The menu keeps its text for a screen
     * reader and the system menu bar.
     */
    static MenuRow submenu(Menu menu, @Nullable Node icon, boolean systemMenu) {
        if (systemMenu) {
            MenuRow row = new MenuRow(menu, null, null, null);
            row.titleText = menu.getText();
            return row;
        }
        Label title = new Label(menu.getText());
        title.getStyleClass().add("menu-item-title");
        title.textProperty().bind(menu.textProperty());
        Label chord = new Label();
        chord.getStyleClass().add("menu-item-chord");
        chord.setVisible(false);
        menu.setGraphic(content(iconColumn(icon), title, chord));
        menu.getStyleClass().add("menu-submenu");
        MenuRow row = new MenuRow(menu, title, chord, null);
        row.titleText = menu.getText();
        return row;
    }

    MenuItem item() {
        return item;
    }

    /** The on/off state an on/off row shows; null for any other row. */
    @Nullable
    BooleanProperty checked() {
        return checked;
    }

    /** Shows an on/off row on or off; nothing for any other row. */
    void setSelected(boolean on) {
        if (checked != null) checked.set(on);
    }

    boolean isSelected() {
        return checked != null && checked.get();
    }

    void setTitle(String text) {
        titleText = text;
        draw();
    }

    /** The chord the active keymap gives the row's command, as the platform writes it; empty for none. */
    void setChord(String text) {
        chordText = text;
        draw();
    }

    String title() {
        return titleText;
    }

    String chord() {
        return chordText;
    }

    private void draw() {
        String mark = checked == null ? "" : checked.get() ? CHECK : BLANK;
        if (title != null && chord != null) {
            if (!(item instanceof Menu)) {
                title.setText(mark + titleText);
                chord.setText(chordText);
            }
        } else if (!(item instanceof Menu)) {
            item.setText(chordText.isEmpty() ? mark + titleText : mark + titleText + "   " + chordText);
        }
    }

    /** The row of {@code item}, or null for an item that is not one. */
    static @Nullable MenuRow of(MenuItem item) {
        return item.getProperties().get(MenuRow.class) instanceof MenuRow row ? row : null;
    }

    /** What an item reads as, whichever way it is drawn: its row's title, else its own text. */
    static String titleOf(MenuItem item) {
        MenuRow row = of(item);
        if (row != null) return row.titleText;
        return item.getText() == null ? "" : item.getText();
    }

    /** The chord an item shows: its row's, else its accelerator's text; empty for none. */
    static String chordOf(MenuItem item) {
        MenuRow row = of(item);
        if (row != null) return row.chordText;
        return item.getAccelerator() == null ? "" : item.getAccelerator().getDisplayText();
    }

    /** Whether an item shows a glyph: in its row's icon column, or as its graphic. */
    static boolean hasIcon(MenuItem item) {
        if (item instanceof CustomMenuItem custom
                && custom.getContent() instanceof HBox box
                && box.getChildren().getFirst() instanceof StackPane icon)
            return !icon.getChildren().isEmpty();
        if (item instanceof Menu
                && item.getGraphic() instanceof HBox box
                && box.getChildren().getFirst() instanceof StackPane icon)
            return !icon.getChildren().isEmpty();
        return item.getGraphic() != null;
    }

    /** The row's nodes: icon column, title, a spacer, chord; its accessible text the title and chord. */
    private static HBox content(StackPane icon, Label title, Label chord) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox box = new HBox(icon, title, spacer, chord);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setMaxWidth(Double.MAX_VALUE);
        // Through a binding the row holds: a listener on the static factor itself would keep every
        // row, and the window behind it, alive for good (the test fork ran out of heap).
        DoubleBinding zoom = UiZoom.times(1);
        zoom.addListener((o, was, now) -> margins(title, chord));
        box.getProperties().put(ZOOM_KEY, zoom);
        margins(title, chord);
        // A row drawn from nodes has no text of its own: a screen reader reads its content's.
        box.accessibleTextProperty()
                .bind(Bindings.createStringBinding(
                        () -> spoken(title.getText(), chord.isVisible() ? chord.getText() : ""),
                        title.textProperty(),
                        chord.textProperty()));
        return box;
    }

    private static void margins(Label title, Label chord) {
        double f = UiZoom.factor().get();
        HBox.setMargin(title, new Insets(0, 0, 0, TITLE_GAP * f));
        HBox.setMargin(chord, new Insets(0, 0, 0, CHORD_GAP * f));
    }

    /** What a screen reader says for a row: its title without the mark, then its chord. Pure. */
    static String spoken(@Nullable String title, @Nullable String chord) {
        String name =
                title == null ? "" : title.replace(CHECK, "").replace(BLANK, "").strip();
        return chord == null || chord.isBlank() ? name : name + ", " + chord;
    }

    /** The icon column: the glyph, or an empty box as wide, so every title starts at one x. */
    private static StackPane iconColumn(@Nullable Node icon) {
        StackPane holder = new StackPane();
        holder.getStyleClass().add("menu-item-icon");
        holder.setAlignment(Pos.CENTER);
        UiZoom.bind(holder.minWidthProperty(), ICON_COLUMN);
        UiZoom.bind(holder.prefWidthProperty(), ICON_COLUMN);
        UiZoom.bind(holder.maxWidthProperty(), ICON_COLUMN);
        if (icon != null) holder.getChildren().add(icon);
        return holder;
    }

    /**
     * Gives every title in {@code items} the widest one's width, and every submenu's chord cell the
     * widest chord, so the menu's chords start at one column and its arrows end at its edge: what a
     * native accelerator column would do. A row is laid out at its own width and never stretched, so
     * a spacer alone would leave each chord where its own title ended. Run as the menu shows.
     */
    static void alignColumns(List<MenuItem> items) {
        double f = UiZoom.factor().get();
        double widest = 0;
        String widestChord = "";
        double chordWidth = 0;
        for (MenuItem item : items) {
            MenuRow row = of(item);
            if (row == null || row.title == null || !item.isVisible()) continue;
            widest = Math.max(widest, width(row.title.getText(), TITLE_SIZE * f));
            if (!(item instanceof Menu)) {
                double w = width(row.chordText, CHORD_SIZE * f);
                if (w > chordWidth) {
                    chordWidth = w;
                    widestChord = row.chordText;
                }
            }
        }
        double column = Math.ceil(widest) + 2 * f;
        for (MenuItem item : items) {
            MenuRow row = of(item);
            if (row == null || row.title == null || row.chord == null) continue;
            row.title.setMinWidth(column);
            row.title.setPrefWidth(column);
            if (item instanceof Menu) row.chord.setText(widestChord);
        }
    }

    private static double width(String text, double size) {
        MEASURE.setFont(Font.font("Inter", size));
        MEASURE.setText(text);
        return MEASURE.getLayoutBounds().getWidth();
    }

    /** The style class of a command's row, whose container app.css leaves unpadded. */
    static final String ROW = "menu-row";

    /** The style class of a row's content, which carries the row's padding so a click anywhere lands on it. */
    static final String ROW_CONTENT = "menu-row-content";

    /** The style class of a row that cannot run now (KBD-04): drawn grayed, still hovered and pressed. */
    static final String UNAVAILABLE = "unavailable";

    private static final String REASON_TIP = MenuRow.class.getName() + ".reason";
    private static final String ZOOM_KEY = MenuRow.class.getName() + ".zoom";

    /**
     * Shows a row as available, or as unavailable with {@code reason}: grayed, the reason its tooltip
     * and its accessible help, never disabled, since a disabled node shows no tooltip (KBD-04).
     */
    static void showAvailability(CustomMenuItem item, @Nullable String reason) {
        item.getStyleClass().remove(UNAVAILABLE);
        javafx.scene.Node content = item.getContent();
        Object old = content.getProperties().remove(REASON_TIP);
        if (old instanceof javafx.scene.control.Tooltip tip) javafx.scene.control.Tooltip.uninstall(content, tip);
        content.setAccessibleHelp(reason);
        if (reason == null) return;
        item.getStyleClass().add(UNAVAILABLE);
        javafx.scene.control.Tooltip tip = Tooltips.of(reason);
        javafx.scene.control.Tooltip.install(content, tip);
        content.getProperties().put(REASON_TIP, tip);
    }

    /** The reason a row shows, or null when it can run: the test's. */
    static @Nullable String reasonOf(CustomMenuItem item) {
        return item.getStyleClass().contains(UNAVAILABLE) ? item.getContent().getAccessibleHelp() : null;
    }
}
