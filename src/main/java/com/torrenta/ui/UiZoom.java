package com.torrenta.ui;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Window;

import com.torrenta.store.Settings;
import org.jspecify.annotations.Nullable;

/**
 * The interface zoom (WIN-12, Pauta 6.2.0), Mirada's and the app template's: one setting,
 * {@link Settings#uiZoom}, scales the whole chrome. The stylesheets are written at 100 % in pixels;
 * at any other zoom every window gets a copy of each with every pixel length multiplied
 * ({@link #scale}), the root font size among them, so every font follows one root size and the
 * menus' 14 and 11 px follow too (MENU-16). The control theme is scaled the same way
 * ({@link #userAgent}). The sizes the code fixes (a glyph's box, the palette's width, a row's
 * height) are bound to {@link #factor} instead ({@link #bind}, {@link #times}).
 *
 * <p>At 100 % every sheet is the bundled file and nothing is read or scaled: the zoom costs start-up
 * nothing. Another zoom reads and scales each sheet once and keeps it (a {@code data:} URL); a change
 * swaps the URLs on every window's scene, and on a window that was hidden as it shows again.
 */
public final class UiZoom {

    /** One step of Zoom In or Zoom Out, in percent. */
    public static final int STEP = 10;

    /** The app's own stylesheets the zoom scales, under {@code /com/torrenta/styles/}. */
    static final List<String> SHEETS = List.of("app.css", "add-dialog.css", "settings.css", "ui-font.css");

    private static final String STYLES = "/com/torrenta/styles/";

    /** A pixel length: a number with {@code px}, not part of a word, a selector or a colour. */
    private static final Pattern PX = Pattern.compile("(?<![\\w.#-])(-?\\d*\\.?\\d+)px\\b");

    private static final ReadOnlyDoubleWrapper FACTOR = new ReadOnlyDoubleWrapper(1);

    /** Each scaled sheet by "url@percent", as a data: URL; and every URL handed out, by the sheet's name. */
    private static final Map<String, String> SCALED = new ConcurrentHashMap<>();

    private static final Map<String, String> NAME_OF = new ConcurrentHashMap<>();

    private static volatile int percent = Settings.DEFAULT_UI_ZOOM;
    private static boolean watching;

    private UiZoom() {}

    /** The zoom in effect, in percent. */
    public static int percent() {
        return percent;
    }

    /** The zoom as a factor, 1 at 100 %. */
    public static ReadOnlyDoubleProperty factor() {
        return FACTOR.getReadOnlyProperty();
    }

    /** One step larger, up to the largest. Pure. */
    static int in(int percent) {
        return Settings.clampUiZoom(percent + STEP);
    }

    /** One step smaller, down to the smallest. Pure. */
    static int out(int percent) {
        return Settings.clampUiZoom(percent - STEP);
    }

    /**
     * Applies the zoom to the whole app at once: the control theme, the app's sheets on every open
     * window, and every size bound to {@link #factor}. A zoom already in effect does nothing, so the
     * default costs start-up nothing. FX thread.
     */
    public static void apply(int value) {
        int next = Settings.clampUiZoom(value);
        if (next == percent) return;
        percent = next;
        FACTOR.set(next / 100.0);
        watch();
        Theme.reapply();
        for (Window window : Window.getWindows()) restyle(window.getScene());
    }

    /** From the first change on, a window that shows again picks up the zoom it missed while hidden. */
    private static void watch() {
        if (watching) return;
        watching = true;
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) restyle(window.getScene());
            }
        });
    }

    /** Swaps every one of the app's sheets on {@code scene}, and on its root (a dialog's pane), for the zoom's. */
    static void restyle(@Nullable Scene scene) {
        if (scene == null) return;
        swap(scene.getStylesheets());
        Parent root = scene.getRoot();
        if (root != null) swap(root.getStylesheets());
    }

    private static void swap(ObservableList<String> sheets) {
        for (int i = 0; i < sheets.size(); i++) {
            String name = NAME_OF.get(sheets.get(i));
            if (name == null) continue;
            String now = sheet(name);
            if (!now.equals(sheets.get(i))) sheets.set(i, now);
        }
    }

    /** The URL of one of the app's stylesheets ({@code app.css}) at the zoom in effect. */
    public static String sheet(String name) {
        String bundled = Objects.requireNonNull(UiZoom.class.getResource(STYLES + name), name)
                .toExternalForm();
        String url = percent == Settings.DEFAULT_UI_ZOOM ? bundled : scaled(bundled);
        NAME_OF.putIfAbsent(url, name);
        NAME_OF.putIfAbsent(bundled, name);
        return url;
    }

    /** The control theme's stylesheet URL at the zoom in effect: as given at 100 %, else a scaled copy. */
    static String userAgent(String url) {
        return percent == Settings.DEFAULT_UI_ZOOM ? url : scaled(url);
    }

    private static String scaled(String url) {
        int at = percent;
        return SCALED.computeIfAbsent(url + "@" + at, k -> dataUrl(scale(text(url), at)));
    }

    private static String text(String url) {
        try (InputStream in = URI.create(url).toURL().openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A stylesheet at {@code percent}: every pixel length multiplied, rounded to a hundredth. A bare
     * number (a border's width in a shorthand, a shadow's radius) is left alone. Pure.
     */
    static String scale(String css, int percent) {
        if (percent == Settings.DEFAULT_UI_ZOOM) return css;
        double factor = percent / 100.0;
        Matcher m = PX.matcher(css);
        StringBuilder out = new StringBuilder(css.length() + 256);
        while (m.find()) {
            double scaled = Math.round(Double.parseDouble(m.group(1)) * factor * 100) / 100.0;
            String number = scaled == Math.rint(scaled)
                    ? Long.toString((long) scaled)
                    : String.format(Locale.ROOT, "%s", scaled);
            m.appendReplacement(out, Matcher.quoteReplacement(number + "px"));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** A stylesheet as a {@code data:} URL, which a scene and the user-agent sheet both take. */
    static String dataUrl(String css) {
        return "data:text/css;base64," + Base64.getEncoder().encodeToString(css.getBytes(StandardCharsets.UTF_8));
    }

    // ---- Sizes the code fixes, at 100 %, bound to the zoom -------------------------------------

    /** {@code px} at the current zoom, following it. */
    static DoubleBinding times(double px) {
        return FACTOR.multiply(px);
    }

    /** Binds {@code property} to {@code px} at the current zoom. */
    static void bind(DoubleProperty property, double px) {
        property.bind(times(px));
    }
}
