package com.torrenta.ui;

import java.nio.file.Path;
import java.util.List;

import javafx.scene.control.ContextMenu;
import javafx.scene.input.Clipboard;
import javafx.stage.Window;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.TorrentDetail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the right-click menus, the log windows' buttons and the update rows do is a command of its own,
 * which the palette and a key reach too (KBD-01, MENU-05, Pauta 6.2.0).
 */
@FxTest
class MenuCommandsTest {

    private static final List<String> IDS = List.of(
            "files.open",
            "files.openFolder",
            "files.rename",
            "files.stream",
            "files.copyStreamUrl",
            "peers.ban",
            "peers.copyAddress",
            "search.addResult",
            "search.copyLink",
            "search.openDetail",
            "search.onlyProvider",
            "search.hideProvider",
            "search.onlyCategory",
            "rss.addArticle",
            "rss.downloadArticle",
            "rss.openLink",
            "rss.copyLink",
            "rss.createRule",
            "rss.toggleRead",
            "rss.markFeedRead",
            "rss.refreshFeed",
            "rss.editFeed",
            "rss.removeFeed",
            "rss.addFeed",
            "filter.renameView",
            "filter.requeryView",
            "filter.deleteView",
            "debugLog.find",
            "debugLog.copy",
            "debugLog.copySelection",
            "debugLog.export",
            "debugLog.clear",
            "messageLog.copy",
            "messageLog.clear",
            "eventLog.copy",
            "eventLog.clear",
            "help.downloadUpdate",
            "help.skipUpdate",
            "trackers.add",
            "trackers.remove",
            "trackers.copyUrl",
            "webSeeds.add",
            "webSeeds.remove",
            "webSeeds.copyUrl",
            "detailLog.copy",
            "addDialog.priority.high",
            "addDialog.priority.skip",
            "tags.onAll",
            "tags.offAll",
            "import.tick",
            "import.untick",
            "rule.copyMatch",
            "rule.allFeeds",
            "rule.noFeeds",
            "settings.watch.add",
            "settings.profiles.switchNow");

    @Test
    void everyMenuRowsActionIsARegisteredCommand(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            List<String> ids = Fx.call(f.window::commandIds);
            for (String id : IDS) assertTrue(ids.contains(id), id);
        }
    }

    @Test
    void thePeerCommandBansTheSelectedPeerAsTheMenuDoes(@TempDir Path dir) {
        FakeEngine engine = new FakeEngine()
                .put(FakeEngine.torrent("aaaa", "Film"))
                .withPeers(
                        "aaaa",
                        List.of(new TorrentDetail.Peer("203.0.113.7:6881", "qBittorrent", "D", 0.5, 1000, 0, 5000, 0)));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            f.action("select-first");
            f.action("detail:peers");
            f.action("peer-menu"); // selects the first peer as a right-click does
            Fx.waitUntil("the peer menu", () -> !f.window.menuLines().isEmpty());
            Fx.run(() -> {
                for (Window w : List.copyOf(Window.getWindows())) if (w instanceof ContextMenu) w.hide();
            });
            f.action("peers.ban");
            Fx.waitUntil("the peer banned", () -> f.settings.ipFilterBans().contains("203.0.113.7"));
        }
    }

    @Test
    void theDebugLogsCommandsCopyAndClearWithoutItsWindowOpen(@TempDir Path dir) {
        DebugLog.note("a line the command copies");
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            f.action("debugLog.copy");
            assertEquals(
                    DebugLog.text(),
                    Fx.call(() -> Clipboard.getSystemClipboard().getString()));
            f.action("debugLog.clear");
            assertTrue(DebugLog.text().isEmpty() || !DebugLog.text().contains("a line the command copies"));
        }
    }

    /**
     * MENU-01: every row of the menu bar is a command's, with the command's title; the one exception is
     * the Set Category submenu, whose rows are the categories there are, a choice the command makes.
     */
    @Test
    void everyMenuBarRowIsACommandsRowWithItsTitle(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            String categories = com.torrenta.i18n.Messages.tr("menu.torrent.setCategory");
            List<String> rows = Fx.call(f.window::menuBarRowsNotCommands).stream()
                    .filter(path -> !path.contains("> " + categories + " >"))
                    .toList();
            assertEquals(List.of(), rows);
        }
    }

    /**
     * Every menu command that opens no dialog runs with nothing selected and does nothing harmful: the
     * guard each one has for an empty selection or a closed dialog.
     */
    @Test
    void theMenuCommandsDoNothingWithNothingToActOn(@TempDir Path dir) {
        try (WindowFixture f = WindowFixture.open(dir, new FakeEngine())) {
            for (String id : List.of(
                    "files.open",
                    "files.openFolder",
                    "files.rename",
                    "files.stream",
                    "files.copyStreamUrl",
                    "peers.ban",
                    "peers.copyAddress",
                    "search.addResult",
                    "search.copyLink",
                    "search.openDetail",
                    "search.onlyProvider",
                    "search.hideProvider",
                    "search.onlyCategory",
                    "rss.addArticle",
                    "rss.downloadArticle",
                    "rss.openLink",
                    "rss.copyLink",
                    "rss.createRule",
                    "rss.toggleRead",
                    "rss.markFeedRead",
                    "filter.renameView",
                    "filter.requeryView",
                    "filter.deleteView",
                    "debugLog.copySelection",
                    "messageLog.copy",
                    "messageLog.clear",
                    "eventLog.copy",
                    "eventLog.clear",
                    "trackers.remove",
                    "trackers.copyUrl",
                    "webSeeds.remove",
                    "webSeeds.copyUrl",
                    "detailLog.copy",
                    "addDialog.priority.high",
                    "addDialog.priority.normal",
                    "addDialog.priority.low",
                    "addDialog.priority.skip",
                    "tags.onAll",
                    "tags.offAll",
                    "import.tick",
                    "import.untick",
                    "rule.copyMatch",
                    "rule.allFeeds",
                    "rule.noFeeds",
                    "settings.categories.remove",
                    "settings.tags.remove",
                    "settings.watch.edit",
                    "settings.watch.remove",
                    "settings.feeds.edit",
                    "settings.feeds.remove",
                    "settings.feeds.refresh",
                    "settings.rules.edit",
                    "settings.rules.duplicate",
                    "settings.rules.remove",
                    "settings.providers.edit",
                    "settings.providers.remove",
                    "settings.providers.test",
                    "settings.definitions.toggle",
                    "settings.definitions.reload",
                    "settings.definitions.openFolder",
                    "settings.profiles.edit",
                    "settings.profiles.remove",
                    "settings.profiles.test",
                    "settings.profiles.useNext")) {
                f.action(id);
                Fx.pulse();
            }
            f.action("rule.noFeeds"); // with Settings built now, through its open-rule-dialog check
            assertTrue(Fx.call(f.window::commandIds).contains("settings.profiles.useNext"));
            f.action("settings-close");
        }
    }
}
