package com.torrenta.store;

import java.util.Map;

/**
 * The command ids of the releases before the ids were dotted and grouped by area (KBD-02, Pauta
 * 6.2.0), each with the id it became. A {@code keys.<id>} line written by an older build is read
 * under its new id ({@link Settings#keyBindings()}), and the capture hook still takes the old names.
 */
public final class CommandRenames {

    /** Old id → new id. */
    public static final Map<String, String> OLD_TO_NEW = Map.ofEntries(
            Map.entry("create", "file.create"),
            Map.entry("add-file", "file.open"),
            Map.entry("add-magnet", "file.addMagnet"),
            Map.entry("add-clipboard", "file.addFromClipboard"),
            Map.entry("import-from-client", "file.importFromClient"),
            Map.entry("settings", "app.settings"),
            Map.entry("quit", "app.quit"),
            Map.entry("new-version", "torrent.newVersion"),
            Map.entry("copy-updatable-link", "torrent.copyUpdatableLink"),
            Map.entry("pause-resume", "torrent.pauseResume"),
            Map.entry("force-resume", "torrent.forceResume"),
            Map.entry("recheck", "torrent.recheck"),
            Map.entry("reannounce", "torrent.reannounce"),
            Map.entry("sequential", "torrent.sequential"),
            Map.entry("super-seed", "torrent.superSeed"),
            Map.entry("limits", "torrent.limits"),
            Map.entry("queue-top", "torrent.queue.top"),
            Map.entry("queue-up", "torrent.queue.up"),
            Map.entry("queue-down", "torrent.queue.down"),
            Map.entry("queue-bottom", "torrent.queue.bottom"),
            Map.entry("set-location", "torrent.setLocation"),
            Map.entry("choose-files", "torrent.chooseFiles"),
            Map.entry("set-category", "torrent.setCategory"),
            Map.entry("edit-tags", "torrent.editTags"),
            Map.entry("manage-categories", "torrent.manageCategories"),
            Map.entry("copy-name", "torrent.copyName"),
            Map.entry("copy-hash", "torrent.copyHash"),
            Map.entry("copy-magnet", "torrent.copyMagnet"),
            Map.entry("rename", "torrent.rename"),
            Map.entry("export-torrent", "torrent.export"),
            Map.entry("open-folder", "torrent.openFolder"),
            Map.entry("remove", "torrent.remove"),
            Map.entry("remove-data", "torrent.removeWithData"),
            Map.entry("undo", "edit.undo"),
            Map.entry("select-all", "edit.selectAll"),
            Map.entry("alt-speed", "speed.toggleAlternative"),
            Map.entry("switch-profile", "engine.switchProfile"),
            Map.entry("retry-engine", "engine.retry"),
            Map.entry("check-updates", "help.checkForUpdates"),
            Map.entry("about", "help.about"),
            Map.entry("report-problem", "help.reportProblem"),
            Map.entry("palette", "palette.show"),
            Map.entry("transfers", "view.transfers"),
            Map.entry("search", "view.search"),
            Map.entry("rss", "view.rss"),
            Map.entry("view-next", "view.next"),
            Map.entry("view-previous", "view.previous"),
            Map.entry("toggle-density", "view.toggleDensity"),
            Map.entry("event-log", "view.eventLog"),
            Map.entry("statistics", "view.statistics"),
            Map.entry("message-log", "view.messageLog"),
            Map.entry("debug-log", "view.debugLog"),
            Map.entry("toggle-toolbar", "view.toggleToolbar"),
            Map.entry("toggle-sidebar", "tool.sidebar"),
            Map.entry("focus-sidebar", "view.focusSidebar"),
            Map.entry("sidebar-side", "view.sidebarSide"),
            Map.entry("toggle-detail", "tool.detail"),
            Map.entry("detail-side", "view.detailSide"),
            Map.entry("toggle-simple", "view.toggleSimple"),
            Map.entry("search-clear", "search.clear"),
            Map.entry("rss-run-rules", "rss.runRules"),
            Map.entry("filter", "filter.focus"),
            Map.entry("filter-find", "filter.find"),
            Map.entry("save-view", "filter.saveView"),
            Map.entry("show-all", "filter.show.all"));

    private CommandRenames() {}

    /**
     * The id as it is now: a renamed one's new id, {@code show-<status>} as {@code
     * filter.show.<status>}, {@code saved-view-<n>} as {@code filter.savedView.<n>}, {@code view-<n>} as
     * {@code view.number.<n>}, anything else
     * as it is.
     */
    public static String current(String id) {
        String renamed = OLD_TO_NEW.get(id);
        if (renamed != null) return renamed;
        if (id.startsWith("show-")) return "filter.show." + id.substring("show-".length());
        if (id.startsWith("saved-view-")) return "filter.savedView." + id.substring("saved-view-".length());
        if (id.matches("view-[0-9]")) return "view.number." + id.substring("view-".length());
        return id;
    }
}
