package com.torrenta.rss;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.jspecify.annotations.Nullable;

/**
 * The reader's files under {@code rss/} in the config folder: {@code feeds.json}, the feed list,
 * {@code articles/<feedId>.json}, one per feed, with the articles (read and downloaded flags
 * included), the last answer's validators, the time of the last refresh and its error,
 * {@code fetched/<feedId>.json}, those refresh facts alone when a fetch changed nothing else, and
 * {@code rules.json}, the auto-download rules with what they remember. Machine data, this
 * machine's, never synced: another machine has read other articles and downloaded other episodes.
 *
 * <p>Written whole and atomically on every change, as the other stores are; a feed keeps at most
 * {@link #MAX_ARTICLES}, the oldest dropped. A refresh that brings nothing new (a 304, an error)
 * writes only the small facts file ({@link #setFacts}), not the five hundred articles again; when
 * one is there it is newer than the articles file's own facts, and a store from before it had none.
 * Synchronized: fetches write from their own threads
 * while the window reads on the FX thread.
 */
public final class RssStore {
    private static final Logger LOG = Logger.getLogger(RssStore.class.getName());

    public static final String DIR = "rss";
    public static final String FEEDS_FILE = "feeds.json";
    public static final String ARTICLES_DIR = "articles";
    public static final String FETCHED_DIR = "fetched";
    public static final String RULES_FILE = "rules.json";
    public static final int MAX_ARTICLES = 500;

    /**
     * The schema of the feeds and rules lists and of a feed's articles file (SET-09): 1 added the
     * version, around the same list, and as a field of the articles object.
     */
    public static final int SCHEMA_VERSION = 1;

    static final List<java.util.function.UnaryOperator<String>> MIGRATIONS =
            List.of(com.torrenta.store.ConfigSchema.ADDED_A_FIELD);

    private final Path dir;
    private final List<Feed> feeds = new ArrayList<>();
    private final Map<String, FeedState> states = new LinkedHashMap<>();
    private final List<Rule> rules = new ArrayList<>();

    public RssStore(Path configDir) {
        this.dir = configDir.resolve(DIR);
    }

    /** A feed's file a newer Torrenta wrote is kept beside itself before it is written over (SET-10). */
    private static void keepIfNewer(Path file, Exception e) {
        if (e instanceof com.torrenta.store.ConfigSchema.NewerThanThisBuild newer)
            com.torrenta.store.ConfigSchema.keepNewer(file, newer.version());
    }

    /** Reads the feed list, every feed's articles and the rules; missing is empty, unreadable is empty and a log line. */
    public synchronized void load() {
        feeds.clear();
        states.clear();
        rules.clear();
        Path rulesFile = dir.resolve(RULES_FILE);
        if (Files.isRegularFile(rulesFile)) {
            try {
                rules.addAll(parseRules(com.torrenta.store.ConfigSchema.readList(rulesFile, MIGRATIONS)));
            } catch (IOException | RuntimeException e) {
                com.torrenta.store.ConfigBackup.keepCorrupt(rulesFile, e);
                LOG.log(Level.WARNING, "Could not read " + rulesFile + "; no rules", e);
                rules.clear();
            }
        }
        Path file = dir.resolve(FEEDS_FILE);
        if (Files.isRegularFile(file)) {
            try {
                feeds.addAll(parseFeeds(com.torrenta.store.ConfigSchema.readList(file, MIGRATIONS)));
            } catch (IOException | RuntimeException e) {
                com.torrenta.store.ConfigBackup.keepCorrupt(file, e);
                LOG.log(Level.WARNING, "Could not read " + file + "; no feeds", e);
                feeds.clear();
            }
        }
        for (Feed feed : feeds) {
            Path articles = articlesFile(feed.id());
            FeedState state = null;
            if (Files.isRegularFile(articles)) {
                try {
                    state = parseState(Files.readString(articles), feed.id()).capped(MAX_ARTICLES);
                } catch (IOException | RuntimeException e) {
                    keepIfNewer(articles, e);
                    LOG.log(Level.WARNING, "Could not read " + articles + "; the feed starts empty", e);
                }
            }
            Path facts = factsFile(feed.id());
            if (Files.isRegularFile(facts)) {
                try {
                    state = withFacts(
                            state == null ? FeedState.EMPTY : state, parseState(Files.readString(facts), feed.id()));
                } catch (IOException | RuntimeException e) {
                    keepIfNewer(facts, e);
                    LOG.log(Level.WARNING, "Could not read " + facts + "; the articles file's facts stand", e);
                }
            }
            if (state != null) states.put(feed.id(), state);
        }
    }

