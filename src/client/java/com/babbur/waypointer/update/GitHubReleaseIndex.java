package com.babbur.waypointer.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

final class GitHubReleaseIndex {

    private GitHubReleaseIndex() {
    }

    static Optional<AvailableUpdate> findUpdate(List<String> pages, String currentVersionText) {
        Releases releases = new Releases();
        for (String page : pages) releases.add(page);
        return releases.findUpdate(currentVersionText);
    }

    /** Stable releases gathered page by page; each page is parsed once. */
    static final class Releases {
        private final NavigableMap<StableVersion, Release> stable = new TreeMap<>();

        /** Adds one page of the release listing and returns how many entries it had. */
        int add(String page) {
            JsonArray entries = parseArray(page);
            collectStableReleases(entries, stable);
            return entries.size();
        }

        Optional<AvailableUpdate> findUpdate(String currentVersionText) {
            Optional<StableVersion> parsedCurrent = StableVersion.parse(currentVersionText);
            if (parsedCurrent.isEmpty()) return Optional.empty();
            StableVersion currentVersion = parsedCurrent.orElseThrow();
            Release currentRelease = stable.get(currentVersion);
            if (currentRelease == null) return Optional.empty();

            var latestEntry = stable.lastEntry();
            if (latestEntry.getKey().compareTo(currentVersion) <= 0) return Optional.empty();

            int versionsBehind = stable.tailMap(currentVersion, false).size();
            return Optional.of(new AvailableUpdate(
                    currentVersion.toString(),
                    currentRelease.publishedAt(),
                    latestEntry.getKey().toString(),
                    latestEntry.getValue().publishedAt(),
                    versionsBehind));
        }
    }

    static Optional<String> assetSha256(String releaseJson, String version, String fileName, long size) {
        JsonElement root = JsonParser.parseString(releaseJson);
        if (!root.isJsonObject()) return Optional.empty();
        JsonObject release = root.getAsJsonObject();
        if (booleanValue(release, "draft") || booleanValue(release, "prerelease")) return Optional.empty();
        if (!("v" + version).equals(stringValue(release, "tag_name"))) return Optional.empty();
        JsonElement assets = release.get("assets");
        if (assets == null || !assets.isJsonArray()) return Optional.empty();
        for (JsonElement element : assets.getAsJsonArray()) {
            if (!element.isJsonObject()) continue;
            JsonObject asset = element.getAsJsonObject();
            if (!fileName.equals(stringValue(asset, "name"))) continue;
            JsonElement assetSize = asset.get("size");
            if (assetSize == null || !assetSize.isJsonPrimitive()
                    || !assetSize.getAsJsonPrimitive().isNumber() || assetSize.getAsLong() != size) {
                return Optional.empty();
            }
            String digest = stringValue(asset, "digest");
            if (digest == null || !digest.matches("sha256:[0-9a-f]{64}")) return Optional.empty();
            return Optional.of(digest.substring("sha256:".length()));
        }
        return Optional.empty();
    }

    private static void collectStableReleases(
            JsonArray page, NavigableMap<StableVersion, Release> stableReleases) {
        for (JsonElement element : page) {
            if (!element.isJsonObject()) continue;
            JsonObject release = element.getAsJsonObject();
            if (booleanValue(release, "draft") || booleanValue(release, "prerelease")) continue;

            Optional<StableVersion> version = StableVersion.parse(stringValue(release, "tag_name"));
            Optional<Instant> publishedAt = instantValue(release, "published_at");
            if (version.isEmpty() || publishedAt.isEmpty()) continue;

            stableReleases.merge(
                    version.orElseThrow(),
                    new Release(publishedAt.orElseThrow()),
                    (first, second) -> first.publishedAt().isAfter(second.publishedAt())
                            ? first
                            : second);
        }
    }

    private static JsonArray parseArray(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonArray()) throw new IllegalArgumentException("GitHub release response is not an array");
        return root.getAsJsonArray();
    }

    private static boolean booleanValue(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    private static String stringValue(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    private static Optional<Instant> instantValue(JsonObject object, String key) {
        try {
            String value = stringValue(object, key);
            return value == null ? Optional.empty() : Optional.of(Instant.parse(value));
        } catch (DateTimeException ignored) {
            return Optional.empty();
        }
    }

    private record Release(Instant publishedAt) {
    }
}
