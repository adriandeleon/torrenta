package com.torrenta.session;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.torrenta.automation.Automation;
import com.torrenta.automation.Notifiers;
import com.torrenta.content.ContentCheck;
import com.torrenta.content.UnsafeContent;
import com.torrenta.engine.AddRequest;
import com.torrenta.engine.Category;
import com.torrenta.engine.CreatedTorrent;
import com.torrenta.engine.DedupFiles;
import com.torrenta.engine.DedupMode;
import com.torrenta.engine.DedupPlan;
import com.torrenta.engine.Engine;
import com.torrenta.engine.EngineEvent;
import com.torrenta.engine.EngineException;
import com.torrenta.engine.EngineProfile;
import com.torrenta.engine.EngineSettings;
import com.torrenta.engine.Following;
import com.torrenta.engine.FoundFile;
import com.torrenta.engine.Inputs;
import com.torrenta.engine.LinkRequest;
import com.torrenta.engine.MutableSource;
import com.torrenta.engine.Priority;
import com.torrenta.engine.Publication;
import com.torrenta.engine.ShareLimit;
import com.torrenta.engine.Torrent;
import com.torrenta.engine.TorrentDetail;
import com.torrenta.engine.TorrentLabels;
import com.torrenta.engine.TorrentPreview;
import com.torrenta.engine.TorrentState;
import com.torrenta.engine.WatchFolders;
import com.torrenta.net.TorrentFetch;
import com.torrenta.os.Conditions;
import com.torrenta.os.Trash;
import com.torrenta.rss.Article;
import com.torrenta.rss.FeedFetcher;
import com.torrenta.rss.RssService;
import com.torrenta.rss.RssStore;
import com.torrenta.rss.Rule;
import com.torrenta.store.LabelStore;
import com.torrenta.store.Settings;
import com.torrenta.store.WatchFolderStore;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The torrent session without a window (roadmap 1.2, item 1): the engine polled once a second on a
 * thread of its own, the share limits enforced on each poll, the speed schedule looked at every
 * minute, the watch folders, the RSS feeds and their rules, and the IP filter. A window listens to
 * the polls and draws; a headless run, later, will listen and log. No JavaFX here, ever ({@code
 * SessionTest} fails on any of it), so every callback runs on a thread of the session's or the
 * caller's, and an owner that draws hops to its own toolkit thread.
 *
 * <p>The lifecycle: {@link #open} starts what needs no engine (the feeds); {@link #startEngine}
 * builds the profile's engine ({@link EngineFactory}), starts it on a thread of its own, and then
 * the poll, the IP filter and the watch folders ({@link #start}); {@link #switchTo} replaces it
 * with another profile's; {@link #stopEngine} ends it, and {@link #close} the feeds too. An add
 * without a dialog, a watch folder's, an RSS rule's or the owner's own, goes through {@link #add}:
 * the content check ({@code add.unsafeContent}) before or, for a magnet, once its files are known.
 * The session also runs the automation on the engine's events (run-on-event, notifications),
 * keeps the speed histories, and holds an input that arrives before an engine is up until one is
 * ({@link #input}).
 */
public final class Session {

    /** How often the engine is polled. */
    public static final long POLL_MS = 1000;

    /** Builds the engine for a profile: the application's, since the stores and settings are its to hand over. */
    public interface EngineFactory {
        Engine create(EngineProfile profile);
    }

    /** What the session tells its owner; any thread, so an owner that draws must hop. */
    public interface Host {

        /** An engine was built and is about to start: the moment to listen to its events, from the first. */
        default void engineCreated(Engine engine) {}

        /**
         * One of the engine's events, from its first: for the log. The engine's alert thread; the
         * automation has already been told.
         */
        default void event(EngineEvent event) {}

        /**
         * The engine started, and the session polls it, applies the IP filter and watches the
         * folders. The engine-start thread; a poll may be heard before this is.
         */
        default void engineReady(Engine engine) {}

        /** The engine could not be built or started; the session has none. The engine-start thread. */
        default void engineFailed(EngineException failure) {}

        /**
         * A finished torrent reached its share limit and was paused, removed or super seeded (or the
         * attempt failed, which the event says): a {@link EngineEvent.Kind#SEEDING_DONE} event and
         * the snapshot it was decided on, since a removed torrent can no longer be looked up.
         */
        void seedingDone(EngineEvent event, Torrent torrent, boolean removed);

        /**
         * The speed pair was decided: whether the alternative one is in force, why ({@link
         * SpeedMode.Reason#NONE} when it is not), and why the torrents are held paused ({@code
         * NONE} when they are not).
         */
        void limitsRefreshed(boolean alternative, SpeedMode.Reason reason, SpeedMode.Reason paused);

        /** Something failed that a person should hear of. */
        void problem(EngineEvent event);

        /** A line for the log and the status line: a watch folder's add, a rule's, what the content check found. */
        default void report(EngineEvent event) {}

        /** The watch folders started, stopped, or found a folder gone: the Settings page's line. */
        default void watchStatusChanged() {}

        /** The IP filter, or the engine's own blocklist, said what it loaded or why not. */
        default void ipFilterReport(String text) {}
    }

    /** One poll: the engine it was taken from, its torrents and rates, and when. */
    public record Poll(Engine engine, List<Torrent> torrents, Engine.Rates rates, long nowSeconds) {}

    private static final Logger LOG = Logger.getLogger(Session.class.getName());

    private final Settings settings;
    private final LabelStore labels;
    private final WatchFolderStore watchStore;
    private final Host host;
    private final IpFilterController ipFilter;
    private final RssService rss;
    private volatile @Nullable EngineFactory engineFactory;

    /** Whether the window is in front, for the automation's notifications (TRAY-10); never, headless. */
    private volatile java.util.function.BooleanSupplier windowInFront = () -> false;

    private volatile EngineProfile profile = EngineProfile.LOCAL;
    /** The engine started last and not yet stopped: what {@link #stopEngine} and {@link #switchTo} end. */
    private volatile @Nullable Engine running;
    /**
     * Counts {@link #startEngine} calls: an engine that finishes starting after a newer start was
     * asked for (a switch while it was still connecting) is stopped, never polled beside the next.
     */
    private final java.util.concurrent.atomic.AtomicLong generation = new java.util.concurrent.atomic.AtomicLong();
    /** Counted down at the first {@link #start}, and never again: a rule's add waits on it. */
    private final CountDownLatch engineUp = new CountDownLatch(1);

    private volatile @Nullable WatchFolders watcher;
    /** What an engine that fetches its own blocklist (a daemon) said last. */
    private volatile String blocklistStatus = "";
    /** Run-on-event and notifications for the engine in use; built with it. */
    private volatile @Nullable Automation automation;
    /** The session's rates, a sample a poll: the Statistics window's graph, the status bar's minute. */
    private final SpeedHistory history = new SpeedHistory();
    /**
     * The last {@link SpeedHistory#RECENT_SECONDS} of every torrent's rates, by id: a few KiB each,
     * so a torrent's graph is not empty the first time it is followed. Gone with the torrent.
     */
    private final ConcurrentMap<String, SpeedHistory> recent = new ConcurrentHashMap<>();
    /** The full rates of the torrents followed last ({@link #follow}), by id; gone with the torrent. */
    private final FollowedHistories followed = new FollowedHistories();
    /** Inputs that arrived with no engine up, for {@link #inputs} once one is. */
    private final List<String> queuedInputs = new java.util.ArrayList<>();
    /** What an input is given to: the owner's, a dialog or an add without one. */
    private volatile Consumer<String> inputs = text -> {};
    /** Torrents whose content-check mark a poll is handling; keeps the next tick off them meanwhile. */
    private final Set<String> screening = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** A content-check mark set and saved as one: marks come from the adds' threads and the poll's. */
    private final Object marks = new Object();

    /** What the owner heard, numbered, the last thousand: Remote access reads it. */
    private final SessionLog log = new SessionLog(1000);

    private final List<Consumer<Poll>> listeners = new CopyOnWriteArrayList<>();
    private volatile @Nullable Engine engine;
    /** The battery and the network's cost; none until the owner gives the machine's. */
    private volatile Conditions.Source conditions = Conditions.Source.NONE;

    private volatile @Nullable ScheduledExecutorService poller;
    /** The updatable torrents this machine publishes, {@code keys/<name>.key}. */
    private final com.torrenta.store.KeyStore keys;

    private volatile ShareLimit globalShareLimit = ShareLimit.NONE;
    private volatile Map<String, ShareLimit> shareOverrides = Map.of();

    /**
     * @param configDir where the IP filter keeps its cache
     * @param notify where the feeds' listeners are told of a change: a window's toolkit thread
     */
    public Session(
            Settings settings,
            Path configDir,
            LabelStore labels,
            WatchFolderStore watchStore,
            RssStore rssStore,
            Executor notify,
            Host host) {
        this.settings = settings;
        this.labels = labels;
        this.watchStore = watchStore;
        this.host = host;
        this.ipFilter = new IpFilterController(settings, configDir);
        this.keys = new com.torrenta.store.KeyStore(configDir);
        this.rss = new RssService(
                rssStore,
                new FeedFetcher(),
                settings::rssRefreshMinutes,
                r -> Thread.ofVirtual().name("rss-fetch").start(r),
                notify);
        rss.setDownloader(
                this::downloadForRule,
                settings::rssAutoDownload,
                (message, failed) -> tellReport(
                        EngineEvent.session(failed ? EngineEvent.Level.WARNING : EngineEvent.Level.INFO, message)));
    }

    /** The session's recent events, for Remote access's {@code log/main}. */
    public SessionLog log() {
        return log;
    }

    private void tellEvent(EngineEvent event) {
        log.add(event);
        host.event(event);
    }

    private void tellReport(EngineEvent event) {
        log.add(event);
        host.report(event);
    }

    private void tellProblem(EngineEvent event) {
        log.add(event);
        host.problem(event);
    }

    /** The feeds, their articles and rules: the window's RSS tab reads and changes them. */
    public RssService rss() {
        return rss;
    }

    /** The IP filter, for its status line. */
    public IpFilterController ipFilter() {
        return ipFilter;
    }

    /** What an engine that fetches its own blocklist said last; empty before it said anything. */
    public String blocklistStatus() {
        return blocklistStatus;
    }

    /** The watch folders while an engine is up; null otherwise. */
    public @Nullable WatchFolders watcher() {
        return watcher;
    }

    /** The window says how to tell whether it is in front; asked on the automation's threads. */
    public void setWindowInFront(java.util.function.BooleanSupplier inFront) {
        this.windowInFront = inFront;
    }

    public void setEngineFactory(EngineFactory factory) {
        this.engineFactory = factory;
    }

    /** The profile the engine is, or is being, started from; the local engine's at first. */
    public EngineProfile profile() {
        return profile;
    }

    /**
     * Any thread. Builds the engine for {@code next} and starts it on an {@code engine-start}
     * thread (loading a native library or reaching a daemon takes longer than a caller should
     * wait), then polls it ({@link #start}); the host hears {@link Host#engineReady} or {@link
     * Host#engineFailed}. The host hears {@link Host#engineCreated} first, on this thread.
     */
    public void startEngine(EngineProfile next) {
        EngineFactory factory = engineFactory;
        if (factory == null) throw new IllegalStateException("no engine factory");
        profile = next;
        long mine = generation.incrementAndGet();
        Engine fresh;
        try {
            fresh = factory.create(next);
        } catch (RuntimeException e) {
            host.engineFailed(new EngineException(e.getMessage() == null ? e.toString() : e.getMessage(), e));
            return;
        }
        Automation a = new Automation(
                fresh,
                settings::automation,
                Notifiers.forPlatform(),
                this::tellReport,
                () -> windowInFront.getAsBoolean());
        automation = a;
        fresh.addListener(event -> {
            // The automation decides on the alert thread and does its work on threads of its own.
            a.handle(event);
            tellEvent(event);
        });
        host.engineCreated(fresh);
        Thread starter = new Thread(
                () -> {
                    try {
                        fresh.start();
                    } catch (EngineException e) {
                        // A start overtaken by a newer one says nothing: the newer one will.
                        if (generation.get() == mine) host.engineFailed(e);
                        return;
                    } catch (RuntimeException e) {
                        LOG.log(Level.WARNING, "The engine failed to start", e);
                        if (generation.get() == mine)
                            host.engineFailed(
                                    new EngineException(e.getMessage() == null ? e.toString() : e.getMessage(), e));
                        return;
                    }
                    synchronized (this) {
                        if (generation.get() != mine) {
                            fresh.stop();
                            return;
                        }
                        running = fresh;
                        start(fresh);
                    }
                    host.engineReady(fresh);
                    flushInputs();
                },
                "engine-start");
        starter.setDaemon(true);
        starter.start();
    }

    /**
     * Any thread. Another profile's engine in place of the one running: the poll and the watch
     * folders stop first, the old engine stops on a thread of its own, the next one starts as
     * {@link #startEngine} starts it.
     */
    public void switchTo(EngineProfile next) {
        Engine old = running;
        running = null;
        stop();
        if (old != null) Thread.ofVirtual().name("engine-stop").start(old::stop);
        startEngine(next);
    }

    /** Any thread, at quit: the poll and the watch folders, then the engine itself, on this thread. */
    public void stopEngine() {
        generation.incrementAndGet();
        Engine e = running;
        running = null;
        stop();
        if (e != null) e.stop();
    }

    /** Starts what needs no engine: the feeds, which fetch on their schedule from now. */
    public void open() {
        rss.start();
    }

    /** Ends everything: the poll, the watch folders, the feeds. Any thread, idempotent. */
    public void close() {
        stop();
        rss.stop();
        closeConditions();
        streams.close();
    }

    /** Serves files to a player on this machine while they download; started by the first URL. */
    private final com.torrenta.stream.StreamServer streams = new com.torrenta.stream.StreamServer(() -> engine);

    /**
     * Any thread. A URL a player on this machine can open for file {@code fileIndex} of torrent
     * {@code id}, served while it downloads ({@link Engine.Capability#STREAMING}); a new one each
     * time, good for as long as the app runs.
     */
    public String streamUrl(String id, int fileIndex, String name) throws IOException {
        Engine e = engine;
        if (e == null || !e.capabilities().has(Engine.Capability.STREAMING))
            throw new IOException(tr("engine.error.noStreaming"));
        return streams.url(id, fileIndex, name);
    }

    /** The pieces of torrent {@code id} a player's read-ahead covers now; empty while none plays it. */
    public java.util.Optional<com.torrenta.engine.PieceMath.Span> streamWindow(String id) {
        return streams.window(id);
    }

    /** Hears every poll, on the poll thread, after the share limits have been applied. */
    public void addListener(Consumer<Poll> listener) {
        listeners.add(listener);
    }

    /** The engine being polled; null before {@link #start} and after {@link #stop}. */
    public @Nullable Engine engine() {
        return engine;
    }

    /**
     * Begins polling {@code engine}: once a second, and the speed schedule once a minute, the
     * first of each at once. A session already polling another engine is stopped first.
     */
    public synchronized void start(Engine engine) {
        stop();
        this.engine = engine;
        globalShareLimit = settings.shareLimit();
        ScheduledExecutorService p = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "engine-poll");
            t.setDaemon(true);
            return t;
        });
        poller = p;
        // A delay after each run, not a rate: a poll that overran must not be followed by the ones it
        // missed back to back, each flooding the FX thread with a snapshot. The same for the rest.
        p.scheduleWithFixedDelay(this::poll, 0, POLL_MS, TimeUnit.MILLISECONDS);
        p.scheduleWithFixedDelay(this::refreshLimits, 0, 60, TimeUnit.SECONDS);
        // Updatable torrents: a look for newer versions when due (the lookups block, so not on the
        // poll thread), and the old versions let go of once the new ones are complete.
        p.scheduleWithFixedDelay(
                () -> Thread.ofVirtual().name("follow").start(this::lookForVersions),
                FOLLOW_FIRST_MINUTES,
                FOLLOW_TICK_MINUTES,
                TimeUnit.MINUTES);
        p.scheduleWithFixedDelay(this::letGoOfOldVersions, 30, 30, TimeUnit.SECONDS);
        // What this machine publishes, put back in the DHT when it is no longer found there.
        p.scheduleWithFixedDelay(
                () -> Thread.ofVirtual().name("republish").start(this::republish),
                REPUBLISH_FIRST_MINUTES,
                REPUBLISH_MINUTES,
                TimeUnit.MINUTES);
        engineUp.countDown();
        startIpFilter(engine);
        watcher = new WatchFolders(engine, new Watching());
        restartWatching();
    }

    /**
     * Any thread, idempotent. Ends the polling before the engine stops: a poll of a stopped engine
     * sees no torrents, which a window would take for the torrents having gone. A poll in flight
     * finishes first, bounded to three seconds.
     */
    public synchronized void stop() {
        ScheduledExecutorService p = poller;
        poller = null;
        engine = null;
        WatchFolders w = watcher;
        watcher = null;
        // stop() waits for a folder's poll in progress, which may be inside the engine.
        if (w != null) Thread.ofVirtual().name("watch-folders-stop").start(w::stop);
        if (p == null) return;
        p.shutdownNow();
        try {
            p.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Runs {@code task} on the poll thread, {@code period} after each run, never overlapping a poll; false once stopped. */
    public boolean schedule(Runnable task, long initialDelay, long period, TimeUnit unit) {
        ScheduledExecutorService p = poller;
        if (p == null) return false;
        try {
            p.scheduleWithFixedDelay(task, initialDelay, period, unit);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    /** Runs {@code task} once on the poll thread, after the poll in progress if any; false once stopped. */
    public boolean execute(Runnable task) {
        ScheduledExecutorService p = poller;
        if (p == null) return false;
        try {
            p.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    /** The engine settings changed: the global share limit is read again, the speeds at once. */
    public void settingsChanged(EngineSettings current) {
        globalShareLimit = current.queue().share();
    }

    /**
     * Any thread but a toolkit's. The settings as they now stand, applied to the engine in use and
     * the speed pair re-decided: what a change from outside the window (Remote access) needs. The
     * owner hears the pair through {@code limitsRefreshed}.
     */
    public void applySettings() throws EngineException {
        EngineSettings current = settings.engineSettings();
        settingsChanged(current);
        Engine e = engine;
        if (e == null) return;
        e.applySettings(current);
        refreshLimits();
    }

    /** The share limit in force for a torrent: its own, else the global one. */
    public ShareLimit shareLimitFor(Torrent t) {
        ShareLimit own = shareOverrides.get(t.id());
        return own != null ? own : globalShareLimit;
    }

    /**
     * Where the battery and the network's cost are read from (the machine's, from the owner; a
     * fixed one in a test). A change it reports is looked at at once, on the poll thread, rather
     * than at the next minute.
     */
    public void setConditions(Conditions.Source source) {
        Conditions.Source old = conditions;
        conditions = source;
        source.onChange(() -> execute(this::refreshLimits));
        if (old != source) old.close();
        execute(this::refreshLimits);
    }

    /** Closes the conditions' source (the system bus, on Linux). */
    private void closeConditions() {
        conditions.close();
        conditions = Conditions.Source.NONE;
    }

    /**
     * Any thread (the poll's, once a minute, after a settings change and when a condition
     * changes): which pair of speed limits is in force ({@link SpeedMode}: the person's switch,
     * flipped to the schedule's, the battery's or the network's decision when that changes), and
     * whether a condition holds the torrents paused ({@link ConditionPause}); the engine is told
     * and the owner hears. An engine whose daemon keeps its own schedule decides the pair itself.
     */
    public void refreshLimits() {
        Engine e = engine;
        if (e == null) return;
        // A lock of its own: start() and stop() hold the session's, and stop() waits for the poll
        // thread, which may be in here.
        synchronized (limitsLock) {
            decideLimits(e);
        }
    }

    /** One decision at a time: the minute's, a setting's and a condition's can come together. */
    private final Object limitsLock = new Object();

    private volatile boolean alternativeInForce;

    /** The alternative speed pair is in force, as last decided; the web API's answer. */
    public boolean alternativeInForce() {
        return alternativeInForce;
    }

    private void decideLimits(Engine e) {
        try {
            EngineSettings.Speed speed = settings.engineSettings().speed();
            boolean altOn = speed.alternativeOn();
            SpeedMode.Auto auto = SpeedMode.Auto.NOTHING;
            if (e.capabilities().has(Engine.Capability.SPEED_CONDITIONS)) {
                auto = SpeedMode.auto(
                        speed,
                        LocalDateTime.now(),
                        conditions.read(),
                        SpeedMode.Rule.byName(settings.get(Settings.SPEED_ON_BATTERY, "")),
                        SpeedMode.Rule.byName(settings.get(Settings.SPEED_ON_METERED, "")));
                SpeedMode.Step step = SpeedMode.next(altOn, settings.get(Settings.SPEED_AUTO_WAS, ""), auto);
                if (!step.autoWas().equals(settings.get(Settings.SPEED_AUTO_WAS, "")) || step.altOn() != altOn) {
                    settings.set(Settings.SPEED_AUTO_WAS, step.autoWas());
                    settings.set(Settings.SPEED_ALT_ON, String.valueOf(step.altOn()));
                    settings.saveQuietly();
                }
                if (step.changed()) {
                    tellEvent(EngineEvent.session(
                            EngineEvent.Level.INFO,
                            step.altOn()
                                    ? tr(
                                            "speed.event.alternative",
                                            auto.reason().pill())
                                    : tr("speed.event.normal")));
                }
                altOn = step.altOn();
                holdPaused(e, auto);
            }
            boolean inForce = e.refreshLimits(altOn);
            alternativeInForce = inForce;
            host.limitsRefreshed(inForce, SpeedMode.shown(inForce, auto), auto.pauseReason());
        } catch (EngineException ex) {
            tellProblem(EngineEvent.session(EngineEvent.Level.ERROR, ex.getMessage()));
        }
    }

    /**
     * A condition's pause: the running torrents paused when it starts, exactly those resumed when
     * it ends. What is held, and that it is, are kept in the settings (this machine's only), so a
     * restart in between resumes them still.
     */
    private void holdPaused(Engine e, SpeedMode.Auto auto) throws EngineException {
        boolean before = Boolean.parseBoolean(settings.get(Settings.SPEED_CONDITION_PAUSING, "false"));
        Set<String> held = new java.util.LinkedHashSet<>();
        for (String id : settings.get(Settings.SPEED_CONDITION_HELD, "").split(","))
            if (!id.isBlank()) held.add(id.trim());
        ConditionPause.Step step = ConditionPause.next(auto.pause(), before, e.torrents(), held);
        for (String id : step.pause()) e.pause(id);
        for (String id : step.resume()) e.resume(id);
        if (before != auto.pause() || !step.held().equals(held)) {
            settings.set(Settings.SPEED_CONDITION_PAUSING, String.valueOf(auto.pause()));
            settings.set(Settings.SPEED_CONDITION_HELD, String.join(",", step.held()));
            settings.saveQuietly();
        }
        if (!step.pause().isEmpty())
            tellEvent(EngineEvent.session(
                    EngineEvent.Level.INFO,
                    tr(
                            "speed.event.paused",
                            step.pause().size(),
                            auto.pauseReason().pill())));
        if (!step.resume().isEmpty())
            tellEvent(EngineEvent.session(
                    EngineEvent.Level.INFO,
                    tr("speed.event.resumed", step.resume().size())));
    }

    /**
     * Poll thread. One snapshot, the share limits applied to it, then every listener. A periodic task
     * that throws is never run again, so nothing may escape: a failing listener is logged and the
     * next one, and the next poll, still run.
     */
    private void poll() {
        Engine e = engine;
        if (e == null) return;
        List<Torrent> torrents;
        Engine.Rates rates;
        try {
            torrents = e.torrents();
            rates = e.rates();
            enforceShareLimits(e, torrents);
            screenPending(e, torrents);
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Poll failed", ex);
            return;
        }
        long nowSeconds = System.currentTimeMillis() / 1000;
        recordRates(torrents, rates, nowSeconds);
        Poll poll = new Poll(e, torrents, rates, nowSeconds);
        for (Consumer<Poll> listener : listeners) {
            try {
                listener.accept(poll);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "A poll listener failed", ex);
            }
        }
    }

    /**
     * Poll thread. libtorrent ranks seeds by the share limits but pauses nothing by them, so the
     * rule is applied here, once a second: a finished torrent past its own or the global limit is
     * paused, removed (with its files or without) or super seeded, and the owner hears of it. A
     * paused one no longer qualifies, so it is done once; resuming it by hand seeds it until the
     * next tick, raising the limit seeds it for good.
     */
    private void enforceShareLimits(Engine engine, List<Torrent> torrents) {
        ShareLimit global = globalShareLimit;
        Map<String, ShareLimit> overrides = settings.shareOverrides();
        shareOverrides = overrides;
        if (!global.limited() && overrides.isEmpty()) return;
        for (Torrent t : torrents) {
            Optional<ShareLimit.Action> due = ShareLimit.decide(t, global, overrides.get(t.id()));
            if (due.isEmpty()) continue;
            // A synced setting can ask a daemon for super seeding, which it lacks; failing that
            // every second would fill the log, so the limit does nothing there.
            if (due.get() == ShareLimit.Action.SUPER_SEED
                    && engine.capabilities().lacks(Engine.Capability.SUPER_SEEDING)) continue;
            String text;
            try {
                text = switch (due.get()) {
                    case PAUSE -> {
                        engine.pause(t.id());
                        yield tr("log.shareLimit.paused", t.name());
                    }
                    case REMOVE -> {
                        engine.remove(t.id(), false);
                        yield tr("log.shareLimit.removed", t.name());
                    }
                    case REMOVE_DATA -> {
                        boolean toTrash = removesToTrash(engine);
                        removeWithFiles(engine, t);
                        yield tr(toTrash ? "log.shareLimit.removedTrash" : "log.shareLimit.removedData", t.name());
                    }
                    case SUPER_SEED -> {
                        engine.setSuperSeeding(t.id(), true);
                        yield tr("log.shareLimit.superSeeding", t.name());
                    }
                };
            } catch (EngineException ex) {
                text = tr("log.shareLimit.failed", t.name(), ex.getMessage());
            }
            boolean removed = due.get() == ShareLimit.Action.REMOVE || due.get() == ShareLimit.Action.REMOVE_DATA;
            EngineEvent event =
                    EngineEvent.of(EngineEvent.Kind.SEEDING_DONE, EngineEvent.Level.INFO, t.id(), t.name(), text);
            // The snapshot goes along: a removed torrent cannot be looked up for the placeholders.
            Automation a = automation;
            if (a != null) a.handle(event, t);
            log.add(event);
            host.seedingDone(event, t, removed);
        }
    }

    // ---- watch folders --------------------------------------------------------------------------

    /** Any thread. (Re)starts the watch folders on the stored list; nothing until an engine is up. */
    public void restartWatching() {
        WatchFolders w = watcher;
        if (w == null) return;
        List<com.torrenta.engine.WatchFolder> entries = watchStore.entries();
        // start() waits for a poll in progress, which may be inside the engine: never on the caller's thread.
        Thread.ofVirtual().name("watch-folders-start").start(() -> {
            w.start(entries);
            host.watchStatusChanged();
        });
    }

    /** What the watch folders need: the settings, the categories, the owner's screened add. */
    private final class Watching implements WatchFolders.Host {
        @Override
        public Path defaultDownloadDir() {
            return settings.downloadDir();
        }

        @Override
        public Optional<Category> category(String name) {
            return labels.category(name);
        }

        @Override
        public AddRequest.Storage storage(Path destination) {
            return settings.storage(destination);
        }

        @Override
        public void report(EngineEvent event) {
            tellReport(event);
        }

        @Override
        public void statusChanged() {
            host.watchStatusChanged();
        }

        @Override
        public AddRequest.Source resolve(AddRequest.Source source) throws EngineException {
            try {
                return Session.this.resolve(source);
            } catch (IOException e) {
                throw new EngineException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
            }
        }

        @Override
        public Torrent add(Engine engine, AddRequest request) throws EngineException {
            return Session.this.add(engine, request);
        }
    }

    // ---- removing with files --------------------------------------------------------------------

    /** How often a file the engine still holds is tried again, and how far apart: five seconds. */
    static final int TRASH_ATTEMPTS = 20;

    static final long TRASH_RETRY_MS = 250;

    /** Where Remove with files puts them rather than deleting them; a test's own folder in tests. */
    private volatile Trash trash = Trash.forPlatform();

    void useTrash(Trash t) {
        trash = t;
    }

    /** Whether a remove with files moves them to the trash: the setting, and files on this machine. */
    public boolean removesToTrash(Engine e) {
        return settings.removeToTrash() && e.capabilities().has(Engine.Capability.LOCAL_FILES);
    }

    /**
     * Any thread but the FX one. Removes a torrent with its files: into the desktop's trash when
     * {@link #removesToTrash}, deleted by the engine otherwise. The torrent goes at once; its files
     * follow on a virtual thread, each tried again for a few seconds while the engine lets go of
     * it (Windows will not move an open file), and one the trash refuses stays on disk and is said.
     */
    public void removeWithFiles(Engine e, Torrent t) throws EngineException {
        Optional<Engine.OnDisk> where = removesToTrash(e) ? e.onDisk(t.id()) : Optional.empty();
        if (where.isEmpty()) {
            e.remove(t.id(), true);
            return;
        }
        e.remove(t.id(), false);
        Trash to = trash;
        Thread.ofVirtual().name("trash").start(() -> moveToTrash(to, t, where.get()));
    }

    /** The trash thread: every entry of the plan, then the engine's leftovers deleted. */
    void moveToTrash(Trash to, Torrent t, Engine.OnDisk onDisk) {
        boolean all = true;
        for (Path entry : TrashPlan.entries(onDisk)) {
            IOException last = null;
            for (int attempt = 0; attempt < TRASH_ATTEMPTS; attempt++) {
                try {
                    to.trash(entry);
                    last = null;
                    break;
                } catch (IOException ex) {
                    last = ex;
                }
                try {
                    Thread.sleep(TRASH_RETRY_MS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (last != null) {
                all = false;
                String why = last.getMessage() == null ? last.toString() : last.getMessage();
                tellReport(EngineEvent.warning(t.id(), t.name(), tr("engine.event.trashFailed", entry, why)));
            }
        }
        for (Path scratch : onDisk.scratch()) {
            try {
                Files.deleteIfExists(scratch);
            } catch (IOException ex) {
                // A part file left behind is clutter, not data.
            }
        }
        if (all) tellReport(EngineEvent.info(t.id(), t.name(), tr("engine.event.trashed", t.name())));
    }

    // ---- RSS rules ------------------------------------------------------------------------------

    /**
     * The fetch thread: a rule matched an article. The feeds due at start are fetched before the
     * engine is up, so the add waits for it, bounded; a failure is the rule's to report.
     */
    private void downloadForRule(Rule rule, Article article) throws IOException {
        try {
            engineUp.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        Engine e = engine;
        if (e == null) throw new IOException(tr("status.engineNotRunning"));
        Optional<Path> categoryFolder = labels.category(rule.category()).flatMap(Category::path);
        try {
            AddRequest.Source source = resolve(RuleAdd.sourceOf(article, new TorrentFetch()::fetch));
            add(e, RuleAdd.request(rule, source, addDefaults(), categoryFolder));
        } catch (EngineException ex) {
            throw new IOException(ex.getMessage() == null ? ex.toString() : ex.getMessage(), ex);
        }
    }

    // ---- IP filter ------------------------------------------------------------------------------

    /**
     * At start: the filter from disk first, so no peer slips in while a download runs, then the
     * fetch if due, then every hour. An engine that fetches its own blocklist (a daemon) is told
     * the URL instead, and only when a blocklist is wanted.
     */
    private void startIpFilter(Engine engine) {
        if (engine.capabilities().has(Engine.Capability.IP_FILTER)) {
            ipFilter.setEngine(engine);
            Thread.ofVirtual().name("ip-filter").start(() -> {
                ipFilter.applyStored(host::ipFilterReport);
                ipFilter.refreshIfDue(host::ipFilterReport);
            });
            schedule(() -> ipFilter.refreshIfDue(host::ipFilterReport), 1, 1, TimeUnit.HOURS);
        } else if (engine.capabilities().has(Engine.Capability.BLOCKLIST_URL) && settings.ipFilterEnabled()) {
            refreshBlocklist();
        }
    }

    /** Any thread: the IP filter's settings or bans changed; {@code force} fetches even when not due. */
    public void refreshIpFilter(boolean force) {
        Engine e = engine;
        if (e == null) return;
        if (e.capabilities().has(Engine.Capability.IP_FILTER)) {
            Thread.ofVirtual().name("ip-filter").start(() -> ipFilter.refresh(force, host::ipFilterReport));
        } else if (e.capabilities().has(Engine.Capability.BLOCKLIST_URL)) {
            refreshBlocklist();
        }
    }

    /**
     * Any thread. An engine that fetches its own blocklist is told the URL and the switch from the
     * settings, and asked to fetch now; what it says is the owner's to show.
     */
    private void refreshBlocklist() {
        Engine e = engine;
        if (e == null) return;
        String url = settings.ipFilterUrl();
        boolean on = settings.ipFilterEnabled();
        Thread.ofVirtual().name("blocklist").start(() -> {
            String text;
            try {
                long ranges = e.setBlocklist(url, on);
                text = !on || url.isBlank()
                        ? tr("status.blocklist.off")
                        : tr("status.blocklist.applied", ranges < 0 ? 0 : ranges, ranges < 0 ? 0 : 1);
            } catch (EngineException ex) {
                text = tr("status.blocklist.failed", ex.getMessage());
            }
            blocklistStatus = text;
            host.ipFilterReport(text);
        });
    }

    // ---- adds without a dialog ------------------------------------------------------------------

    // ---- imports from another client --------------------------------------------------------------

    /** What an import did: how many came over, and each one that did not, with why. */
    public record ImportResult(int imported, List<String> failed) {}

    /**
     * Any thread but a toolkit's. The chosen torrents of another client brought over (roadmap 1.3,
     * item 1): each one's category filed first, with the other client's folder for it when
     * Torrenta has no such category, its tags kept, the torrent adopted as it was (checked on the
     * add when the plan said its files do not match), its own share limits kept; a line in the log
     * for the whole and one for each that failed. One that fails costs that one.
     */
    public ImportResult importTorrents(List<com.torrenta.migrate.ImportPlan.Item> chosen) throws EngineException {
        Engine e = running;
        if (e == null) throw new EngineException(tr("status.engineNotRunning"));
        if (e.capabilities().lacks(Engine.Capability.IMPORT_RESUME))
            throw new EngineException(tr("engine.error.noImport"));
        int imported = 0;
        List<String> failed = new java.util.ArrayList<>();
        String client = "";
        for (com.torrenta.migrate.ImportPlan.Item item : chosen) {
            com.torrenta.migrate.ImportCandidate c = item.candidate();
            client = c.client();
            try {
                if (!c.category().isEmpty() && labels.category(c.category()).isEmpty())
                    labels.putCategory(new Category(c.category(), c.categoryPath()));
                if (!c.tags().isEmpty()) labels.addTags(c.tags());
                String id = e.adopt(new Engine.Adoption(
                        c.resume(),
                        c.metainfo(),
                        c.savePath(),
                        new com.torrenta.engine.TorrentLabels(c.category(), c.tags(), c.rename()),
                        c.shownName(),
                        item.verdict().checkedOnTheAdd(),
                        c.renamed()));
                ShareLimit own = importedShare(c, settings.shareLimit());
                if (own != null) settings.setShareOverride(id, own);
                imported++;
            } catch (EngineException | java.io.IOException | RuntimeException ex) {
                String why = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                failed.add(c.shownName() + ": " + why);
                tellReport(EngineEvent.warning(c.id(), c.shownName(), tr("import.failed", why)));
            }
        }
        settings.saveQuietly();
        if (imported > 0 || !failed.isEmpty())
            tellReport(EngineEvent.session(
                    failed.isEmpty() ? EngineEvent.Level.INFO : EngineEvent.Level.WARNING,
                    tr("import.summary", imported, client, failed.size())));
        return new ImportResult(imported, List.copyOf(failed));
    }

    /**
     * The other client's own share limit for a torrent as Torrenta's: -2 there is the global limit
     * (no limit of its own here), -1 none; a half at -2 takes the global value. Null when both are
     * the global one. Pure.
     */
    static @Nullable ShareLimit importedShare(com.torrenta.migrate.ImportCandidate c, ShareLimit global) {
        if (c.ratioLimit() == -2 && c.seedingMinutes() == -2) return null;
        double ratio = c.ratioLimit() == -2 ? global.ratio() : Math.max(0, c.ratioLimit());
        int minutes = c.seedingMinutes() == -2 ? global.seedingMinutes() : (int) Math.max(0, c.seedingMinutes());
        return new ShareLimit(ratio, minutes, global.action());
    }

    /**
     * What an add without a dialog starts from: the settings' defaults, with a daemon's own
     * download folder when the files are not on this machine.
     */
    public AddDefaults addDefaults() {
        AddDefaults d = AddDefaults.from(settings);
        Engine e = engine;
        if (e != null && e.capabilities().lacks(Engine.Capability.LOCAL_FILES)) {
            String remote = e.downloadDir();
            if (!remote.isEmpty()) return d.withSavePath(Path.of(remote));
        }
        return d;
    }

    /**
     * Any thread but a toolkit's. An add without a dialog, through the content check ({@link
     * UnsafeContent}, {@code add.unsafeContent}): a {@code .torrent} is checked before it is
     * added, its flagged files skipped or the add refused; a magnet has no files yet, so it is
     * added to stop once its metadata is in and marked for the poll to check ({@link
     * #screenPending}). What was found is the host's to log; a refusal is thrown, so each path
     * reports it as it reports a failed add. A torrent already in the list is left as it is: the
     * engine hands it back, and its files are not this add's to change.
     */
    public Torrent add(Engine e, AddRequest request) throws EngineException {
        Torrent added = screenedAdd(e, request);
        attachFollowing(e, added);
        return added;
    }

    private Torrent screenedAdd(Engine e, AddRequest request) throws EngineException {
        UnsafeContent mode = UnsafeContent.byName(settings.addUnsafeContent());
        Set<String> before = new HashSet<>();
        for (Torrent t : e.torrents()) before.add(t.id());
        if (request.source() instanceof AddRequest.TorrentFile file) {
            TorrentPreview preview = e.inspect(file.bytes());
            if (before.contains(preview.id())) return e.add(request);
            ContentCheck check = UnsafeContent.check(preview, request);
            UnsafeContent.Decision decision = UnsafeContent.decide(mode, check, UnsafeContent.wanted(preview, request));
            if (decision.refused()) throw new UnsafeContent.Refused(preview.name(), decision, check);
            AddRequest screened = decision == UnsafeContent.Decision.SKIP
                    ? UnsafeContent.withSkipped(request, check.indices())
                    : request;
            // Without a dialog nobody is asked: links as the setting allows, copies only when chosen.
            DedupMode dedup = DedupMode.byName(settings.addDedup());
            if (dedup.links()) screened = placeFound(e, screened, preview, true, dedup.copiesWithoutAsking());
            Torrent added = e.add(screened);
            String line = UnsafeContent.logLine(decision, added.name(), check, false);
            if (!line.isEmpty()) tellReport(EngineEvent.warning(added.id(), added.name(), line));
            return added;
        }
        // A magnet: stopped once its files are known, unless a person chose otherwise or the
        // engine cannot stop on metadata (a daemon); then it is checked while it runs.
        boolean stop = mode != UnsafeContent.ADD
                && request.stopCondition() == AddRequest.StopCondition.NONE
                && e.capabilities().has(Engine.Capability.STOP_CONDITION);
        Torrent added = e.add(stop ? request.withStopCondition(AddRequest.StopCondition.METADATA_RECEIVED) : request);
        if (before.contains(added.id())) return added;
        mark(added.id(), new UnsafeContent.Pending(mode, stop && !request.startPaused()).format());
        return added;
    }

    /**
     * Any thread but a toolkit's, and blocking: a copy can take minutes. The files of {@code
     * preview} that are complete on disk in another torrent ({@link DedupPlan}, from the engine's
     * {@link Engine#contentIndex}) put where the add will look for them, the links when {@code
     * links}, the copies when {@code copies}; the request comes back with them recorded for the Files tab, or
     * as it was. The add's own check verifies every byte. A torrent the engine has already, or an
     * engine without {@link Engine.Capability#DEDUP}, is left as it is; a file that cannot be
     * placed is downloaded as it would have been, and said in the debug log.
     */
    public AddRequest placeFound(Engine e, AddRequest request, TorrentPreview preview, boolean links, boolean copies) {
        if (!(links || copies) || !e.capabilities().has(Engine.Capability.DEDUP)) return request;
        Map<String, String> names = new HashMap<>();
        for (Torrent t : e.torrents()) names.put(t.id(), t.name());
        if (names.containsKey(preview.id())) return request;
        Set<Integer> skipped = new HashSet<>();
        request.filePriorities().forEach((index, priority) -> {
            if (priority == Priority.IGNORE) skipped.add(index);
        });
        DedupPlan plan = DedupPlan.of(
                preview,
                e.contentIndex(),
                skipped,
                request.storage().start(request.savePath()),
                request.storage().layout(),
                DedupPlan.Disk.SYSTEM);
        if (plan.isEmpty()) return request;
        DedupFiles.Placed placed =
                DedupFiles.place(plan, links, copies, DedupFiles.Cloner.SYSTEM, id -> names.getOrDefault(id, id));
        for (String problem : placed.problems())
            LOG.warning("Not placed from disk for " + preview.name() + ", downloaded instead: " + problem);
        if (placed.isEmpty()) return request;
        tellReport(EngineEvent.info(preview.id(), preview.name(), dedupLine(preview.name(), placed)));
        return request.withStorage(request.storage().withFound(placed.found()));
    }

    /** "3 files of “Album” were already on disk and are not downloaded: 2 linked, 1 copied". */
    static String dedupLine(String name, DedupFiles.Placed placed) {
        Map<FoundFile.How, Integer> by = new java.util.EnumMap<>(FoundFile.How.class);
        for (FoundFile f : placed.found().values()) by.merge(f.how(), 1, Integer::sum);
        List<String> parts = new java.util.ArrayList<>();
        by.forEach((how, n) -> parts.add(tr("dedup.how." + how.key(), n)));
        return tr("dedup.event.placed", placed.found().size(), name, String.join(", ", parts));
    }

    /**
     * Poll thread. A magnet added without a dialog waits, stopped, for its file list; once it has
     * one, the content check runs under the setting it was added with: started as it is (a
     * warning when something was found), started without the flagged files, or removed before
     * anything was downloaded. {@link #screening} keeps a torrent from being handled twice.
     */
    private void screenPending(Engine engine, List<Torrent> snapshot) {
        Map<String, String> pending = settings.unsafeContentPending();
        if (pending.isEmpty()) return;
        Map<String, Torrent> byId = new HashMap<>();
        for (Torrent t : snapshot) byId.put(t.id(), t);
        for (Map.Entry<String, String> entry : pending.entrySet()) {
            String id = entry.getKey();
            Torrent t = byId.get(id);
            if (t == null) {
                // Marked after this tick's snapshot was taken, or removed since: the next tick knows.
                if (!screening.add(id)) continue;
                boolean gone;
                try {
                    gone = engine.torrents().stream().noneMatch(x -> x.id().equals(id));
                } catch (RuntimeException ex) {
                    gone = false;
                }
                if (gone) clearPending(id);
                else screening.remove(id);
                continue;
            }
            if (t.state() == TorrentState.FETCHING_METADATA || !screening.add(id)) continue;
            try {
                List<TorrentDetail.FileStatus> files =
                        engine.detail(id, Set.of(TorrentDetail.Part.FILES)).files();
                if (files.isEmpty()) {
                    screening.remove(id);
                    continue;
                }
                UnsafeContent.Pending p = UnsafeContent.Pending.parse(entry.getValue());
                ContentCheck check = ContentCheck.of(
                        UnsafeContent.previewOf(t, files),
                        i -> files.stream().anyMatch(f -> f.index() == i && f.priority() != Priority.IGNORE));
                int wanted = (int) files.stream()
                        .filter(f -> f.priority() != Priority.IGNORE)
                        .count();
                UnsafeContent.Decision decision = UnsafeContent.decide(p.mode(), check, wanted);
                if (decision.refused()) {
                    engine.remove(id, false);
                } else {
                    if (decision == UnsafeContent.Decision.SKIP)
                        for (int index : check.indices()) engine.setFilePriority(id, index, Priority.IGNORE);
                    if (p.resume()) engine.resume(id);
                }
                String line = UnsafeContent.logLine(decision, t.name(), check, true);
                if (!line.isEmpty()) tellReport(EngineEvent.warning(id, t.name(), line));
            } catch (EngineException ex) {
                tellReport(EngineEvent.warning(id, t.name(), ex.getMessage()));
            }
            clearPending(id);
        }
    }

    /** A torrent's content-check mark set, or with {@code null} cleared, and saved. */
    private void mark(String id, @Nullable String value) {
        synchronized (marks) {
            settings.setUnsafeContentPending(id, value);
            settings.saveQuietly();
        }
    }

    /** A torrent's mark cleared and saved, and the guard let go after. */
    private void clearPending(String id) {
        mark(id, null);
        screening.remove(id);
    }

    // ---- automation -----------------------------------------------------------------------------

    /** Settings → Automation's Test: a notification now, through the platform's notifier. */
    public void testNotification() {
        Automation a = automation;
        if (a != null) a.testNotification();
    }

    // ---- statistics -----------------------------------------------------------------------------

    /** Poll thread: the session's rates and every torrent's, before the listeners hear the poll. */
    private void recordRates(List<Torrent> torrents, Engine.Rates rates, long nowSeconds) {
        history.add(nowSeconds, rates.download(), rates.upload());
        Set<String> present = new HashSet<>();
        for (Torrent t : torrents) {
            present.add(t.id());
            recent.computeIfAbsent(t.id(), k -> SpeedHistory.recent())
                    .add(nowSeconds, t.downloadRate(), t.uploadRate());
            followed.add(t.id(), nowSeconds, t.downloadRate(), t.uploadRate());
        }
        if (recent.size() != present.size()) recent.keySet().retainAll(present);
        followed.retainAll(present);
    }

    /** The session's rates over time. */
    public SpeedHistory history() {
        return history;
    }

    /**
     * Any thread. A torrent's full history from now, started from the short one every torrent
     * keeps, so its graph has the last two minutes at once. Kept while it is among the {@link
     * FollowedHistories#KEPT} followed last, and the torrent is there.
     */
    public void follow(String id) {
        followed.follow(id, () -> {
            SpeedHistory r = recent.get(id);
            return r == null ? new SpeedHistory() : r.widened();
        });
    }

    /** A followed torrent's history; null for one never followed, followed too long ago, or gone. */
    public @Nullable SpeedHistory followed(String id) {
        return followed.get(id);
    }

    // ---- inputs ---------------------------------------------------------------------------------

    /** What an input is handed to once an engine is up: a window's dialog, or {@link #addWithoutAsking}. */
    public void setInputHandler(Consumer<String> handler) {
        this.inputs = handler;
    }

    /**
     * Any thread. A {@code .torrent} path, a URL or a {@code magnet:} link from outside (the
     * command line, another instance, a watch, a drop): handed on at once while an engine is up,
     * held until one is otherwise.
     */
    public void input(String text) {
        synchronized (queuedInputs) {
            if (running == null) {
                queuedInputs.add(text);
                return;
            }
        }
        inputs.accept(text);
    }

    /** The engine-start thread, after the owner heard it is ready: what waited, in order. */
    private void flushInputs() {
        List<String> waiting;
        synchronized (queuedInputs) {
            waiting = List.copyOf(queuedInputs);
            queuedInputs.clear();
        }
        waiting.forEach(inputs);
    }

    /**
     * An input as an add's source: a magnet as it is, a {@code .torrent} read from disk or fetched
     * from its URL, an updatable address looked up in the DHT for its current version (a magnet,
     * followed once added). A link that is not a torrent is {@link Inputs#isDirectLink}'s, not this.
     */
    public AddRequest.Source resolve(String input) throws EngineException, IOException {
        String text = input.trim();
        java.util.Optional<MutableSource> updatable = MutableSource.parse(text);
        if (updatable.isPresent()) return resolveUpdatable(updatable.get());
        return switch (Inputs.classify(text)) {
            case MAGNET -> new AddRequest.Magnet(text);
            case FILE -> {
                Path file = Path.of(text);
                if (!Files.isRegularFile(file)) throw new EngineException(tr("status.noSuchFile", text));
                yield new AddRequest.TorrentFile(com.torrenta.engine.TorrentBytes.read(file), text);
            }
            case URL -> new AddRequest.TorrentFile(new TorrentFetch().fetch(URI.create(text)), text);
        };
    }

    /**
     * A source as an add takes it: an updatable address that came as a magnet (a watch folder's
     * {@code .magnet} line, an RSS article's link) looked up for its current version, as {@link
     * #resolve(String)} does for typed input; any other source as it is. Blocks for the lookup.
     */
    public AddRequest.Source resolve(AddRequest.Source source) throws EngineException, IOException {
        if (source instanceof AddRequest.Magnet m) {
            java.util.Optional<MutableSource> updatable =
                    MutableSource.parse(m.uri().trim());
            if (updatable.isPresent()) return resolveUpdatable(updatable.get());
        }
        return source;
    }

    // ---- updatable torrents (BEP 46) -------------------------------------------------------------

    /** How long a DHT lookup of an updatable address is given. */
    static final java.time.Duration LOOKUP = java.time.Duration.ofSeconds(30);

    /** The follower's first look after a start, and how often it looks whether one is due. */
    static final long FOLLOW_FIRST_MINUTES = 2;

    static final long FOLLOW_TICK_MINUTES = 10;

    /** Torrents being added from an updatable address, by the info-hash named: followed once added. */
    private final Map<String, Following> pendingFollowing = new ConcurrentHashMap<>();

    /** When each followed torrent was last looked up, this run; due again after {@code follow.hours}. */
    private final Map<String, Long> lastLooked = new ConcurrentHashMap<>();

    /** One look at a time: a slow DHT must not pile them up. */
    private final java.util.concurrent.atomic.AtomicBoolean looking = new java.util.concurrent.atomic.AtomicBoolean();

    /** The address looked up: its current version as a magnet, to be followed once it is added. */
    private AddRequest.Source resolveUpdatable(MutableSource source) throws EngineException, IOException {
        Engine e = running;
        if (e == null) throw new EngineException(tr("status.engineNotRunning"));
        if (!e.capabilities().has(Engine.Capability.MUTABLE)) throw new EngineException(tr("engine.error.noMutable"));
        java.util.Optional<Engine.MutableItem> found;
        try {
            found = e.lookupMutable(source, LOOKUP);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex.getMessage(), ex);
        }
        java.util.Optional<String> infoHash = found.flatMap(i -> MutableSource.infoHash(i.value()));
        if (infoHash.isEmpty()) throw new EngineException(tr("follow.notFound"));
        pendingFollowing.put(
                infoHash.get(), new Following(source.uri(), found.get().seq(), ""));
        return new AddRequest.Magnet(MutableSource.magnetOf(infoHash.get()));
    }

    /**
     * Any thread. A torrent just added that came from an updatable address is followed from it
     * from now on; any other is left alone. Every add calls it: the dialog's, the screened one.
     */
    public void attachFollowing(Engine e, Torrent added) {
        if (pendingFollowing.isEmpty()) return;
        String named = pendingFollowing.keySet().stream()
                .filter(h -> names(e, added.id(), h))
                .findFirst()
                .orElse(null);
        Following f = named == null ? null : pendingFollowing.remove(named);
        if (f == null) return;
        try {
            e.setFollowing(added.id(), f);
            tellEvent(EngineEvent.info(added.id(), added.name(), tr("follow.event.following", added.name())));
        } catch (EngineException ex) {
            tellProblem(EngineEvent.error(added.id(), added.name(), ex.getMessage()));
        }
    }

    /**
     * Whether torrent {@code id} is the one {@code infoHash} names: by its id, else by either of
     * its full hashes (a hybrid named by its v1 hash has the v2 one's id once its metadata is in).
     */
    private static boolean names(Engine e, String id, String infoHash) {
        if (FollowRules.idOf(infoHash).equals(id)) return true;
        try {
            com.torrenta.engine.TorrentDetail.General g =
                    e.detail(id, com.torrenta.engine.TorrentDetail.Part.NONE).general();
            return infoHash.equalsIgnoreCase(g.infoHashV1()) || infoHash.equalsIgnoreCase(g.infoHashV2());
        } catch (EngineException | RuntimeException ex) {
            return false;
        }
    }

    /**
     * A virtual thread, every ten minutes: each followed torrent not looked up for {@code
     * follow.hours} is, and a newer version is added ({@link FollowRules}); 0 hours looks never.
     */
    void lookForVersions() {
        Engine e = engine;
        int hours = settings.followHours();
        if (e == null || hours <= 0 || !e.capabilities().has(Engine.Capability.MUTABLE)) return;
        if (!looking.compareAndSet(false, true)) return;
        try {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Following> entry : e.followings().entrySet()) {
                String id = entry.getKey();
                Long last = lastLooked.get(id);
                if (last != null && now - last < TimeUnit.HOURS.toMillis(hours)) continue;
                lastLooked.put(id, now);
                lookFor(e, id, entry.getValue());
            }
        } finally {
            looking.set(false);
        }
    }

    /** One followed torrent looked up now, its newer version added if there is one. */
    void lookFor(Engine e, String id, Following f) {
        java.util.Optional<MutableSource> source = MutableSource.parse(f.source());
        if (source.isEmpty()) return;
        try {
            java.util.Optional<FollowRules.Step> step = FollowRules.step(id, f, e.lookupMutable(source.get(), LOOKUP));
            if (step.isEmpty()) return;
            if (!step.get().adds() || names(e, id, step.get().infoHash())) {
                e.setFollowing(id, new Following(f.source(), step.get().seq(), f.replaces()));
                return;
            }
            addVersion(e, id, f, step.get());
        } catch (EngineException ex) {
            LOG.log(Level.INFO, "Looking for a newer version of " + id + ": " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * The newer version added where the old one is, filed as it is, following the address in its
     * place. Its file list is fetched first when the engine can, so the add goes through the
     * dedup: the files that did not change are found on disk and linked, not downloaded.
     */
    private void addVersion(Engine e, String oldId, Following f, FollowRules.Step step)
            throws EngineException, InterruptedException {
        Torrent old = e.torrents().stream()
                .filter(t -> t.id().equals(oldId))
                .findFirst()
                .orElse(null);
        if (old == null) return;
        AddRequest.Source source = new AddRequest.Magnet(MutableSource.magnetOf(step.infoHash()));
        Engine.SwarmProbe probe = null;
        if (e.capabilities().has(Engine.Capability.METADATA_FETCH)) {
            try {
                probe = e.probe(source, false);
                byte[] torrent = probe.torrent().get(10, TimeUnit.MINUTES);
                source = new AddRequest.TorrentFile(torrent, MutableSource.magnetOf(step.infoHash()));
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
                // No file list in time: added as the magnet, its files fetched as any magnet's.
            }
        }
        AddRequest request = new AddRequest(
                source,
                Path.of(old.savePath()),
                false,
                false,
                false,
                AddRequest.StopCondition.NONE,
                Map.of(),
                new TorrentLabels(old.category(), old.tags(), "", new Following(f.source(), step.seq(), oldId)));
        Torrent added;
        try {
            added = add(e, request);
        } finally {
            if (probe != null) probe.cancel();
        }
        e.setFollowing(oldId, null);
        lastLooked.put(added.id(), System.currentTimeMillis());
        EngineEvent event = EngineEvent.of(
                EngineEvent.Kind.UPDATED,
                EngineEvent.Level.INFO,
                added.id(),
                added.name(),
                tr("follow.event.updated", old.name(), step.seq()));
        Automation a = automation;
        if (a != null) a.handle(event, added);
        tellEvent(event);
    }

    /**
     * Poll thread, every thirty seconds: a new version complete lets go of the one it replaces,
     * removed from the list (its files kept: the new one may share them) when {@code
     * follow.removeOld} says so, else kept, no longer followed either way.
     */
    void letGoOfOldVersions() {
        Engine e = engine;
        if (e == null) return;
        try {
            Map<String, Following> followed = e.followings();
            if (followed.values().stream().allMatch(f -> f.replaces().isEmpty())) return;
            List<Torrent> torrents = e.torrents();
            for (Map.Entry<String, Following> entry : followed.entrySet()) {
                Following f = entry.getValue();
                if (f.replaces().isEmpty()) continue;
                Torrent newer = torrents.stream()
                        .filter(t -> t.id().equals(entry.getKey()))
                        .findFirst()
                        .orElse(null);
                if (newer == null || !FollowRules.replaced(newer)) continue;
                Torrent old = torrents.stream()
                        .filter(t -> t.id().equals(f.replaces()))
                        .findFirst()
                        .orElse(null);
                e.setFollowing(newer.id(), f.withReplaces(""));
                if (old == null) continue;
                if (settings.followRemoveOld()) {
                    e.remove(old.id(), false);
                    tellEvent(EngineEvent.info(newer.id(), newer.name(), tr("follow.event.removedOld", old.name())));
                } else {
                    tellEvent(EngineEvent.info(newer.id(), newer.name(), tr("follow.event.keptOld", old.name())));
                }
            }
        } catch (EngineException | RuntimeException ex) {
            LOG.log(Level.WARNING, "Letting go of an older version", ex);
        }
    }

    // ---- publishing updatable torrents (BEP 46) ----------------------------------------------------

    /** How long a put is given: libtorrent looks the address up before it stores. */
    static final java.time.Duration PUT = java.time.Duration.ofSeconds(90);

    /** The first republish after a start, and then how often: items leave the DHT in about two hours. */
    static final long REPUBLISH_FIRST_MINUTES = 1;

    static final long REPUBLISH_MINUTES = 60;

    /** One publishing round at a time: two would read the same number and climb past each other. */
    private final Object publishing = new Object();

    private final java.util.concurrent.atomic.AtomicBoolean republishing =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * What a round did.
     *
     * @param publication as saved after it
     * @param nodes the DHT nodes the last put reached, -1 when nothing had to be put
     * @param reached whether followers will take it: the number is above any they had seen
     */
    public record Published(Publication publication, int nodes, boolean reached) {}

    /** What this machine publishes, by name. */
    public List<Publication> publications() {
        return keys.list();
    }

    /** The publication whose current version is torrent {@code id}. */
    public java.util.Optional<Publication> publicationOf(String id) {
        return keys.ofTorrent(id);
    }

    /** Why {@code name} cannot name a new publication, or empty. */
    public String publicationProblem(String name) {
        return keys.problem(name);
    }

    /** Where the keys are, for the dialog's warning. */
    public Path keysDir() {
        return keys.dir();
    }

    /**
     * Any thread but a toolkit's, and blocking: a new key pair under {@code name}, saved before
     * anything is put, and the torrent just made published as its first version.
     */
    public Published publish(Engine e, String name, CreatedTorrent made) throws EngineException, IOException {
        String why = keys.problem(name);
        if (!why.isEmpty()) throw new EngineException(why);
        if (!e.capabilities().has(Engine.Capability.MUTABLE)) throw new EngineException(tr("engine.error.noMutable"));
        Publication p = new Publication(
                name.trim(),
                e.newMutableKey(),
                new byte[0],
                PublishRules.infoHashOf(made.v1(), made.v2()),
                0,
                idOf(made));
        keys.save(p);
        return announced(putVersion(e, p));
    }

    /** Any thread but a toolkit's, and blocking: the torrent just made as {@code name}'s next version. */
    public Published newVersion(Engine e, String name, CreatedTorrent made) throws EngineException, IOException {
        Publication p = keys.load(name).orElseThrow(() -> new EngineException(tr("publish.problem.noKey", name)));
        p = p.withVersion(PublishRules.infoHashOf(made.v1(), made.v2()), idOf(made));
        keys.save(p);
        return announced(putVersion(e, p));
    }

    private static String idOf(CreatedTorrent made) {
        return made.seeding().map(Torrent::id).orElse(made.id());
    }

    private Published announced(Published done) {
        Publication p = done.publication();
        String torrent = p.torrentId();
        if (done.reached()) {
            tellEvent(EngineEvent.info(torrent, p.name(), tr("publish.event.published", p.name(), p.seq(), p.uri())));
        } else {
            tellReport(EngineEvent.warning(torrent, p.name(), tr("publish.event.notYet", p.name())));
        }
        return done;
    }

    /**
     * The publication's current version put in the DHT, as many times as it takes to go above the
     * recorded number ({@link PublishRules}), the record saved after each put. A put no node took
     * ends the round: the next one would find nothing either.
     */
    Published putVersion(Engine e, Publication p) throws EngineException, IOException {
        synchronized (publishing) {
            try {
                int needed = PublishRules.putsNeeded(p, e.lookupMutable(p.source(), LOOKUP));
                long before = p.seq();
                int nodes = -1;
                for (int i = 0; i < needed; i++) {
                    Engine.MutablePut put = e.putMutable(p.key(), p.salt(), PublishRules.item(p), PUT);
                    nodes = put.nodes();
                    p = p.published(put.seq());
                    keys.save(p);
                    if (put.nodes() == 0 || put.seq() > before) break;
                }
                return new Published(p, nodes, needed == 0 || (p.seq() > before && nodes != 0));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new EngineException(ex.getMessage(), ex);
            }
        }
    }

    /**
     * A virtual thread, hourly: each publication looked up, and put again when the DHT no longer
     * holds its current version at its number. Quiet unless it had to climb or could not.
     */
    void republish() {
        Engine e = engine;
        if (e == null || !e.capabilities().has(Engine.Capability.MUTABLE)) return;
        if (!republishing.compareAndSet(false, true)) return;
        try {
            for (Publication p : keys.list()) {
                if (p.infoHash().isEmpty()) continue;
                try {
                    Published done = putVersion(e, p);
                    if (!done.reached()) {
                        tellReport(EngineEvent.warning(p.torrentId(), p.name(), tr("publish.event.notYet", p.name())));
                    } else if (done.nodes() >= 0) {
                        LOG.log(
                                Level.FINE,
                                "Republished " + p.name() + " as "
                                        + done.publication().seq());
                    }
                } catch (EngineException | IOException ex) {
                    LOG.log(Level.INFO, "Republishing " + p.name() + ": " + ex.getMessage());
                }
            }
        } finally {
            republishing.set(false);
        }
    }

    /**
     * Any thread but a toolkit's. An input added as "add without asking" adds it: with the
     * defaults, through the content check; a link that is not a torrent goes to curl.
     */
    public Torrent addWithoutAsking(String input) throws EngineException, IOException {
        Engine e = running;
        if (e == null) throw new EngineException(tr("status.engineNotRunning"));
        String text = input.trim();
        if (Inputs.isDirectLink(text)) return e.addLink(LinkRequest.of(text));
        return add(e, addDefaults().withoutAsking(resolve(text)));
    }
}
