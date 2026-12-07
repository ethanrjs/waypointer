package com.babbur.waypointer.chat;

import com.babbur.waypointer.util.AsciiStreamCodec;
import com.babbur.waypointer.codec.CatalogShareLink;
import com.babbur.waypointer.codec.CjkBase16384;
import com.babbur.waypointer.codec.SharePreviewLimitException;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.codec.WaypointCodec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;

public final class CodecScanner {

    private static final int MIN_BODY = 3;
    private static final int MAX_MATCHES_PER_MESSAGE = 3;
    private static final int MAX_CODEC_CHARS = 256;
    private static final int MAX_SUFFIX_TRIMS = 3;
    /**
     * Waypoints a code in chat is unpacked to before it is offered: the scan runs on the client
     * thread for every chat line, and a code a few characters long can stand for fifty thousand.
     */
    static final int MAX_CHECKED_WAYPOINTS = 4_096;
    private static final int CLASSIFICATION_CACHE_ENTRIES = 128;
    private static final int CLASSIFICATION_CACHE_MAX_CHARS = MAX_CODEC_CHARS;
    private static final ClassificationCache CLASSIFICATION_CACHE =
            new ClassificationCache(CLASSIFICATION_CACHE_ENTRIES,
                    CLASSIFICATION_CACHE_MAX_CHARS, CodecScanner::classifyShare);

    private CodecScanner() {}

    /** {@code label} is the label a valid route code carries, empty when it has none. */
    public record Match(int start, int end, String text, boolean valid,
                        UniversalShareCodec.Type type, String label) {
        public Match {
            label = label == null ? "" : label;
        }

        public Match(int start, int end, String text) {
            this(start, end, text, true, UniversalShareCodec.Type.WAYPOINTS);
        }

        public Match(int start, int end, String text, boolean valid) {
            this(start, end, text, valid,
                    valid ? UniversalShareCodec.Type.WAYPOINTS : null);
        }

        public Match(int start, int end, String text, boolean valid, UniversalShareCodec.Type type) {
            this(start, end, text, valid, type, "");
        }

        public int length() { return end - start; }
    }

    /** What decoding a candidate told: its kind and label, kept so the code is decoded once. */
    record Classification(UniversalShareCodec.Type type, String label) {
        static final Classification INVALID = new Classification(null, "");

        Classification {
            label = label == null ? "" : label;
        }

        Classification(UniversalShareCodec.Type type) {
            this(type, "");
        }

        boolean valid() { return type != null; }
    }

    static final class ClassificationCache {
        private final int maxEntries;
        private final int maxPayloadChars;
        private final Function<String, Classification> loader;
        private final LinkedHashMap<String, Classification> entries =
                new LinkedHashMap<>(16, 0.75f, true);

        ClassificationCache(int maxEntries, int maxPayloadChars,
                            Function<String, Classification> loader) {
            if (maxEntries <= 0) {
                throw new IllegalArgumentException("cache capacity must be positive");
            }
            if (maxPayloadChars <= 0) {
                throw new IllegalArgumentException("cache key limit must be positive");
            }
            this.maxEntries = maxEntries;
            this.maxPayloadChars = maxPayloadChars;
            this.loader = loader;
        }

        synchronized Classification classify(String payload) {
            Classification cached = entries.get(payload);
            if (cached != null) return cached;

            Classification result = loader.apply(payload);
            if (payload.length() <= maxPayloadChars) {
                entries.put(payload, result);
                if (entries.size() > maxEntries) {
                    entries.remove(entries.keySet().iterator().next());
                }
            }
            return result;
        }

        synchronized int size() {
            return entries.size();
        }
    }

    public static List<Match> scan(String message) {
        List<Match> codes = scanClassified(message, CodecScanner::classifyShareCached);
        List<Match> links = scanCatalogLinks(message);
        if (links.isEmpty()) return codes;
        return merge(codes, links);
    }

    private static List<Match> scanCatalogLinks(String message) {
        if (message == null || message.isEmpty()) return List.of();
        List<Match> out = new ArrayList<>();
        Matcher matcher = CatalogShareLink.find(message);
        while (matcher.find() && out.size() < MAX_MATCHES_PER_MESSAGE) {
            if (!isAtLinkBoundary(message, matcher.start())) continue;
            out.add(new Match(matcher.start(), matcher.end(), matcher.group(), true,
                    UniversalShareCodec.Type.CATALOG));
        }
        return out;
    }

