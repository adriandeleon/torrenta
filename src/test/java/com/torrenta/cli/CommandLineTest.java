package com.torrenta.cli;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The command line. */
class CommandLineTest {

    @Test
    void noArgumentsJustStarts() {
        CommandLine cli = CommandLine.parse();
        assertTrue(cli.shouldRun());
        assertTrue(cli.inputs().isEmpty());
        assertNull(cli.error());
    }

    @Test
    void helpAndVersionStopBeforeStarting() {
        for (String arg : new String[] {"-h", "--help"}) {
            assertTrue(CommandLine.parse(arg).help(), arg);
            assertFalse(CommandLine.parse(arg).shouldRun(), arg);
        }
        for (String arg : new String[] {"-v", "-V", "--version"}) {
            assertTrue(CommandLine.parse(arg).version(), arg);
            assertFalse(CommandLine.parse(arg).shouldRun(), arg);
        }
    }

    @Test
    void torrentFilesAndMagnetsAreInputsInOrder() {
        CommandLine cli = CommandLine.parse("a.torrent", "magnet:?xt=urn:btih:abc", "b.torrent");
        assertEquals(List.of("a.torrent", "magnet:?xt=urn:btih:abc", "b.torrent"), cli.inputs());
        assertTrue(cli.shouldRun());
    }

    @Test
    void magnetDetectionIgnoresCase() {
        assertTrue(CommandLine.isMagnet("MAGNET:?xt=urn:btih:abc"));
        assertFalse(CommandLine.isMagnet("file.torrent"));
    }

    @Test
    void anUnknownOptionIsAnError() {
        CommandLine cli = CommandLine.parse("--bogus");
        assertNotNull(cli.error());
        assertTrue(cli.error().contains("--bogus"));
        assertFalse(cli.shouldRun());
    }

    @Test
    void configDirInBothSpellings() {
        assertEquals("/tmp/c", CommandLine.parse("--config-dir", "/tmp/c").configDir());
        assertEquals(
                "/tmp/c", CommandLine.parse("--config-dir=/tmp/c", "a.torrent").configDir());
        assertNull(CommandLine.parse("a.torrent").configDir());
        assertNotNull(CommandLine.parse("--config-dir").error(), "a value is required");
        assertNotNull(CommandLine.parse("--config-dir=").error(), "a value is required");
    }

    @Test
    void usageNamesTheLauncher() {
        String usage = CommandLine.usage("torrenta");
        assertTrue(usage.startsWith("Usage: torrenta"));
        assertTrue(usage.contains("--version"));
        assertTrue(usage.contains("--config-dir"));
        assertTrue(usage.contains("--headless"));
        assertTrue(usage.contains("--set-remote-password"));
        assertTrue(usage.contains("--simple"));
    }

    @Test
    void simpleIsAFlagBesideTheInputs() {
        CommandLine cli = CommandLine.parse("--simple", "a.torrent");
        assertTrue(cli.simple());
        assertTrue(cli.shouldRun());
        assertEquals(java.util.List.of("a.torrent"), cli.inputs());
        assertFalse(CommandLine.parse("a.torrent").simple());
    }

    /** CLI-03: --new-instance is a second process, not the hand-off; inputs still ride along. */
    @Test
    void newInstanceIsAskedForAndNamedInTheHelp() {
        CommandLine cli = CommandLine.parse("--new-instance", "--config-dir", "/tmp/other", "a.torrent");
        assertTrue(cli.newInstance());
        assertEquals("/tmp/other", cli.configDir());
        assertEquals(java.util.List.of("a.torrent"), cli.inputs());
        assertFalse(CommandLine.parse("a.torrent").newInstance());
        assertTrue(CommandLine.usage("torrenta").contains("--new-instance"));
    }

    @Test
    void minimizedIsWhatAStartAtLoginPasses() {
        CommandLine cli = CommandLine.parse("--minimized", "a.torrent");
        assertTrue(cli.minimized());
        assertTrue(cli.shouldRun());
        assertEquals(java.util.List.of("a.torrent"), cli.inputs());
        assertFalse(CommandLine.parse("a.torrent").minimized());
        assertTrue(CommandLine.usage("torrenta").contains("--minimized"));
    }

