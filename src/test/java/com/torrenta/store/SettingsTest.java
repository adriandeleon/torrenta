package com.torrenta.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsTest {

    /** Where an older build kept the preferences, beside {@code file}: what these tests write by hand. */
    private static Path legacy(Path file) {
        return file.resolveSibling(Settings.LEGACY_FILE_NAME);
    }

    /**
     * {@code text} as an older build's file beside {@code file}, the JSON a load made of the last one
     * gone, so the next load reads this.
     */
    private static void writeOld(Path file, String text) throws IOException {
        Files.deleteIfExists(file);
        Files.deleteIfExists(file.resolveSibling(Settings.SESSION_FILE_NAME));
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(legacy(file), text);
    }

    @Test
    void missingFileMeansDefaults(@TempDir Path dir) {
        Settings settings = new Settings(dir.resolve("none").resolve(Settings.FILE_NAME));
        settings.load();
        assertEquals(Settings.defaultDownloadDir(), settings.downloadDir());
    }

    /**
     * A hand edit with a broken escape used to throw out of load() in App.main, before the window,
     * and the app never started. Now the defaults load and the file is kept for the person.
     */
    @Test
    void aMalformedEscapeNoLongerStopsTheStartAndTheFileIsKept(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        String text = "download.dir=/data\nui.theme=\\u12\n";
        writeOld(file, text);
        Settings settings = new Settings(file);

        settings.load();

        assertEquals(Settings.defaultDownloadDir(), settings.downloadDir());
        assertEquals(text, Files.readString(ConfigBackup.backupOf(legacy(file))));
    }

    /** Off the caller's thread (the FX thread, a keystroke at a time), and all there after a flush. */
    @Test
    void aQuietSaveIsWrittenByItsOwnThreadAndFlushWaitsForIt(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        java.util.concurrent.atomic.AtomicReference<String> savedOn =
                new java.util.concurrent.atomic.AtomicReference<>();
        settings.setOnSaved(() -> savedOn.set(Thread.currentThread().getName()));

        for (int i = 0; i < 50; i++) {
            settings.set(Settings.CONN_PORT, String.valueOf(50000 + i));
            settings.saveLater();
        }
        settings.flush();

        Settings again = new Settings(file);
        again.load();
        assertEquals("50049", again.get(Settings.CONN_PORT, ""));
        assertEquals("settings-write", savedOn.get());
    }

    /** SET-08 (Pauta 6.2.0): the window's geometry is session state, in a file of its own. */
    @Test
    void theWindowsStateIsKeptApartFromThePreferences(@TempDir Path dir) throws IOException {
        Settings s = new Settings(dir.resolve(Settings.FILE_NAME));
        s.setWindow("10,20,800,600", true);
        s.setDensity("compact");
        s.save();

        String preferences = Files.readString(dir.resolve(Settings.FILE_NAME));
        String session = Files.readString(dir.resolve(Settings.SESSION_FILE_NAME));
        assertFalse(preferences.contains(Settings.WINDOW_BOUNDS), preferences);
        assertFalse(preferences.contains(Settings.WINDOW_MAXIMIZED), preferences);
        assertTrue(preferences.contains("\"ui.density\" : \"compact\""), preferences);
        assertTrue(session.contains("\"" + Settings.WINDOW_BOUNDS + "\" : \"10,20,800,600\""), session);
        assertFalse(session.contains("ui.density"), session);

        Settings back = new Settings(dir.resolve(Settings.FILE_NAME));
        back.load();
        assertEquals("10,20,800,600", back.windowBounds());
        assertTrue(back.windowMaximized());
        assertEquals("compact", back.density());
        assertFalse(back.preferences().containsKey(Settings.WINDOW_BOUNDS), "not a preference");
    }

    /** SET-08: a file an older build wrote with the geometry among the preferences is split at the next save. */
    @Test
    void anOlderFilesGeometryMovesToTheSessionFile(@TempDir Path dir) throws IOException {
        Files.writeString(
                dir.resolve(Settings.LEGACY_FILE_NAME), Settings.WINDOW_BOUNDS + "=1,2,300,400\nui.density=compact\n");
        Settings s = new Settings(dir.resolve(Settings.FILE_NAME));
        s.load();
        assertEquals("1,2,300,400", s.windowBounds());
        assertFalse(Files.readString(dir.resolve(Settings.FILE_NAME)).contains(Settings.WINDOW_BOUNDS));
        assertTrue(Files.readString(dir.resolve(Settings.SESSION_FILE_NAME))
                .contains("\"" + Settings.WINDOW_BOUNDS + "\" : \"1,2,300,400\""));
        assertTrue(Settings.isSessionKey(Settings.DETAIL_DIVIDER));
        assertFalse(Settings.isSessionKey(Settings.UI_DENSITY));
    }

    @Test
    void roundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("cfg").resolve(Settings.FILE_NAME);
        Settings written = new Settings(file);
        written.downloadDir(dir.resolve("dl"));
        written.save();
        assertTrue(Files.isRegularFile(file));
        assertFalse(Files.list(file.getParent()).anyMatch(p -> p.toString().endsWith(".part")), "no temp file left");

        Settings read = new Settings(file);
        read.load();
        assertEquals(dir.resolve("dl").toAbsolutePath(), read.downloadDir());
    }

    @Test
    void rssIntervalIsClampedAndTheAutoDownloadSwitchIsOff(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertEquals(30, settings.rssRefreshMinutes(), "half an hour by default");
        assertFalse(settings.rssAutoDownload());
        settings.setRssRefreshMinutes(2);
        assertEquals(5, settings.rssRefreshMinutes(), "the floor is five minutes");
        settings.setRssRefreshMinutes(90);
        settings.setRssAutoDownload(true);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertEquals(90, read.rssRefreshMinutes());
        assertTrue(read.rssAutoDownload());
        read.set(Settings.RSS_REFRESH_MINUTES, "9999");
        assertEquals(30, read.rssRefreshMinutes(), "out of range falls back");
        assertTrue(com.torrenta.sync.SyncKeys.isSynced(Settings.RSS_REFRESH_MINUTES), "the interval travels");
    }

    @Test
    void incompleteFolderSuffixAndPreallocationRoundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertFalse(settings.incompleteEnabled(), "off by default");
        assertFalse(settings.partSuffix());
        assertFalse(settings.preallocate());
        assertEquals(
                settings.downloadDir().resolve("incomplete"),
                settings.incompleteDir(),
                "under the download folder until set");
        assertFalse(settings.plan(dir.resolve("dl")).viaIncomplete());
        assertEquals(com.torrenta.engine.AddRequest.Storage.DEFAULT, settings.storage(dir.resolve("dl")));

        settings.setIncompleteEnabled(true);
        settings.setIncompleteDir(dir.resolve("inc"));
        settings.setPartSuffix(true);
        settings.setPreallocate(true);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertTrue(read.incompleteEnabled());
        assertEquals(dir.resolve("inc").toAbsolutePath(), read.incompleteDir());
        assertTrue(read.partSuffix());
        assertTrue(read.preallocate());
        com.torrenta.engine.DownloadPlan plan = read.plan(dir.resolve("dl"));
        assertEquals(dir.resolve("inc").toAbsolutePath(), plan.start());
        assertEquals(dir.resolve("dl").toAbsolutePath(), plan.destination());
        assertEquals(
                new com.torrenta.engine.AddRequest.Storage(dir.resolve("inc").toAbsolutePath(), true, true),
                read.storage(dir.resolve("dl")));

        read.set(Settings.INCOMPLETE_DIR, "\u0000bad");
        assertEquals(read.downloadDir().resolve("incomplete"), read.incompleteDir(), "not a path: the default");
        read.reset(Settings.DOWNLOAD_KEYS);
        assertFalse(read.incompleteEnabled());
        assertEquals(Settings.defaultDownloadDir(), read.downloadDir());
    }

    @Test
    void keyBindingsRoundTripOneLinePerCommand(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertEquals(Map.of(), settings.keyBindings(), "unset: every command keeps its default");
        settings.replaceKeyBindings(Map.of("recheck", "Shortcut+Shift+K", "quit", Settings.UNBOUND, "blank", " "));
        settings.save();
        Settings read = new Settings(file);
        read.load();
        // Lines under the ids of before KBD-02 read under the new ones.
        assertEquals(Map.of("torrent.recheck", "Shortcut+Shift+K", "app.quit", "none"), read.keyBindings());
        assertEquals("Shortcut+Shift+K", read.get("keys.recheck", null));
        read.replaceKeyBindings(Map.of());
        assertEquals(Map.of(), read.keyBindings(), "a replace drops the lines it does not carry");
    }

    @Test
    void theFirstReleasesPaletteChoiceReadsAsThePalettesBinding(@TempDir Path dir) {
        Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
        settings.load();
        settings.set(Settings.UI_PALETTE_KEY, "shortcut-shift-p");
        assertEquals(Map.of("palette.show", "Shortcut+Shift+P"), settings.keyBindings());
        settings.set("keys.palette", "Alt+P");
        assertEquals(Map.of("palette.show", "Alt+P"), settings.keyBindings(), "the table's own line wins");
        settings.replaceKeyBindings(Map.of());
        assertNull(settings.get(Settings.UI_PALETTE_KEY, null), "the old choice goes with the first edit");
        settings.set(Settings.UI_PALETTE_KEY, "alt-x");
        assertEquals(Map.of(), settings.keyBindings(), "Alt+X was the default all along");
    }

    @Test
    void theInterfaceLanguageFollowsTheSystemUnlessChosen(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertEquals("system", settings.uiLanguage(), "unset: follow the operating system");
        settings.setUiLanguage("es");
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertEquals("es", read.uiLanguage());
        read.setUiLanguage("");
        assertEquals("system", read.uiLanguage(), "blank means automatic again");
    }

    @Test
    void toolbarShowsUnlessTurnedOff(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertTrue(settings.toolbar(), "shown by default");
        settings.setToolbar(false);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertFalse(read.toolbar());
    }

    @Test
    void theMenuBarIsInTheTitleBarUnlessTurnedOff(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertTrue(settings.extendedWindow(), "on by default (WIN-03): the menu bar in the title bar");
        settings.setExtendedWindow(false);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertFalse(read.extendedWindow(), "the fall-back to a decorated window is kept");
    }

    @Test
    void theTrayAndClosingToItAreOnByDefaultAndRoundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertTrue(settings.tray(), "on by default: where the desktop has a tray, the icon appears");
        assertTrue(settings.closeToTray(), "on by default: the torrents go on when the window closes");
        settings.setTray(false);
        settings.setCloseToTray(false);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertFalse(read.tray());
        assertFalse(read.closeToTray());
    }

    @Test
    void theHandlerAndTheBadgeAreOnByDefaultAndRoundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertTrue(settings.osHandler(), "on by default: a double-clicked .torrent opens here");
        assertTrue(settings.osBadge(), "on by default: the dock says what is downloading");
        settings.setOsHandler(false);
        settings.setOsBadge(false);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertFalse(read.osHandler());
        assertFalse(read.osBadge());
    }

    @Test
    void sidebarShowsUnlessTurnedOffAndItsFilterIsAStringTheUiParses(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertTrue(settings.sidebar(), "shown by default");
        for (String axis : Settings.SIDEBAR_AXES)
            assertEquals("", settings.sidebarChoice(axis), "nothing chosen is All to the UI");
        assertTrue(settings.sidebarCollapsed().isEmpty(), "every section open by default");
        settings.setSidebar(false);
        settings.setSidebarChoice("category", "category:Linux ISOs");
        settings.setSidebarChoice("status", " status:seeding ");
        settings.setSidebarCollapsed(List.of("tracker", "bogus", "tag"));
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertFalse(read.sidebar());
        assertEquals("category:Linux ISOs", read.sidebarChoice("category"));
        assertEquals("status:seeding", read.sidebarChoice("status"), "trimmed");
        assertEquals("", read.sidebarChoice("tag"));
        assertEquals(List.of("tag", "tracker"), List.copyOf(read.sidebarCollapsed()), "known axes, in their order");
        assertThrows(IllegalArgumentException.class, () -> read.sidebarChoice("colour"), "not an axis");
    }

    @Test
    void sidebarCollapsedDropsWhatIsNotASection(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        writeOld(file, "ui.sidebar.collapsed=Status, nonsense,,TAG\n");
        Settings settings = new Settings(file);
        settings.load();
        assertEquals(List.of("status", "tag"), List.copyOf(settings.sidebarCollapsed()));
    }

    @Test
    void themeIsAStringTheUiInterprets(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertEquals("", settings.theme(), "unset: the UI picks its default");
        settings.setTheme("nord-light");
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertEquals("nord-light", read.theme());
        writeOld(file, Settings.THEME + "=  cupertino-dark \n");
        read.load();
        assertEquals("cupertino-dark", read.theme(), "trimmed");
    }

    @Test
    void booleansAreLenientAndResettable(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Files.writeString(
                legacy(file),
                Settings.UPDATE_CHECK + "=False\n" + Settings.ADD_START_PAUSED + "=yes\n" + Settings.ADD_SEQUENTIAL
                        + "=\n");
        Settings settings = new Settings(file);
        settings.load();
        assertFalse(settings.updateCheck(), "any spelling of false is false");
        assertTrue(settings.addStartPaused(), "anything else is true");
        assertFalse(settings.addSequential(), "blank is the default");
        settings.reset(Settings.UPDATE_CHECK);
        assertTrue(settings.updateCheck(), "reset means the default again");
    }

    @Test
    void connectionSettingsAreClamped(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Files.writeString(
                legacy(file),
                String.join(
                        "\n",
                        Settings.CONN_PORT + "=80", // below 1024: default
                        Settings.CONN_MAX_CONNECTIONS + "=abc", // unreadable: default
                        Settings.CONN_UPLOAD_SLOTS + "=50",
                        Settings.PROXY_TYPE + "=socks5", // case does not matter
                        Settings.PROXY_PORT + "=70000", // above 65535: default
                        Settings.CONN_INTERFACE + "=  tun0 ",
                        ""));
        Settings settings = new Settings(file);
        settings.load();
        var e = settings.engineSettings();
        assertEquals(6881, e.listenPort());
        assertEquals(500, e.maxConnections());
        assertEquals(50, e.uploadSlots());
        assertEquals(com.torrenta.engine.EngineSettings.ProxyType.SOCKS5, e.proxy());
        assertEquals(1080, e.proxyPort());
        assertEquals("tun0", e.listenInterface());
        assertTrue(e.upnp(), "untouched keys are the defaults");
        assertTrue(e.protocol().dht(), "protocol defaults too");
        assertEquals(
                com.torrenta.engine.EngineSettings.Protocol.Encryption.PREFER,
                e.protocol().encryption());
    }

    @Test
    void protocolSettingsAreRead(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Files.writeString(
                legacy(file),
                String.join(
                        "\n",
                        Settings.PROTO_DHT + "=false",
                        Settings.PROTO_ENCRYPTION + "=require",
                        Settings.PROTO_DEFAULT_TRACKERS
                                + "=  udp://a.example.org:1/announce   udp://b.example.org:2/announce udp://a.example.org:1/announce ",
                        ""));
        Settings settings = new Settings(file);
        settings.load();
        var p = settings.engineSettings().protocol();
        assertFalse(p.dht());
        assertTrue(p.pex(), "untouched: default");
        assertEquals(com.torrenta.engine.EngineSettings.Protocol.Encryption.REQUIRE, p.encryption());
        assertEquals(
                List.of("udp://a.example.org:1/announce", "udp://b.example.org:2/announce"),
                p.defaultTrackers(),
                "split, trimmed, deduplicated");
    }

    @Test
    void speedSettingsAreRead(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Files.writeString(
                legacy(file),
                String.join(
                        "\n",
                        Settings.SPEED_DOWNLOAD + "=2048",
                        Settings.SPEED_SCHEDULE_FROM + "=23:15",
                        Settings.SPEED_SCHEDULE_TO + "=25:00", // unreadable: default
                        Settings.SPEED_SCHEDULE_DAYS + "=mon, TUESDAY ,nonsense,sat",
                        ""));
        Settings settings = new Settings(file);
        settings.load();
        var sp = settings.engineSettings().speed();
        assertEquals(2048, sp.download());
        assertEquals(0, sp.upload());
        assertEquals(23 * 60 + 15, sp.scheduleFrom());
        assertEquals(8 * 60, sp.scheduleTo());
        assertEquals(
                java.util.EnumSet.of(
                        java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.TUESDAY, java.time.DayOfWeek.SATURDAY),
                sp.scheduleDays());
        assertEquals(
                "Mon,Tue,Sat".toUpperCase().replace("MON", "MON"),
                Settings.formatDays(sp.scheduleDays()).toUpperCase());
        assertEquals("07:05", Settings.formatMinutes(7 * 60 + 5));
        assertTrue(Settings.parseMinutes("24:00").isEmpty());
    }

    @Test
    void queueAndShareSettingsAreReadAndClamped(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Files.writeString(
                legacy(file),
                String.join(
                        "\n",
                        Settings.QUEUE_ACTIVE_DOWNLOADS + "=0",
                        Settings.QUEUE_ACTIVE_SEEDS + "=-3", // outside the range: default
                        Settings.QUEUE_ACTIVE_CHECKING + "=0", // 1 at least: default
                        Settings.QUEUE_IGNORE_SLOW + "=false",
                        Settings.SHARE_RATIO + "=1.5",
                        Settings.SHARE_SEED_MINUTES + "=90",
                        Settings.SHARE_ACTION + "=remove",
                        ""));
        Settings settings = new Settings(file);
        settings.load();
        var q = settings.engineSettings().queue();
        assertEquals(0, q.activeDownloads(), "0 is no limit");
        assertEquals(5, q.activeSeeds());
        assertEquals(15, q.activeLimit());
        assertEquals(4, q.activeChecking(), "0 is not 'no limit' here: the default, 4");
        assertFalse(q.ignoreSlowTorrents());
        assertEquals(
                new com.torrenta.engine.ShareLimit(1.5, 90, com.torrenta.engine.ShareLimit.Action.REMOVE), q.share());

        writeOld(file, Settings.SHARE_RATIO + "=lots\n" + Settings.SHARE_ACTION + "=explode\n");
        settings.load();
        assertEquals(com.torrenta.engine.ShareLimit.NONE, settings.shareLimit(), "unreadable: none, pause");
    }

    @Test
    void aTorrentsOwnShareLimitRoundTrips(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertTrue(settings.shareOverride("abc").isEmpty());
        var own = new com.torrenta.engine.ShareLimit(3, 0, com.torrenta.engine.ShareLimit.Action.PAUSE);
        settings.setShareOverride("abc", own);
        settings.setShareOverride("def", com.torrenta.engine.ShareLimit.NONE);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertEquals(java.util.Optional.of(own), read.shareOverride("abc"));
        assertEquals(java.util.Map.of("abc", own, "def", com.torrenta.engine.ShareLimit.NONE), read.shareOverrides());
        assertTrue(read.syncedEntries().keySet().stream().noneMatch(k -> k.startsWith("torrent.")), "never synced");
        read.setShareOverride("abc", null);
        assertTrue(read.shareOverride("abc").isEmpty(), "forgotten");
        assertEquals(1, read.shareOverrides().size());
    }

    @Test
    void theShareOverridesFollowEveryWayAShareKeyChanges(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        var own = new com.torrenta.engine.ShareLimit(3, 0, com.torrenta.engine.ShareLimit.Action.PAUSE);
        writeOld(file, "torrent.abc.share=" + own.format() + "\ntorrent.abc.pickFiles=true\n");
        Settings settings = new Settings(file);
        assertTrue(settings.shareOverrides().isEmpty(), "nothing before a load");
        settings.load();
        assertEquals(java.util.Map.of("abc", own), settings.shareOverrides(), "load");
        var cached = settings.shareOverrides();
        settings.set("ui.theme", "dark");
        settings.setFilesToPick("abc", false);
        assertSame(cached, settings.shareOverrides(), "other keys leave the map as it was");
        settings.set("torrent.def.share", com.torrenta.engine.ShareLimit.NONE.format());
        assertEquals(
                java.util.Map.of("abc", own, "def", com.torrenta.engine.ShareLimit.NONE), settings.shareOverrides());
        settings.reset("torrent.def.share");
        assertEquals(java.util.Map.of("abc", own), settings.shareOverrides(), "reset");
        settings.setShareOverride("abc", null);
        assertTrue(settings.shareOverrides().isEmpty(), "forgotten");
        assertThrows(
                UnsupportedOperationException.class,
                () -> settings.shareOverrides().put("x", own));
        settings.load();
        assertEquals(java.util.Map.of("abc", own), settings.shareOverrides(), "a reload reads the file again");
    }

    @Test
    void addWithoutAskingIsOptInAndFilesToPickAreMachineLocal(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        assertFalse(settings.addWithoutAsking(), "the dialog opens unless asked not to");
        assertFalse(settings.filesToPick("abc"));
        settings.setAddWithoutAsking(true);
        settings.setFilesToPick("abc", true);
        settings.save();
        Settings read = new Settings(file);
        read.load();
        assertTrue(read.addWithoutAsking());
        assertTrue(read.filesToPick("abc"));
        assertTrue(read.syncedEntries().containsKey(Settings.ADD_WITHOUT_ASKING), "a preference, so it syncs");
        assertTrue(read.syncedEntries().keySet().stream().noneMatch(k -> k.startsWith("torrent.")), "never synced");
        read.setFilesToPick("abc", false);
        assertFalse(read.filesToPick("abc"), "forgotten once chosen");
    }

    @Test
    void aBlankValueFallsBackToTheDefault(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        writeOld(file, Settings.DOWNLOAD_DIR + "=\n");
        Settings settings = new Settings(file);
        settings.load();
        assertEquals(Settings.defaultDownloadDir(), settings.downloadDir());
    }

    @Test
    void automationCommandsAndNotificationsRoundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        Settings settings = new Settings(file);
        settings.load();
        com.torrenta.automation.AutomationSettings d = settings.automation();
        assertEquals("", d.onAdded());
        assertEquals("", d.onFinished());
        assertEquals("", d.onSeedingDone());
        assertFalse(d.notifyAdded());
        assertTrue(d.notifyFinished(), "only finished notifies by default");
        assertFalse(d.notifySeedingDone());
        assertFalse(d.notifyError());

        settings.setEventCommand(com.torrenta.engine.EngineEvent.Kind.FINISHED, "  notify-send \"%N done\"  ");
        settings.setEventCommand(com.torrenta.engine.EngineEvent.Kind.ADDED, "echo %K");
        settings.setNotifies(com.torrenta.engine.EngineEvent.Kind.FINISHED, false);
        settings.setNotifies(com.torrenta.engine.EngineEvent.Kind.ERROR, true);
        settings.save();

        Settings read = new Settings(file);
        read.load();
        com.torrenta.automation.AutomationSettings a = read.automation();
        assertEquals("notify-send \"%N done\"", a.onFinished(), "stripped");
        assertEquals("echo %K", a.onAdded());
        assertEquals("", a.onSeedingDone());
        assertFalse(a.notifyFinished());
        assertTrue(a.notifyError());
        assertTrue(a.active());
        assertEquals("echo %K", read.eventCommand(com.torrenta.engine.EngineEvent.Kind.ADDED));
        assertTrue(read.notifies(com.torrenta.engine.EngineEvent.Kind.ERROR));

        read.setEventCommand(com.torrenta.engine.EngineEvent.Kind.ADDED, "   ");
        assertEquals(
                "", read.eventCommand(com.torrenta.engine.EngineEvent.Kind.ADDED), "a blank line forgets the command");
        assertEquals("", read.get(Settings.AUTOMATION_ON_ADDED, ""), "and the key with it");
        read.reset(Settings.AUTOMATION_KEYS);
        assertTrue(read.notifies(com.torrenta.engine.EngineEvent.Kind.FINISHED), "reset means the defaults again");
        assertThrows(
                IllegalArgumentException.class,
                () -> read.setEventCommand(com.torrenta.engine.EngineEvent.Kind.ERROR, "x"),
                "nothing runs on an error");
    }

    @Test
    void disabledSearchDefinitionsAreASortedSpaceSeparatedList(@TempDir Path dir) throws IOException {
        Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
        assertTrue(settings.disabledSearchDefinitions().isEmpty());
        settings.setDisabledSearchDefinitions(java.util.List.of("linuxtracker", "archive-org", "linuxtracker"));
        assertEquals("archive-org linuxtracker", settings.get(Settings.SEARCH_DISABLED, ""));
        assertEquals(java.util.Set.of("archive-org", "linuxtracker"), settings.disabledSearchDefinitions());
        settings.save();
        Settings read = new Settings(dir.resolve(Settings.FILE_NAME));
        read.load();
        assertEquals(java.util.Set.of("archive-org", "linuxtracker"), read.disabledSearchDefinitions());
        read.setDisabledSearchDefinitions(java.util.List.of());
        assertEquals("", read.get(Settings.SEARCH_DISABLED, ""), "none is no key");
        assertTrue(
                com.torrenta.sync.SyncKeys.isSynced(Settings.SEARCH_DISABLED),
                "which files are off travels; the files do not");
    }

    /** SET-13 (Pauta 6.2.0): the proxy password is the keychain's, never a line of the file. */
    @Test
    void theProxyPasswordNeverReachesTheFile(@TempDir Path dir) throws IOException {
        Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
        settings.load();
        settings.set(Settings.PROXY_PASSWORD, "s3cret");
        settings.set(Settings.PROXY_USERNAME, "alice");
        settings.save();
        assertEquals("s3cret", settings.engineSettings().proxyPassword());
        assertEquals("s3cret", settings.get(Settings.PROXY_PASSWORD, ""));
        assertEquals("s3cret", settings.raw(Settings.PROXY_PASSWORD));
        String file = Files.readString(dir.resolve(Settings.FILE_NAME));
        assertFalse(file.contains("s3cret"), file);
        assertFalse(file.contains(Settings.PROXY_PASSWORD), file);
        assertEquals("s3cret", com.torrenta.secrets.Secrets.of(dir).get(com.torrenta.secrets.Secrets.PROXY));

        settings.reset(Settings.PROXY_PASSWORD);
        assertEquals("", settings.engineSettings().proxyPassword(), "Reset forgets it");
        assertNull(settings.raw(Settings.PROXY_PASSWORD));
        com.torrenta.secrets.Secrets.forget(dir);
    }

    @Test
    void aProxyPasswordAnOlderBuildWroteIsTakenOutOfTheFile(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(Settings.LEGACY_FILE_NAME), "proxy.password=s3cret\nproxy.username=alice\n");
        Settings settings = new Settings(dir.resolve(Settings.FILE_NAME));
        settings.load();
        assertTrue(settings.adoptedSecret());
        assertEquals("s3cret", settings.engineSettings().proxyPassword());
        settings.save();
        String file = Files.readString(dir.resolve(Settings.FILE_NAME));
        assertFalse(file.contains("s3cret"), file);
        assertTrue(file.contains("\"proxy.username\" : \"alice\""), file);
        assertFalse(Files.exists(dir.resolve(Settings.LEGACY_FILE_NAME)), "the old file held it: deleted");
        assertFalse(
                Files.exists(dir.resolve(Settings.LEGACY_FILE_NAME + Settings.LEGACY_SUFFIX)),
                "and not kept as a backup, which would keep the password");
        Settings again = new Settings(dir.resolve(Settings.FILE_NAME));
        again.load();
        assertFalse(again.adoptedSecret());
        com.torrenta.secrets.Secrets.forget(dir);
    }

    /** PLAT-14: an older build's two .properties files are read once, written as JSON, set aside. */
    @Test
    void anOlderBuildsFilesMoveToJsonAndAreKeptForADowngrade(@TempDir Path dir) throws IOException {
        Files.writeString(
                dir.resolve(Settings.LEGACY_FILE_NAME), "schema=1\nui.theme=nord-dark\nconnection.port=6990\n");
        Files.writeString(dir.resolve(Settings.LEGACY_SESSION_FILE_NAME), Settings.WINDOW_BOUNDS + "=1,2,3,4\n");
        Settings s = new Settings(dir.resolve(Settings.FILE_NAME));
        s.load();
        assertEquals("nord-dark", s.theme());
        assertEquals("1,2,3,4", s.windowBounds());

        String json = Files.readString(dir.resolve(Settings.FILE_NAME));
        assertTrue(json.contains("\"schema\" : 2"), json);
        assertTrue(json.contains("\"connection.port\" : 6990"), "a number as a number: " + json);
        assertTrue(Files.readString(dir.resolve(Settings.SESSION_FILE_NAME)).contains("1,2,3,4"));
        for (String old : new String[] {Settings.LEGACY_FILE_NAME, Settings.LEGACY_SESSION_FILE_NAME}) {
            assertFalse(Files.exists(dir.resolve(old)), old);
            assertTrue(Files.isRegularFile(dir.resolve(old + Settings.LEGACY_SUFFIX)), old + " kept");
        }

        Settings again = new Settings(dir.resolve(Settings.FILE_NAME));
        again.load();
        assertEquals("nord-dark", again.theme(), "from the JSON now");
        assertEquals("6990", again.get(Settings.CONN_PORT, ""));
    }

    /** A hand edit that breaks the JSON costs that start its settings, never the start; the file is kept. */
    @Test
    void aBrokenJsonFileIsKeptAndTheDefaultsLoad(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(Settings.FILE_NAME);
        String broken = "{\"schema\": 2, \"settings\": {\"ui.theme\": \"nord-dark\",}\n";
        Files.writeString(file, broken);
        Settings s = new Settings(file);
        s.load();
        assertEquals(Settings.defaultDownloadDir(), s.downloadDir());
        assertEquals(broken, Files.readString(ConfigBackup.backupOf(file)));
    }

    /** A migration that cannot write leaves the old files, to be read again at the next start. */
    @Test
    void aMigrationThatCannotWriteLeavesTheOldFiles(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(Settings.LEGACY_FILE_NAME), "ui.theme=nord-dark\n");
        // A folder where the JSON goes: the write's move cannot replace it.
        Files.createDirectories(dir.resolve(Settings.FILE_NAME).resolve("x"));
        Settings s = new Settings(dir.resolve(Settings.FILE_NAME));
        s.load();
        assertTrue(Files.isRegularFile(dir.resolve(Settings.LEGACY_FILE_NAME)), "still there");
    }
}