    /** Every feed, in the file's order. */
    public synchronized List<Feed> feeds() {
        return List.copyOf(feeds);
    }

    public synchronized @Nullable Feed feed(String id) {
        for (Feed f : feeds) if (f.id().equals(id)) return f;
        return null;
    }

    /** Replaces the list and writes it at once; the articles of a feed no longer listed are deleted. */
    public synchronized void setFeeds(List<Feed> list) throws IOException {
        List<String> gone = new ArrayList<>();
        for (Feed f : feeds) {
            if (list.stream().noneMatch(n -> n.id().equals(f.id()))) gone.add(f.id());
        }
        feeds.clear();
        feeds.addAll(list);
        write(dir.resolve(FEEDS_FILE), com.torrenta.store.ConfigSchema.wrapList(SCHEMA_VERSION, formatFeeds(feeds)));
        for (String id : gone) {
            states.remove(id);
            Files.deleteIfExists(articlesFile(id));
            Files.deleteIfExists(factsFile(id));
        }
    }

    /** The feed's articles and refresh facts; {@link FeedState#EMPTY} for a feed never fetched. */
    public synchronized FeedState state(String feedId) {
        return states.getOrDefault(feedId, FeedState.EMPTY);
    }

    /** Keeps and writes the state, capped to {@link #MAX_ARTICLES}; returns what was kept. */
    public synchronized FeedState setState(String feedId, FeedState state) throws IOException {
        FeedState kept = keepState(feedId, state);
        writeState(feedId);
        return kept;
    }

    /** Keeps the state in memory alone, capped; {@link #writeState} puts it on disk. */
    public synchronized FeedState keepState(String feedId, FeedState state) {
        FeedState kept = state.capped(MAX_ARTICLES);
        states.put(feedId, kept);
        return kept;
    }

    /** Writes the state kept for the feed, as {@link #setState} does. */
    public synchronized void writeState(String feedId) throws IOException {
        write(articlesFile(feedId), formatState(state(feedId)));
        // The articles file has the facts now; an older facts file must not override them on load.
        Files.deleteIfExists(factsFile(feedId));
    }

    /**
     * Keeps {@code facts}' validators, refresh time and error with the articles already held, and
     * writes those alone: what a refresh that brought nothing new changes. Returns what was kept.
     */
    public synchronized FeedState setFacts(String feedId, FeedState facts) throws IOException {
        FeedState kept = withFacts(state(feedId), facts);
        states.put(feedId, kept);
        write(factsFile(feedId), formatState(kept.withArticles(List.of())));
        return kept;
    }

    /** {@code state}'s articles with {@code facts}' validators, refresh time and error. */
    static FeedState withFacts(FeedState state, FeedState facts) {
        return new FeedState(
                facts.etag(), facts.lastModified(), facts.refreshedEpochMs(), facts.error(), state.articles());
    }

    /** Every rule, in the file's order. */
    public synchronized List<Rule> rules() {
        return List.copyOf(rules);
    }

    /** Replaces the rules and writes them at once. */
    public synchronized void setRules(List<Rule> list) throws IOException {
        rules.clear();
        rules.addAll(list);
        write(dir.resolve(RULES_FILE), com.torrenta.store.ConfigSchema.wrapList(SCHEMA_VERSION, formatRules(rules)));
    }

    private Path articlesFile(String feedId) {
        return dir.resolve(ARTICLES_DIR).resolve(feedId + ".json");
    }

