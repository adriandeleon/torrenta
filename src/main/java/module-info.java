module com.torrenta {
    // The null annotations NullAway reads; compile-time only (pom.xml).
    requires static org.jspecify;
    requires javafx.controls;
    requires javafx.graphics;
    // The Nord and Cupertino control themes; the module opens its theme package, so the
    // stylesheets resolve to URLs from here.
    requires atlantafx.base;

    // The engine. An automatic module (no module-info, no Automatic-Module-Name), so the name is
    // derived from the jar file name — renaming or shading the jar silently breaks the build. The
    // per-OS native jar (libtorrent4j-linux etc.) is NOT required here: it holds no classes, only
    // lib/<arch>/libtorrent4j.{so,dylib,dll}, which NativeLibrary reads as a class-path or
    // module-path resource. It therefore has to be on the path by other means: ALL-MODULE-PATH in
    // scripts/dev-run.sh, the classpath under the javafx plugin, addModules in a future jlink.
    requires libtorrent4j;

    // Settings, the store and the engine log through j.u.l; nothing is lost without a handler.
    requires java.logging;

    // Fetching a .torrent from a URL for the Add dialog, and the update check.
    requires java.net.http;
    // The HTTP plumbing (com.torrenta.http) the qBittorrent-compatible API and streaming sit on.
    requires jdk.httpserver;
    // The Torznab client reads RSS with StAX.
    requires java.xml;
    // The update check's release payload gets a real parser.
    requires com.fasterxml.jackson.core;
    // The config folder's files, read and written as records (PLAT-14).
    requires com.fasterxml.jackson.databind;

    // Java2D for the tray icon and the development screen capture, the AWT system tray on
    // Windows and macOS, and on macOS the dock badge (Taskbar) and the open-file handlers
    // (Desktop). App.main forces AWT headless before any AWT class can load, except where one of
    // those is wanted (os.AwtUse).
    requires java.desktop;

    // The Linux tray backend: a StatusNotifierItem on the session bus. The transport and the
    // slf4j->JUL bridge are service providers, required explicitly so jlink includes them.
    requires org.freedesktop.dbus;
    requires org.freedesktop.dbus.transport.jre;
    requires org.slf4j.jul;

    exports com.torrenta;

    // dbus-java reflects over the exported StatusNotifierItem object and its structs, and over
    // the launcher badge's signal.
    exports com.torrenta.tray to
            org.freedesktop.dbus;
    exports com.torrenta.os to
            org.freedesktop.dbus;

    opens com.torrenta.tray to
            org.freedesktop.dbus;
    // Jackson builds the stores' records through their constructors.
    opens com.torrenta.store to
            com.fasterxml.jackson.databind;
    opens com.torrenta.engine to
            com.fasterxml.jackson.databind;
    opens com.torrenta.engine.direct to
            com.fasterxml.jackson.databind;
    opens com.torrenta.rss to
            com.fasterxml.jackson.databind;
    opens com.torrenta.os to
            org.freedesktop.dbus;
}