    private static boolean isAtLinkBoundary(String s, int i) {
        if (i == 0) return true;
        char prev = s.charAt(i - 1);
        return !Character.isLetterOrDigit(prev) && prev != '/' && prev != '.';
    }

    private static List<Match> merge(List<Match> first, List<Match> second) {
        List<Match> all = new ArrayList<>(first);
        all.addAll(second);
        all.sort(Comparator.comparingInt(Match::start));
        List<Match> out = new ArrayList<>();
        int lastEnd = -1;
        for (Match match : all) {
            if (match.start() < lastEnd) continue;
            out.add(match);
            lastEnd = match.end();
            if (out.size() == MAX_MATCHES_PER_MESSAGE) break;
        }
        return out;
    }

    static List<Match> scan(String message, Predicate<String> validator) {
        return scanClassified(message, payload -> validator.test(payload)
                ? new Classification(UniversalShareCodec.Type.WAYPOINTS)
                : Classification.INVALID);
    }

    private static List<Match> scanClassified(
            String message, Function<String, Classification> classifier) {
        if (message == null || message.isEmpty()) return List.of();

        List<Match> out = new ArrayList<>();
        int i = 0;
        while (i < message.length() && out.size() < MAX_MATCHES_PER_MESSAGE) {
            if (!matchMagicAt(message, i) || !isAtWordBoundary(message, i)) { i++; continue; }

            int bodyStart = i + WaypointCodec.MAGIC.length();
            int bodyEnd = bodyStart;
            int candidateLimit = Math.min(message.length(), i + MAX_CODEC_CHARS);
            while (bodyEnd < candidateLimit && isCodecBodyChar(message.charAt(bodyEnd))) {
                bodyEnd++;
            }
            int greedyBodyEnd = bodyEnd;
            Classification classified = bodyEnd - bodyStart >= MIN_BODY
                    ? classifier.apply(message.substring(i, bodyEnd))
                    : Classification.INVALID;
            if (!classified.valid()) {
                for (int trims = 0;
                     trims < MAX_SUFFIX_TRIMS
                             && bodyEnd > bodyStart + MIN_BODY
                             && isClauseSuffixDelim(message.charAt(bodyEnd - 1));
                     trims++) {
                    bodyEnd--;
                    classified = classifier.apply(message.substring(i, bodyEnd));
                    if (classified.valid()) break;
                }
            }
            if (!classified.valid()) {

                bodyEnd = greedyBodyEnd;
            }
            int bodyLen = bodyEnd - bodyStart;
            if (bodyLen >= MIN_BODY) {
                out.add(new Match(i, bodyEnd, message.substring(i, bodyEnd),
                        classified.valid(), classified.type(), classified.label()));
                i = bodyEnd;
            } else {
                i += WaypointCodec.MAGIC.length();
            }
        }
        return out;
    }

    private static Classification classifyShare(String payload) {
        try {
            UniversalShareCodec.Decoded decoded =
                    UniversalShareCodec.decodeForPreview(payload, MAX_CHECKED_WAYPOINTS);
            String label = decoded instanceof UniversalShareCodec.Waypoints waypoints
                    ? waypoints.result().label() : "";
            return new Classification(decoded.type(), label.isBlank() ? "" : label);
        } catch (SharePreviewLimitException large) {
            // A well-framed code too large to unpack here: offered as it is, the import checks it.
            return new Classification(UniversalShareCodec.Type.WAYPOINTS, large.label());
        } catch (RuntimeException invalid) {
            return Classification.INVALID;
        }
    }

    private static Classification classifyShareCached(String payload) {
        return CLASSIFICATION_CACHE.classify(payload);
    }

    private static boolean matchMagicAt(String s, int i) {
        return s.regionMatches(i, WaypointCodec.MAGIC, 0, WaypointCodec.MAGIC.length());
    }

    private static boolean isAtWordBoundary(String s, int i) {
        if (i == 0) return true;
        char prev = s.charAt(i - 1);
        if (!isCodecBodyChar(prev)) return true;
        return isClauseBoundaryBeforeMagic(prev);
    }

    private static boolean isCodecBodyChar(char c) {
        return AsciiStreamCodec.isAlphabetChar(c) || CjkBase16384.isAlphabetChar(c);
    }

    private static boolean isClauseBoundaryBeforeMagic(char c) {
        return switch (c) {
            case ',', ';', ':', '!', '?', '(', ')', '[', ']', '{', '}', '\'', '"', '-' -> true;
            default -> false;
        };
    }

    private static boolean isClauseSuffixDelim(char c) {
        return switch (c) {
            case ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"' -> true;
            default -> false;
        };
    }
}