    /** The articles file's shape with no articles: {@link #parseState} reads it as it is. */
    private Path factsFile(String feedId) {
        return dir.resolve(FETCHED_DIR).resolve(feedId + ".json");
    }

    /** Written beside the file and moved into place, so a crash mid-write never truncates it. */
    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".part");
        try {
            Files.writeString(tmp, text);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ---- the formats, pure ----------------------------------------------------------------------

    /** One feed as the file holds it. */
    record FeedEntry(
            @Nullable String id,
            @Nullable String url,
            @Nullable String name,
            @Nullable Integer refreshMinutes) {}

    /** {@code [{"id":"…","url":"…","name":"…","refreshMinutes":0}, …]}. */
    public static String formatFeeds(Collection<Feed> list) {
        return com.torrenta.store.ConfigJson.list(list.stream()
                .map(f -> new FeedEntry(f.id(), f.url(), f.name(), f.refreshMinutes()))
                .toList());
    }

    /** The inverse; a feed without an id or a URL is skipped; anything unreadable throws. */
    public static List<Feed> parseFeeds(String text) throws IOException {
        List<Feed> out = new ArrayList<>();
        for (FeedEntry e : com.torrenta.store.ConfigJson.items(text == null ? "" : text, FeedEntry.class, "feeds")) {
            String id = e.id() == null ? "" : e.id();
            String url = e.url() == null ? "" : e.url();
            if (!id.isBlank() && !url.isBlank())
                out.add(new Feed(
                        id,
                        url,
                        e.name() == null ? "" : e.name(),
                        e.refreshMinutes() == null ? 0 : e.refreshMinutes()));
        }
        return out;
    }

    /** A feed's state as its articles file holds it; the articles are read one at a time. */
    record StateFile(
            int schema,
            @Nullable String etag,
            @Nullable String lastModified,
            @Nullable Long refreshedEpochMs,
            @Nullable String error,
            com.fasterxml.jackson.databind.@Nullable JsonNode articles) {}

    /** One article; {@code published} is absent when unknown, {@code downloaded} when false. */
    record ArticleEntry(
            @Nullable String guid,
            @Nullable String title,
            @Nullable String link,
            @Nullable String torrent,
            @Nullable String published,
            @Nullable String description,
            @Nullable Boolean read,
            @Nullable Boolean downloaded) {

        static ArticleEntry of(Article a) {
            Instant published = a.published();
            return new ArticleEntry(
                    a.guid(),
                    a.title(),
                    a.link(),
                    a.torrentLink(),
                    published == null ? null : published.toString(),
                    a.description(),
                    a.read(),
                    a.downloaded() ? true : null);
        }
    }

    /**
     * {@code {"schema":1,"etag":"…","lastModified":"…","refreshedEpochMs":…,"error":"…","articles":[…]}}
     * on one line, as small as a feed's hundreds of articles should be: guid, title, link, torrent,
     * published (ISO, absent when unknown), description, read.
     */
    public static String formatState(FeedState state) {
        com.fasterxml.jackson.databind.JsonNode articles = com.torrenta.store.ConfigJson.MAPPER.valueToTree(
                state.articles().stream().map(ArticleEntry::of).toList());
        return new String(
                        com.torrenta.store.ConfigJson.bytes(new StateFile(
                                SCHEMA_VERSION,
                                state.etag(),
                                state.lastModified(),
                                state.refreshedEpochMs(),
                                state.error(),
                                articles)),
                        java.nio.charset.StandardCharsets.UTF_8)
                + "\n";
    }

    /** The inverse; an article with neither guid nor title nor link is skipped; unreadable throws. */
    public static FeedState parseState(String text, String feedId) throws IOException {
        StateFile read = com.torrenta.store.ConfigJson.object(
                text == null ? "" : text, StateFile.class, "feed's articles", SCHEMA_VERSION);
        List<Article> articles = new ArrayList<>();
        for (ArticleEntry e : com.torrenta.store.ConfigJson.items(read.articles(), ArticleEntry.class, "articles")) {
            String guid = e.guid() == null ? "" : e.guid();
            String title = e.title() == null ? "" : e.title();
            String link = e.link() == null ? "" : e.link();
            if (guid.isBlank() && title.isBlank() && link.isBlank()) continue;
            articles.add(new Article(
                    feedId,
                    guid,
                    title,
                    link,
                    e.torrent() == null ? "" : e.torrent(),
                    e.published() == null ? null : FeedParser.parseDate(e.published()),
                    e.description() == null ? "" : e.description(),
                    Boolean.TRUE.equals(e.read()),
                    Boolean.TRUE.equals(e.downloaded())));
        }
        return new FeedState(
                read.etag() == null ? "" : read.etag(),
                read.lastModified() == null ? "" : read.lastModified(),
                read.refreshedEpochMs() == null ? 0 : read.refreshedEpochMs(),
                read.error() == null ? "" : read.error(),
                articles);
    }

    /** One rule as the file holds it; {@code lastMatch} is absent when the rule never matched. */
    record RuleEntry(
            @Nullable String name,
            @Nullable Boolean enabled,
            @Nullable String mustContain,
            @Nullable String mustNotContain,
            @Nullable Boolean useRegex,
            @Nullable String episodeFilter,
            @Nullable Boolean smartEpisodeFilter,
            @Nullable List<String> feeds,
            @Nullable Integer ignoreDays,
            @Nullable String addPaused,
            @Nullable String category,
            @Nullable String savePath,
            @Nullable String lastMatch,
            @Nullable List<String> previouslyMatched) {

        static RuleEntry of(Rule r) {
            Instant last = r.lastMatch();
            return new RuleEntry(
                    r.name(),
                    r.enabled(),
                    r.mustContain(),
                    r.mustNotContain(),
                    r.useRegex(),
                    r.episodeFilter(),
                    r.smartEpisodeFilter(),
                    r.feeds(),
                    r.ignoreDays(),
                    r.addPaused().fileWord(),
                    r.category(),
                    r.savePath(),
                    last == null ? null : last.toString(),
                    r.previouslyMatched());
        }

        Rule rule() {
            return new Rule(
                    text(name),
                    !Boolean.FALSE.equals(enabled),
                    text(mustContain),
                    text(mustNotContain),
                    Boolean.TRUE.equals(useRegex),
                    text(episodeFilter),
                    Boolean.TRUE.equals(smartEpisodeFilter),
                    strings(feeds),
                    ignoreDays == null ? 0 : ignoreDays,
                    addPaused == null ? Rule.AddPaused.DEFAULT : Rule.AddPaused.parse(addPaused),
                    text(category),
                    text(savePath),
                    lastMatch == null ? null : FeedParser.parseDate(lastMatch),
                    strings(previouslyMatched));
        }

        private static String text(@Nullable String value) {
            return value == null ? "" : value;
        }

        private static List<String> strings(@Nullable List<String> values) {
            List<String> out = new ArrayList<>();
            if (values != null) for (String v : values) if (v != null) out.add(v);
            return out;
        }
    }

    /**
     * {@code [{"name":"…","enabled":true,"mustContain":"…","mustNotContain":"…","useRegex":false,
     * "episodeFilter":"…","smartEpisodeFilter":false,"feeds":[…],"ignoreDays":0,"addPaused":"default",
     * "category":"…","savePath":"…","lastMatch":"…","previouslyMatched":[…]}, …]}; {@code lastMatch}
     * is absent when the rule never matched.
     */
    public static String formatRules(Collection<Rule> list) {
        return com.torrenta.store.ConfigJson.list(
                list.stream().map(RuleEntry::of).toList());
    }

    /** The inverse; a rule without a name is skipped, as is a second with the same name; unreadable throws. */
    public static List<Rule> parseRules(String text) throws IOException {
        List<Rule> out = new ArrayList<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (RuleEntry e : com.torrenta.store.ConfigJson.items(text == null ? "" : text, RuleEntry.class, "rules")) {
            Rule r = e.rule();
            if (!r.name().isEmpty() && names.add(r.name())) out.add(r);
        }
        return out;
    }
}
