package com.torrenta.ui;

import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import javafx.application.Platform;

import com.sun.glass.ui.Application;
import com.sun.glass.ui.Menu;
import com.sun.glass.ui.MenuItem;
import org.jspecify.annotations.Nullable;

/**
 * About and Settings in macOS's application menu, the one named after the app, where every Mac app
 * keeps them (ABOUT-01, WIN-15, Pauta 6.2.0). Mirada's. JavaFX builds that menu itself (Hide, Hide
 * Others, Show All, Quit) and offers no way to add to it: a {@code MenuBar} on the system menu bar
 * only gets the menus after it. Glass's {@code MacApplication.getAppleMenu} hands out the menu, and
 * Glass's own menu items go into it.
 *
 * <p>{@code MacApplication} is in {@code com.sun.glass.ui.mac}, which exists only in macOS's
 * JavaFX, so it is reached by reflection, and its method is invoked only once made accessible,
 * which takes the package opened to Torrenta: the macOS launchers pass {@code --add-opens
 * javafx.graphics/com.sun.glass.ui.mac=com.torrenta} (the pom's {@code glass.mac.option}, and
 * dev-run.sh on a Mac). Without it the menu stays JavaFX's, and About and Settings are still in the
 * Help and File menus and the palette.
 *
 * <p>The Settings item has no key equivalent of its own: macOS would run it before the window's key
 * handling and go on showing {@code ⌘,} after the key was rebound. Its title shows the chord the
 * window binds to {@code app.settings} instead, and {@link #refresh} writes it again on a rebind.
 */
final class MacAppMenu {

    private static final Logger LOG = Logger.getLogger(MacAppMenu.class.getName());

    private MacAppMenu() {}

    /** The Settings item once installed (a Glass {@code MenuItem}), and what writes its title. */
    private static @Nullable Object settingsItem;

    private static @Nullable Supplier<String> settingsTitle;

    private static boolean installed;

    /** A row's title as the system menu bar shows chords: the label, then the chord's words. */
    static String title(String label, String chord) {
        return chord.isEmpty() ? label : label + "   " + chord;
    }

    /**
     * FX thread, macOS only: puts {@code about} and {@code settings} at the top of the application
     * menu. Once per JVM; a later window's call only takes over the actions' targets. Says what it
     * did, or why it did nothing, for the log.
     */
    static String install(String aboutTitle, Runnable about, Supplier<String> settingsTitle, Runnable settings) {
        aboutAction = about;
        settingsAction = settings;
        MacAppMenu.settingsTitle = settingsTitle;
        if (installed) {
            refresh();
            return "installed";
        }
        Module ours = MacAppMenu.class.getModule();
        Module javafx = Platform.class.getModule();
        if (ours.isNamed()
                && (!javafx.isExported("com.sun.glass.ui", ours) || !javafx.isOpen("com.sun.glass.ui.mac", ours))) {
            LOG.warning("No application menu items: com.sun.glass.ui.mac is not open to Torrenta");
            return "none (com.sun.glass.ui.mac not open)";
        }
        String said = Glass.install(aboutTitle, settingsTitle.get());
        installed = said.startsWith("about");
        return said;
    }

    /** Writes the Settings item's title again, its chord the one bound now. */
    static void refresh() {
        Object item = settingsItem;
        Supplier<String> title = settingsTitle;
        if (item != null && title != null) Glass.retitle(item, title.get());
    }

    /** What the items run: the latest window's. */
    private static volatile @Nullable Runnable aboutAction;

    private static volatile @Nullable Runnable settingsAction;

    private static void run(@Nullable Runnable action) {
        if (action != null) action.run();
    }

    /** Everything that names a Glass menu class, apart. */
    static final class Glass {

        private Glass() {}

        static String install(String aboutTitle, String settingsTitle) {
            Application glass = Application.GetApplication();
            if (glass == null) return "none (no Glass application)";
            Object found;
            try {
                // MacApplication is package-private: a public method of it is refused unless made
                // accessible first.
                java.lang.reflect.Method getAppleMenu = glass.getClass().getMethod("getAppleMenu");
                getAppleMenu.setAccessible(true);
                found = getAppleMenu.invoke(glass);
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.log(Level.WARNING, "No application menu items", e);
                return "none (" + e + ")";
            }
            if (!(found instanceof Menu menu)) return "none (no application menu)";
            menu.insert(glass.createMenuItem(aboutTitle, callback(() -> run(aboutAction))), 0);
            menu.insert(MenuItem.Separator, 1);
            MenuItem item =
                    glass.createMenuItem(settingsTitle, callback(() -> run(settingsAction))); // no key equivalent
            menu.insert(item, 2);
            menu.insert(MenuItem.Separator, 3);
            settingsItem = item;
            return "about, settings";
        }

        static void retitle(Object item, String title) {
            if (item instanceof MenuItem menuItem) menuItem.setTitle(title);
        }

        private static MenuItem.Callback callback(Runnable action) {
            return new MenuItem.Callback() {
                @Override
                public void action() {
                    // Outside the native callback, as a menu row's action runs.
                    Platform.runLater(action);
                }

                @Override
                public void validate() {}
            };
        }
    }
}
