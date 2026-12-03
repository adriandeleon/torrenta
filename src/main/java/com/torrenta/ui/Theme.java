package com.torrenta.ui;

import java.util.function.Supplier;

import javafx.application.Application;
import javafx.application.ColorScheme;
import javafx.application.Platform;

import atlantafx.base.theme.CupertinoDark;
import atlantafx.base.theme.CupertinoLight;
import atlantafx.base.theme.NordDark;
import atlantafx.base.theme.NordLight;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * A theme: the control stylesheet for the application's windows and whether it is dark, applied with
 * {@link #apply()} and switched live from Settings.
 *
 * <p>The Editora pair is "Caret &amp; Ink", carried over from Editora and Termina (same author):
 * Caret teal on Ink navy, authored on AtlantaFX's variables. Nord and Cupertino are AtlantaFX's own,
 * from the dependency, the same ones Editora offers. Every stylesheet is self-contained (the only
 * external references are modena assets that resolve out of {@code javafx.controls}).
 */
public enum Theme {
    EDITORA_LIGHT("editora-light", false, null),
    EDITORA_DARK("editora-dark", true, null),
    NORD_LIGHT("nord-light", false, NordLight::new),
    NORD_DARK("nord-dark", true, NordDark::new),
    CUPERTINO_LIGHT("cupertino-light", false, CupertinoLight::new),
    CUPERTINO_DARK("cupertino-dark", true, CupertinoDark::new),
    /** ACC-09: white on black, a yellow accent, 7:1; Windows' high-contrast mode switches to it. */
    HIGH_CONTRAST("high-contrast", true, null);

    /** The preference JavaFX reports Windows' high-contrast mode by (ACC-09). */
    static final String WINDOWS_HIGH_CONTRAST = "Windows.SPI.HighContrast";

    /** The first-run theme, and the fallback for a name the settings file holds that is not one. */
    public static final Theme DEFAULT = EDITORA_DARK;

    private final String id;
    private final boolean dark;
    private final @Nullable Supplier<atlantafx.base.theme.Theme> atlantafx;

    Theme(String id, boolean dark, @Nullable Supplier<atlantafx.base.theme.Theme> atlantafx) {
        this.id = id;
        this.dark = dark;
        this.atlantafx = atlantafx;
    }

    public String id() {
        return id;
    }

    /** The name the ChoiceBox shows, in the UI language ({@code theme.<id>}); read at call time, never cached. */
    public String displayName() {
        return tr("theme." + id);
    }

    public boolean isDark() {
        return dark;
    }

    /**
     * Puts this theme on every window, open or opened later: the stylesheet, and the light or dark scheme
     * JavaFX draws the window chrome with ({@link WindowColorScheme}). The one way a theme is applied.
     */
    public void apply() {
        current = this;
        Application.setUserAgentStylesheet(UiZoom.userAgent(stylesheet()));
        WindowColorScheme.apply(dark);
    }

    /** The theme last applied, put on again at the new size when the interface zoom changes. */
    private static @Nullable Theme current;

    /** The theme in effect again, at the zoom in effect: {@link UiZoom#apply} calls it. */
    static void reapply() {
        Theme theme = current;
        if (theme != null) Application.setUserAgentStylesheet(UiZoom.userAgent(theme.stylesheet()));
    }

    /** The user-agent stylesheet URL, as {@code Application.setUserAgentStylesheet} wants it. */
    public String stylesheet() {
        if (atlantafx == null) return resolve(Theme.class, "/com/torrenta/styles/" + id + ".css");
        // AtlantaFX answers with a class-path *path*. Applied at startup JavaFX loads that itself,
        // but a switch at runtime goes through a context class loader that is null on the FX
        // thread and fails; a full URL works both times.
        String sheet = atlantafx.get().getUserAgentStylesheet();
        return sheet.contains(":") ? sheet : resolve(atlantafx.get().getClass(), sheet);
    }

    private String resolve(Class<?> owner, String path) {
        // The precompiled form where the release build made one (PERF-17): it loads without a parse.
        var bss = StyleCompiler.precompiled(owner, path);
        if (bss != null) return bss.toExternalForm();
        var url = owner.getResource(path);
        if (url == null) throw new IllegalStateException("missing stylesheet for theme " + id + ": " + path);
        return url.toExternalForm();
    }

    /** The setting's value for "follow the system": the Editora pair, light or dark as the desktop is (ICON-16). */
    public static final String SYSTEM = "system";

    /**
     * The theme a setting asks for, the desktop's scheme and Windows' high-contrast mode read now; any
     * thread after the toolkit is up.
     */
    public static Theme forSetting(String id) {
        return forSetting(id, Platform.getPreferences().getColorScheme() == ColorScheme.DARK, highContrastOn());
    }

    /** Whether Windows' high-contrast mode is on: never elsewhere, where JavaFX reports no such thing. */
    static boolean highContrastOn() {
        return Boolean.TRUE.equals(Platform.getPreferences().get(WINDOWS_HIGH_CONTRAST));
    }

    /** Pure: while the high-contrast mode is on it wins over any setting (ACC-09); else as the setting says. */
    static Theme forSetting(String id, boolean systemDark, boolean highContrast) {
        return highContrast ? HIGH_CONTRAST : forSetting(id, systemDark);
    }

    /** Pure: {@link #SYSTEM} is Editora's light or dark by {@code systemDark}, else the theme named, else the default. */
    static Theme forSetting(String id, boolean systemDark) {
        if (SYSTEM.equals(id)) return systemDark ? EDITORA_DARK : EDITORA_LIGHT;
        return byId(id, DEFAULT);
    }

    /** What the theme picker names {@code id} by: "Follow the system", or the theme's own name. */
    public static String label(String id) {
        return SYSTEM.equals(id) ? tr("theme.system") : byId(id, DEFAULT).displayName();
    }

    /** The picker's values: the system first, then every theme. */
    public static java.util.List<String> settingValues() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        ids.add(SYSTEM);
        for (Theme t : values()) ids.add(t.id);
        return ids;
    }

    private static boolean following;

    /** The window following now, and its setting: the latest to ask, until it lets go. */
    private static @Nullable Supplier<String> followedSetting;

    private static @Nullable Runnable followedAfter;

    /**
     * FX thread: while the setting is {@link #SYSTEM}, a change of the desktop's colour scheme
     * applies the matching theme again, then runs {@code after} (the window's appearance). One
     * listener for the process; the latest window to ask is the one told.
     */
    public static void followSystem(Supplier<String> setting, Runnable after) {
        followedSetting = setting;
        followedAfter = after;
        if (following) return;
        following = true;
        Platform.getPreferences().colorSchemeProperty().addListener((o, was, now) -> {
            Supplier<String> s = followedSetting;
            Runnable a = followedAfter;
            if (s == null || a == null || !SYSTEM.equals(s.get())) return;
            forSetting(SYSTEM, now == ColorScheme.DARK, highContrastOn()).apply();
            a.run();
        });
        // ACC-09: Windows' high-contrast mode switches to the high-contrast theme while it is on, and
        // back to the chosen one when it ends, whatever the setting.
        Platform.getPreferences().addListener((javafx.collections.MapChangeListener<String, Object>) change -> {
            if (!WINDOWS_HIGH_CONTRAST.equals(change.getKey())) return;
            Supplier<String> s = followedSetting;
            Runnable a = followedAfter;
            if (s == null || a == null) return;
            forSetting(s.get()).apply();
            a.run();
        });
    }

    /** FX thread: the window that asked with {@code after} closed; nothing of it is kept (PERF-13). */
    public static void stopFollowing(Runnable after) {
        if (followedAfter == after) {
            followedAfter = null;
            followedSetting = null;
        }
    }

    public static Theme byId(String id, Theme fallback) {
        for (Theme theme : values()) {
            if (theme.id.equals(id)) return theme;
        }
        return fallback;
    }

    @Override
    public String toString() {
        return displayName();
    }
}
