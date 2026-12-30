package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPage;
import com.babbur.waypointer.catalog.CatalogPublishRequest.Visibility;
import com.babbur.waypointer.catalog.CatalogRouteDetails;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class CatalogSessionCacheTest {

    @Test
    void openingDuringWarmupSharesTheRequestAndSearchWaitsForACompleteList() {
        var session = new CatalogSessionCache();
        var first = new CompletableFuture<CatalogPage>();
        var next = new CompletableFuture<CatalogPage>();
        var calls = new AtomicInteger();
        Function<String, CompletableFuture<CatalogPage>> fetch = cursor -> {
            calls.incrementAndGet();
            return cursor == null ? first : next;
        };
        assertSame(first, session.firstPage(fetch, Runnable::run));
        assertSame(first, session.firstPage(fetch, Runnable::run));
        first.complete(new CatalogPage(List.of(), true, "next"));
        assertSame(next, session.prefetched("next"));
        assertNull(RouteCatalogScreen.cachedSearchPage(session.pages, null, "jasper"));
        assertTrue(session.firstPage(fetch, Runnable::run).join().hasMore());
        next.complete(new CatalogPage(List.of(), false, null));
        assertNotNull(RouteCatalogScreen.cachedSearchPage(session.pages, null, "jasper"));
        assertFalse(session.firstPage(fetch, Runnable::run).join().hasMore());
        assertEquals(2, calls.get());
    }

    @Test
    void failedOrInvalidatedPagesCannotReplaceFreshData() {
        var session = new CatalogSessionCache();
        var late = new CompletableFuture<CatalogPage>();
        session.firstPage(cursor -> cursor == null
                ? CompletableFuture.completedFuture(new CatalogPage(List.of(), true, "next")) : late,
                Runnable::run);
        session.clearPages();
        var fresh = new CatalogPage(List.of(), true, "retry");
        session.firstPage(cursor -> cursor == null ? CompletableFuture.completedFuture(fresh)
                : CompletableFuture.failedFuture(new IllegalStateException()), Runnable::run);
        late.complete(new CatalogPage(List.of(), false, null));
        assertSame(fresh, RouteCatalogScreen.cachedSearchPage(session.pages, null, ""));
        assertNull(session.prefetched("retry"));
        assertNull(RouteCatalogScreen.cachedSearchPage(session.pages, null, "missing"));
    }

    @Test
    void prefetchStopsAtRepeatedCursorsAndThePageLimit() {
        for (boolean repeat : List.of(true, false)) {
            var session = new CatalogSessionCache();
            var calls = new AtomicInteger();
            session.firstPage(cursor -> {
                int count = calls.incrementAndGet();
                return CompletableFuture.completedFuture(new CatalogPage(List.of(), true,
                        repeat ? "again" : Integer.toString(count)));
            }, Runnable::run);
            assertEquals(repeat ? 2 : CatalogSessionCache.MAX_LIST_PAGES, calls.get());
            assertNull(RouteCatalogScreen.cachedSearchPage(session.pages, null, "missing"));
        }
    }

    private static CatalogRouteSummary route(String id, int version, int points, int groups, Visibility visibility) {
        return new CatalogRouteSummary(id, "Route", "Description", "Tester", "", false,
                visibility, "hub", "Hub", points, groups, 9, version, 0, "", "",
                "/r/" + id, List.of(), "", "", false);
    }

    @Test
    void speculativeReadsArePublicSmallAndBoundedToTwoAtOnce() {
        var cache = new CatalogSessionCache();
        var count = new AtomicInteger();
        Function<String, CompletableFuture<CatalogRouteDetails>> fetch = id -> {
            count.incrementAndGet();
            return new CompletableFuture<>();
        };
        cache.prefetch(route("large", 1, 513, 1, Visibility.PUBLIC), 0, fetch, Runnable::run);
        cache.prefetch(route("pack", 1, 9, 9, Visibility.PUBLIC), 0, fetch, Runnable::run);
        cache.prefetch(route("private", 1, 1, 1, Visibility.UNLISTED), 0, fetch, Runnable::run);
        assertEquals(0, count.get());
        for (String id : List.of("a", "a", "b", "c")) {
            cache.prefetch(route(id, 1, 512, 8, Visibility.PUBLIC), 0, fetch, Runnable::run);
        }
        assertEquals(2, count.get());
    }

    @Test
    void installSharesPendingTextButRetriesFailedExpiredOrChangedDownloads() {
        var cache = new CatalogSessionCache();
        var route = route("a", 1, 10, 1, Visibility.PUBLIC);
        var newer = route("a", 2, 10, 1, Visibility.PUBLIC);
        var pending = new CompletableFuture<CatalogRouteDetails>();
        cache.prefetch(route, 0, id -> pending, Runnable::run);
        var hits = new AtomicInteger();
        Function<String, CompletableFuture<CatalogRouteDetails>> download = id -> {
            hits.incrementAndGet();
            return CompletableFuture.completedFuture(new CatalogRouteDetails(route, "WP:fresh"));
        };
        var install = cache.forInstall(route, 1, download);
        assertFalse(install.isDone());
        pending.complete(new CatalogRouteDetails(route, "WP:cached"));
        assertEquals("WP:cached", install.join().payload());
        assertEquals("WP:cached", cache.forInstall(route, 2, download).join().payload());
        assertEquals(0, hits.get());
        assertEquals("WP:fresh", cache.forInstall(route, CatalogSessionCache.FRESH_NANOS, download).join().payload());
        cache.forInstall(newer, 3, download).join();
        cache.clearPages();
        cache.forInstall(route, 4, download).join();
        cache.prefetch(route, 5, id -> CompletableFuture.failedFuture(new IllegalStateException()), Runnable::run);
        assertEquals(3, hits.get());
        assertEquals("WP:fresh", cache.forInstall(route, 6, download).join().payload());
        assertEquals(4, hits.get());
    }

    @AfterEach
    void clear() {
        CatalogSessionCache.clearAll();
    }

    @Test
    void pagesOutliveTheScreenAndGoStaleAfterAMinute() {
        CatalogSessionCache session = CatalogSessionCache.forApiRoot("https://catalog.example/api/");
        assertSame(session, CatalogSessionCache.forApiRoot("https://catalog.example/api/"));
        assertNotSame(session, CatalogSessionCache.forApiRoot("https://other.example/api/"));
        assertFalse(session.pagesFresh(0));

        session.pages.put(RouteCatalogScreen.searchCacheKey(null, ""), new CatalogPage(List.of(), false, null));
        session.markPagesFetched(1_000L);
        assertTrue(session.pagesFresh(1_000L + CatalogSessionCache.FRESH_NANOS - 1));
        assertFalse(session.pagesFresh(1_000L + CatalogSessionCache.FRESH_NANOS));

        session.clearPages();
        assertTrue(session.pages.isEmpty());
        assertFalse(session.pagesFresh(1_000L));
    }
}
