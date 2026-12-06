package com.torrenta.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

import org.jspecify.annotations.Nullable;

/**
 * What a torrent is filed under: one category or none, and any number of tags; and the name it is
 * shown under when a person renamed it, which is Torrenta's alone (the files keep theirs).
 *
 * <p>Normalised on construction so two spellings of the same thing cannot coexist: names are
 * trimmed, tags are trimmed, split on commas (a tag never holds one; the dialogs and the Tags column
 * join with them), deduplicated and sorted without regard to case. Encoded as a small JSON document
 * for the {@code <hash>.labels} sidecar beside the torrent's resume data, which libtorrent's own
 * format has no room for.
 *
 * @param category the category's name, or empty for none
 * @param tags sorted, distinct, never blank
 * @param name the name it is shown under, or empty for the torrent's own
 * @param following where newer versions of it are looked for (BEP 46); null for a torrent that
 *     came from no updatable address
 */
public record TorrentLabels(
        String category,
        List<String> tags,
        String name,
        @Nullable Following following) {

    public static final TorrentLabels NONE = new TorrentLabels("", List.of(), "");

    public TorrentLabels {
        category = normalizeName(category);
        tags = normalizeTags(tags);
        name = normalizeName(name);
        if (following != null && following.source().isEmpty()) following = null;
    }

    /** Followed from nowhere. */
    public TorrentLabels(String category, List<String> tags, String name) {
        this(category, tags, name, null);
    }

    /** Filed under a category and tags, under the torrent's own name. */
    public TorrentLabels(String category, List<String> tags) {
        this(category, tags, "");
    }

    public boolean isEmpty() {
        return category.isEmpty() && tags.isEmpty() && name.isEmpty() && following == null;
    }

    public TorrentLabels withCategory(String category) {
        return new TorrentLabels(category, tags, name, following);
    }

    public TorrentLabels withTags(Collection<String> names) {
        return new TorrentLabels(category, names == null ? List.of() : List.copyOf(names), name, following);
    }

    /** Shown under {@code name}; empty goes back to the torrent's own. */
    public TorrentLabels withName(String name) {
        return new TorrentLabels(category, tags, name, following);
    }

    /** Followed from {@code f}; null for nowhere. */
    public TorrentLabels withFollowing(@Nullable Following f) {
        return new TorrentLabels(category, tags, name, f);
    }

    /** Trimmed; null is none. */
    public static String normalizeName(String name) {
        return name == null ? "" : name.trim();
    }

    /** Split on commas, trimmed, blanks dropped, distinct, sorted ignoring case. */
    public static List<String> normalizeTags(Collection<String> names) {
        if (names == null) return List.of();
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String name : names) {
            if (name == null) continue;
            for (String part : name.split(",")) {
                String tag = part.trim();
                if (!tag.isEmpty()) out.add(tag);
            }
        }
        return List.copyOf(out);
    }

    /** The sidecar's schema (SET-09): 1 added the {@code schema} field, which older readers skip. */
    public static final int SCHEMA_VERSION = 1;

    /** The sidecar as written: what is at its default is left out. */
    record LabelsFile(
            int schema,
            @Nullable String category,
            @Nullable List<com.fasterxml.jackson.databind.JsonNode> tags,
            @Nullable String name,
            @Nullable FollowingEntry following) {}

    /** {@link Following} as the sidecar holds it. */
    record FollowingEntry(
            @Nullable String source,
            @Nullable Long seq,
            @Nullable String replaces) {}

    /** {@code {"category":"…","tags":["…"]}}, with {@code "name":"…"} when it was renamed. */
    public byte[] encode() {
        Following f = following;
        List<com.fasterxml.jackson.databind.JsonNode> tagNodes = new ArrayList<>();
        for (String tag : tags) tagNodes.add(com.fasterxml.jackson.databind.node.TextNode.valueOf(tag));
        return com.torrenta.store.ConfigJson.bytes(new LabelsFile(
                SCHEMA_VERSION,
                category,
                tagNodes,
                name.isEmpty() ? null : name,
                f == null
                        ? null
                        : new FollowingEntry(f.source(), f.seq(), f.replaces().isEmpty() ? null : f.replaces())));
    }

    /** The inverse of {@link #encode()}; fields it does not know are skipped, a tag that is not text too. */
    public static TorrentLabels decode(byte[] bytes) throws IOException {
        LabelsFile read = com.torrenta.store.ConfigJson.object(
                new String(bytes, StandardCharsets.UTF_8), LabelsFile.class, "labels object", SCHEMA_VERSION);
        List<String> tags = new ArrayList<>();
        if (read.tags() != null)
            for (com.fasterxml.jackson.databind.JsonNode t : read.tags())
                if (t != null && t.isTextual()) tags.add(t.textValue());
        FollowingEntry f = read.following();
        Following following = f == null
                ? null
                : new Following(
                        f.source() == null ? "" : f.source(),
                        f.seq() == null ? 0 : f.seq(),
                        f.replaces() == null ? "" : f.replaces());
        return new TorrentLabels(
                read.category() == null ? "" : read.category(),
                tags,
                read.name() == null ? "" : read.name(),
                following);
    }
}
