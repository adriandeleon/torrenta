package com.torrenta.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.torrenta.rss.RssStore;
import com.torrenta.store.DefinitionStore;
import com.torrenta.store.LabelStore;
import com.torrenta.store.ProfileStore;
import com.torrenta.store.SearchProviderStore;
import com.torrenta.store.WatchFolderStore;

/**
 * The window's stores, read before it is built (PERF-01): {@code App.main} starts {@link #load} on a
 * thread of its own while the toolkit starts, and {@code start()} waits for it once, with the
 * settings, as the config read the rule allows. The example search definitions are copied in there
 * too, a write the FX thread must not do.
 */
public record Stores(
        ProfileStore profiles,
        LabelStore labels,
        WatchFolderStore watchFolders,
        SearchProviderStore searchProviders,
        DefinitionStore definitions,
        RssStore rss) {

    private static final Logger LOG = Logger.getLogger(Stores.class.getName());

    /** Every store of {@code configDir}, read; blocking, so never on the FX thread. */
    public static Stores load(Path configDir) {
        ProfileStore profiles = new ProfileStore(configDir);
        profiles.load();
        LabelStore labels = new LabelStore(configDir);
        labels.load();
        WatchFolderStore watch = new WatchFolderStore(configDir);
        watch.load();
        SearchProviderStore search = new SearchProviderStore(configDir);
        search.load();
        DefinitionStore definitions = new DefinitionStore(configDir);
        try {
            definitions.installExamples();
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Could not copy the example search definitions into " + definitions.dir(), e);
        }
        definitions.load();
        RssStore rss = new RssStore(configDir);
        rss.load();
        return new Stores(profiles, labels, watch, search, definitions, rss);
    }
}