    @Test
    void theRemotePasswordIsAFlagOfItsOwn() {
        CommandLine cli = CommandLine.parse("--set-remote-password", "--config-dir", "/srv/torrenta");
        assertTrue(cli.setRemotePassword());
        assertEquals("/srv/torrenta", cli.configDir());
        assertTrue(cli.inputs().isEmpty(), "the password is never an argument, where ps would show it");
        assertFalse(CommandLine.parse("a.torrent").setRemotePassword());
    }

    @Test
    void headlessIsAFlagBesideTheInputs() {
        CommandLine cli = CommandLine.parse("--headless", "--config-dir", "/srv/torrenta", "magnet:?xt=urn:btih:a");
        assertTrue(cli.headless());
        assertTrue(cli.shouldRun(), "headless runs; it is not an answer that stops");
        assertEquals("/srv/torrenta", cli.configDir());
        assertEquals(java.util.List.of("magnet:?xt=urn:btih:a"), cli.inputs());
        assertFalse(CommandLine.parse("a.torrent").headless());
    }

    /**
     * jpackage passes a launcher's own arguments only when none are given, so the headless
     * launcher is known by its path, with arguments or without.
     */
    @Test
    void theHeadlessLauncherIsHeadlessWhateverItIsGiven() {
        CommandLine given = CommandLine.parse("--config-dir", "/srv/torrenta");
        assertTrue(given.headless("/opt/torrenta/bin/torrenta-nox"));
        assertTrue(given.headless("C:\\Program Files\\Torrenta\\torrenta-nox.exe"));
        assertFalse(given.headless("/opt/torrenta/bin/Torrenta"), "the window's launcher");
        assertFalse(given.headless(null), "not packaged: dev-run, the tests");
        assertTrue(CommandLine.parse("--headless").headless(null));
    }

    @Test
    void reportStopsBeforeStartingAndKeepsTheConfigFolder() {
        CommandLine cli = CommandLine.parse("--report", "--config-dir", "/tmp/c");
        assertTrue(cli.report());
        assertFalse(cli.shouldRun());
        assertEquals("/tmp/c", cli.configDir());
        assertFalse(CommandLine.parse().report());
        assertTrue(CommandLine.usage("torrenta").contains("--report"));
    }

    @Test
    void devIsAFlagAndEitherOrderOfTheTwoFlagsKeepsBoth() {
        CommandLine cli = CommandLine.parse("--dev");
        assertTrue(cli.dev());
        assertNull(cli.configDir());
        CommandLine both = CommandLine.parse("--dev", "--config-dir", "/tmp/c");
        assertTrue(both.dev());
        assertEquals("/tmp/c", both.configDir());
        CommandLine other = CommandLine.parse("--config-dir=/tmp/c", "--dev");
        assertTrue(other.dev());
        assertEquals("/tmp/c", other.configDir());
    }

    @Test
    void unknownOptionsWithOneDashOrTwoAreRefused() {
        for (String arg : new String[] {"-x", "--confg-dir", "--nope=1", "-dev"}) {
            CommandLine cli = CommandLine.parse(arg, "a.torrent");
            assertNotNull(cli.error(), arg);
            assertTrue(cli.error().contains(arg), arg);
            assertFalse(cli.shouldRun(), arg);
        }
    }

    @Test
    void aLoneDashAndEverythingAfterTheDoubleDashAreInputs() {
        CommandLine cli = CommandLine.parse("-", "--", "--help", "-x.torrent", "--");
        assertNull(cli.error());
        assertFalse(cli.help());
        assertEquals(List.of("-", "--help", "-x.torrent", "--"), cli.inputs());
    }

    @Test
    void theLaunchersJvmOptionsAreSkippedWithTheirValuesInBothForms() {
        CommandLine cli = CommandLine.parse(
                "--add-exports",
                "javafx.graphics/com.sun.glass.ui=com.torrenta",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "-p",
                "/opt/torrenta/mods",
                "-p=/x",
                "a.torrent");
        assertNull(cli.error());
        assertEquals(List.of("a.torrent"), cli.inputs());
    }
}
