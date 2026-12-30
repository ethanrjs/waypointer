package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPage;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRouteSummary;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Catalog pages and map previews kept for the whole game session, per catalog API, so the
 * community browser opens on what it showed last time and only refreshes in the background.
 * Client thread only.
 */
final class CatalogSessionCache {

    static final int PAGE_LIMIT = 32;
    static final int PREVIEW_LIMIT = 256;
    /** A cached list younger than this is shown without asking the catalog again. */
    static final long FRESH_NANOS = 60_000_000_000L;

    private static final Map<String, CatalogSessionCache> BY_API_ROOT = new HashMap<>();

    final LinkedHashMap<String, CatalogPage> pages = RouteCatalogScreen.boundedPageCache(PAGE_LIMIT);
    final LinkedHashMap<String, CatalogRoutePreview> previews = RouteCatalogScreen.boundedPageCache(PREVIEW_LIMIT);
    // Sequential, at most 200 summaries. Never pass a detail or preview loader here.
    static final int MAX_LIST_PAGES = 4;
    private final Map<String, CompletableFuture<CatalogPage>> listing = new HashMap<>();
    private record Download(long started, CompletableFuture<CatalogRouteDetails> result) {}
    private final Map<String, Download> downloads = RouteCatalogScreen.boundedPageCache(32);
    private int downloading;
    private long pagesFetchedAtNanos = Long.MIN_VALUE;

    static CatalogSessionCache forApiRoot(String apiRoot) {
        return BY_API_ROOT.computeIfAbsent(apiRoot == null ? "" : apiRoot, root -> new CatalogSessionCache());
    }

    static void clearAll() {
        BY_API_ROOT.clear();
    }

    /** Previews are kept per route version, so an updated route never shows its old map. */
    static String previewKey(CatalogRouteSummary route) {
        return route.id() + '@' + route.version();
    }

    void markPagesFetched(long nowNanos) {
        pagesFetchedAtNanos = nowNanos;
    }

    boolean pagesFresh(long nowNanos) {
        return pagesFetchedAtNanos != Long.MIN_VALUE && nowNanos - pagesFetchedAtNanos < FRESH_NANOS;
    }

    /** Share the first request with a browser opened during warm-up. Never wait for later pages. */
    CompletableFuture<CatalogPage> firstPage(Function<String, CompletableFuture<CatalogPage>> fetch,
                                              Executor client) {
        var pending = listing.get(null);
        if (pending != null) return pending;
        String key = RouteCatalogScreen.searchCacheKey(null, "");
        CatalogPage cached = pages.get(key);
        if (cached != null && pagesFresh(System.nanoTime())) return CompletableFuture.completedFuture(cached);
        listing.clear();
        return fetchPage(null, null, fetch, client);
    }

    CompletableFuture<CatalogPage> prefetched(String cursor) {
        return listing.get(cursor);
    }

    private CompletableFuture<CatalogPage> fetchPage(String cursor, CatalogPage previous,
            Function<String, CompletableFuture<CatalogPage>> fetch, Executor client) {
        var request = fetch.apply(cursor);
        listing.put(cursor, request);
        request.whenCompleteAsync((page, failure) -> {
            // A manual refresh or a newer listing supersedes this chain.
            if (listing.get(cursor) != request) return;
            if (cursor == null) listing.remove(null);
            if (failure != null || page == null) {
                listing.remove(cursor);
                return;
            }
            CatalogPage combined = page;
            if (previous == null) {
                pages.clear();
                markPagesFetched(System.nanoTime());
            } else {
                var routes = new LinkedHashMap<String, CatalogRouteSummary>();
                previous.routes().forEach(route -> routes.put(route.id(), route));
                page.routes().forEach(route -> routes.put(route.id(), route));
                combined = new CatalogPage(List.copyOf(routes.values()), page.hasMore(), page.nextCursor());
            }
            if (!combined.hasMore()) pages.clear(); // Drop partial filtered pages now covered locally.
            pages.put(RouteCatalogScreen.searchCacheKey(null, ""), combined);
            String next = page.nextCursor();
            if (page.hasMore() && next != null && !next.isBlank()
                    && listing.size() < MAX_LIST_PAGES - 1 && !listing.containsKey(next)) {
                fetchPage(next, combined, fetch, client);
            }
        }, client);
        return request;
    }

    static boolean smallPublicRoute(CatalogRouteSummary route) {
        return route.visibility() == CatalogPublishRequest.Visibility.PUBLIC
                && route.waypointCount() > 0 && route.waypointCount() <= 512
                && route.groupCount() > 0 && route.groupCount() <= 8
                && CatalogProtocol.supportsCodecVersion(route.codecVersion());
    }

    /** Keep only the wire code. Decoding, library changes and install reporting require a click. */
    void prefetch(CatalogRouteSummary route, long now,
                  Function<String, CompletableFuture<CatalogRouteDetails>> fetch, Executor client) {
        if (downloading >= 2 || !smallPublicRoute(route)) return;
        String key = previewKey(route);
        Download cached = downloads.get(key);
        if (cached != null && now - cached.started() < FRESH_NANOS) return;
        var result = fetch.apply(route.id()).thenApply(details -> CatalogProtocol.validateDetails(route, details))
                .exceptionally(failure -> null);
        downloads.put(key, new Download(now, result));
        downloading++;
        result.whenCompleteAsync((ignored, failure) -> downloading--, client);
    }

    CompletableFuture<CatalogRouteDetails> forInstall(CatalogRouteSummary route, long now,
            Function<String, CompletableFuture<CatalogRouteDetails>> fetch) {
        Download cached = downloads.get(previewKey(route));
        if (cached == null || now - cached.started() >= FRESH_NANOS) return fetch.apply(route.id());
        return cached.result().thenCompose(details -> details == null
                ? fetch.apply(route.id()) : CompletableFuture.completedFuture(details));
    }

    void clearPages() {
        downloads.clear();
        listing.clear();
        pages.clear();
        pagesFetchedAtNanos = Long.MIN_VALUE;
    }
}
