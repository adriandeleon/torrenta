package com.torrenta.engine.direct;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;

import com.torrenta.engine.TorrentLabels;
import com.torrenta.store.ConfigJson;
import org.jspecify.annotations.Nullable;

/**
 * One download from a link, as it is kept between runs: what to fetch, where it goes, how far it
 * got. What is happening right now (the process, the rate) is {@link DirectDownloads}'s.
 *
 * @param id {@code url-} and the link's SHA-1, so it never looks like an info-hash and adding a
 *     link twice is the same download
 * @param file the file's name in {@code savePath}; while incomplete it is there with {@link
 *     #PART} after it
 * @param ownName the name a person gave it in the list, or empty; the file keeps its own
 * @param added epoch seconds
 * @param completed epoch seconds, 0 until it has finished
 * @param size the whole file in bytes, -1 until the server says
 * @param paused stopped by a person
 * @param error why it stopped by itself, or empty
 * @param tags sorted, as {@link TorrentLabels} keeps them
 * @param rateLimit bytes per second, 0 for none
 * @param named {@code file} is the name a person chose when adding it, so the server's name for
 *     the file does not replace it at the end
 */
public record DirectDownload(
        String id,
        String url,
        String file,
        String ownName,
        String savePath,
        long added,
        long completed,
        long size,
        boolean paused,
        String error,
        String category,
        List<String> tags,
        long rateLimit,
        boolean named) {

    /** The suffix an incomplete file carries, as the engine's own {@code .part} files do. */
    public static final String PART = ".part";

    static final String PREFIX = "url-";

    public DirectDownload {
        ownName = ownName == null ? "" : ownName.strip();
        error = error == null ? "" : error;
        category = category == null ? "" : category;
        tags = tags == null ? List.of() : List.copyOf(tags);
        rateLimit = Math.max(0, rateLimit);
    }

    /** A new download of {@code url}, not started. */
    public static DirectDownload of(String url, String file, String savePath, long now) {
        return new DirectDownload(idOf(url), url, file, "", savePath, now, 0, -1, false, "", "", List.of(), 0, false);
    }

    public static String idOf(String url) {
        try {
            byte[] sha = MessageDigest.getInstance("SHA-1").digest(url.strip().getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(sha);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Whether an id in the list is a download from a link rather than a torrent. */
    public static boolean isId(String id) {
        return id != null && id.startsWith(PREFIX);
    }

    public String name() {
        return ownName.isEmpty() ? file : ownName;
    }

    public boolean finished() {
        return completed > 0;
    }

    /** The file's name on disk now: with {@link #PART} until it has finished. */
    public String onDisk() {
        return finished() ? file : file + PART;
    }

    public DirectDownload withFile(String f) {
        return new DirectDownload(
                id, url, f, ownName, savePath, added, completed, size, paused, error, category, tags, rateLimit, named);
    }

    public DirectDownload withOwnName(String n) {
        return new DirectDownload(
                id, url, file, n, savePath, added, completed, size, paused, error, category, tags, rateLimit, named);
    }

    public DirectDownload withSavePath(String p) {
        return new DirectDownload(
                id, url, file, ownName, p, added, completed, size, paused, error, category, tags, rateLimit, named);
    }

    public DirectDownload withCompleted(long at, long finalSize) {
        return new DirectDownload(
                id, url, file, ownName, savePath, added, at, finalSize, paused, "", category, tags, rateLimit, named);
    }

    public DirectDownload withSize(long s) {
        return new DirectDownload(
                id, url, file, ownName, savePath, added, completed, s, paused, error, category, tags, rateLimit, named);
    }

    public DirectDownload withPaused(boolean p) {
        return new DirectDownload(
                id,
                url,
                file,
                ownName,
                savePath,
                added,
                completed,
                size,
                p,
                p ? "" : error,
                category,
                tags,
                rateLimit,
                named);
    }

    public DirectDownload withError(String e) {
        return new DirectDownload(
                id, url, file, ownName, savePath, added, completed, size, paused, e, category, tags, rateLimit, named);
    }

    public DirectDownload withCategory(String c) {
        return new DirectDownload(
                id, url, file, ownName, savePath, added, completed, size, paused, error, c, tags, rateLimit, named);
    }

    public DirectDownload withTags(List<String> t) {
        return new DirectDownload(
                id, url, file, ownName, savePath, added, completed, size, paused, error, category, t, rateLimit, named);
    }

    /** The file's name as a person chose it: kept when the download finishes. */
    public DirectDownload withChosenName(String f) {
        return new DirectDownload(
                id, url, f, ownName, savePath, added, completed, size, paused, error, category, tags, rateLimit, true);
    }

    public DirectDownload withRateLimit(long limit) {
        return new DirectDownload(
                id, url, file, ownName, savePath, added, completed, size, paused, error, category, tags, limit, named);
    }

    // ---- the file, pure ---------------------------------------------------------------------------

    /** One download as {@code downloads.json} holds it; what is at its default is left out. */
    record Entry(
            @Nullable String url,
            @Nullable String file,
            @Nullable String name,
            @Nullable String savePath,
            @Nullable Long added,
            @Nullable Long completed,
            @Nullable Long size,
            @Nullable Boolean paused,
            @Nullable String error,
            @Nullable String category,
            @Nullable List<String> tags,
            @Nullable Long rateLimit,
            @Nullable Boolean named) {

        static Entry of(DirectDownload d) {
            return new Entry(
                    d.url,
                    d.file,
                    d.ownName.isEmpty() ? null : d.ownName,
                    d.savePath,
                    d.added,
                    d.completed > 0 ? d.completed : null,
                    d.size,
                    d.paused ? true : null,
                    d.error.isEmpty() ? null : d.error,
                    d.category.isEmpty() ? null : d.category,
                    d.tags.isEmpty() ? null : d.tags,
                    d.rateLimit > 0 ? d.rateLimit : null,
                    d.named ? true : null);
        }
    }

    /** {@code downloads.json}: a list of {@link Entry}s, through {@link ConfigJson}. */
    public static String format(Collection<DirectDownload> downloads) {
        return ConfigJson.list(downloads.stream().map(Entry::of).toList());
    }

    /** The inverse. An entry with no link or no file is skipped; the id is the link's again. */
    public static List<DirectDownload> parse(String text) throws IOException {
        List<DirectDownload> out = new ArrayList<>();
        for (Entry e : ConfigJson.items(text == null ? "" : text, Entry.class, "downloads")) {
            String url = e.url() == null ? "" : e.url();
            String file = e.file() == null ? "" : e.file();
            if (url.isBlank() || file.isBlank()) continue;
            List<String> tags = new ArrayList<>();
            if (e.tags() != null) for (String t : e.tags()) if (t != null) tags.add(t);
            out.add(new DirectDownload(
                    idOf(url),
                    url,
                    DirectNames.safe(file),
                    e.name() == null ? "" : e.name(),
                    e.savePath() == null ? "" : e.savePath(),
                    e.added() == null ? 0 : e.added(),
                    e.completed() == null ? 0 : e.completed(),
                    e.size() == null ? -1 : e.size(),
                    Boolean.TRUE.equals(e.paused()),
                    e.error() == null ? "" : e.error(),
                    e.category() == null ? "" : e.category(),
                    TorrentLabels.normalizeTags(tags),
                    e.rateLimit() == null ? 0 : e.rateLimit(),
                    Boolean.TRUE.equals(e.named())));
        }
        return out;
    }
}
